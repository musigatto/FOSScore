package com.musigatto.fosscore.ui.viewer

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.musigatto.fosscore.metronome.BeatGrid
import com.musigatto.fosscore.metronome.ClickKind
import com.musigatto.fosscore.metronome.Clicks
import com.musigatto.fosscore.metronome.CountIn
import com.musigatto.fosscore.metronome.MetronomeMode
import com.musigatto.fosscore.metronome.MetronomeSettings
import com.musigatto.fosscore.metronome.Tick
import com.musigatto.fosscore.musicxml.Part
import com.musigatto.fosscore.musicxml.Onset
import com.musigatto.fosscore.musicxml.Playback
import com.musigatto.fosscore.musicxml.SoundSpec
import com.musigatto.fosscore.score.MusicXmlPages
import com.musigatto.fosscore.score.ScorePrecompute
import com.musigatto.fosscore.sound.ChannelSound
import com.musigatto.fosscore.sound.LivePlayer
import com.musigatto.fosscore.sound.MidiSong
import com.musigatto.fosscore.sound.PartSound
import com.musigatto.fosscore.sound.SoundBank
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds

private const val LOG_TAG = "FOSScore-Playback"

// how often the cursor and the loop look at the player: under a sixteenth note at ♩ = 200
private const val FOLLOW_MS = 40L

// the musicxml module accepts tempo factors in this range (VerovioOptions)
const val MIN_TEMPO_FACTOR = 0.2f
const val MAX_TEMPO_FACTOR = 4.0f

// MIDI's own default, when the score writes no tempo
const val DEFAULT_BPM = 120.0

// new parts heard are taken once the taps on their boxes settle
private const val SETTLE_MS = 200L

// playback of a newly laid out score is made ready once its first pages are drawn
private const val WARM_DELAY_MS = 1000L

// the MIDI channels a part's sound can be set on
private const val MIDI_CHANNELS = 16

// the clicks over the music at the metronome's volume 100: a little under the music's loudest
private const val CLICK_LEVEL = 0.6f

enum class PlayState { STOPPED, PREPARING, PLAYING, PAUSED }

/**
 * The loop, as in common players (media players and notation tools): [on] repeats a section,
 * from [a] to [b] in quarter notes. A marker left unset is the start or the end of the piece, so
 * with none the whole piece loops. The markers stay when the loop is turned off.
 */
data class Loop(val on: Boolean = false, val a: Double? = null, val b: Double? = null) {
    /** Where the section starts. */
    val start: Double get() = a ?: 0.0

    fun toggle() = copy(on = !on)

    /** A tap on A with the music at [quarters]: marks the start there, or clears it. */
    fun tapA(quarters: Double): Loop = if (a != null) copy(a = null) else ordered(copy(a = quarters))

    /** A tap on B with the music at [quarters]: marks the end there, or clears it. */
    fun tapB(quarters: Double): Loop = if (b != null) copy(b = null) else ordered(copy(b = quarters))

    /** Where ⏮ goes: the start of the section while looping, else the start of the piece. */
    fun restartAt(): Double = if (on) start else 0.0

    // a marker on the other side of the other one swaps them; on the same spot it is not set
    private fun ordered(next: Loop): Loop = when {
        next.a == null || next.b == null -> next
        next.a == next.b -> this
        next.a > next.b -> next.copy(a = next.b, b = next.a)
        else -> next
    }
}

/**
 * Where ▶ goes on after a pause when another page is shown: the first notes of the page on
 * screen ([onScreen]), when none of the notes the music paused on ([cursor]) is there; null to go
 * on from the pause (the pause on screen, or nothing known of the screen).
 */
internal fun resumeElsewhere(cursor: List<String>, onScreen: Set<String>, onsets: List<Onset>): Double? {
    if (onScreen.isEmpty() || cursor.any { it in onScreen }) return null
    return onsets.firstOrNull { o -> o.notes.any { it in onScreen } }?.quarters
}

/** Whether two lists of channel sounds are the same, channel by channel ([same] for two sounds). */
internal fun <T> sameSounds(a: List<T?>, b: List<T?>, same: (T, T) -> Boolean): Boolean =
    a.size == b.size && a.indices.all { i ->
        val x = a[i]
        val y = b[i]
        if (x == null || y == null) x == null && y == null else same(x, y)
    }

// What the opening of a score warmed: its MIDI, read, with the channels' sounds whose samples are read
private class Warmed(val midi: ByteArray, val song: MidiSong, val sounds: List<ChannelSound?>)

/** Beats per minute shown for a tempo [factor] of the score's [writtenBpm]. */
fun bpmOf(factor: Float, writtenBpm: Double): Int = (writtenBpm * factor).roundToInt()

/**
 * A thing made once by [make], however many ask for it at the same time: the first one makes it,
 * the others wait for it.
 */
class MadeOnce<T : Any>(private val make: suspend () -> T) {
    private val making = Mutex()

    @Volatile
    var value: T? = null
        private set

    suspend fun get(): T = value ?: making.withLock { value ?: make().also { value = it } }

    /** Forgets it: the next [get] makes another. */
    fun forget() {
        value = null
    }
}

/** The tempo factor for [bpm], within what the module accepts. */
fun factorOf(bpm: Int, writtenBpm: Double): Float =
    (bpm / writtenBpm).toFloat().coerceIn(MIN_TEMPO_FACTOR, MAX_TEMPO_FACTOR)

/**
 * The parts heard: the ones picked by the user, or the ones shown until the user picks. Empty
 * when the user muted them all (the bar goes on without sound); when none of the parts picked is
 * left in the file, every part plays.
 */
/**
 * The parts the playback panel lists, with those shown: a MusicXML score's own ([scoreParts],
 * [shown] by its layout), or for a PDF those of the music read from it ([read], null before it is
 * read), all shown since the PDF is the page.
 */
internal fun panelParts(isMusicXml: Boolean, scoreParts: List<Part>, shown: Set<String>, read: List<Part>?): Pair<List<Part>, Set<String>> =
    if (isMusicXml) scoreParts to shown else read.orEmpty().let { ps -> ps to ps.map { it.id }.toSet() }

fun heardParts(picked: Set<String>?, shown: Set<String>, parts: List<Part>): Set<String> {
    val ids = parts.map { it.id }.toSet()
    if (picked?.isEmpty() == true) return emptySet()
    return (picked?.filter { it in ids }?.toSet() ?: shown).ifEmpty { ids }
}

/**
 * MusicXML playback: the MIDI the musicxml module writes for the score, played live by our own
 * SoundFont synth ([LivePlayer]), and where the music is for the viewer's playback bar and page
 * turns. A new tempo, new parts heard or the loop apply at once. Tempo and parts heard are saved
 * per score.
 *
 * ponytail: tempo and parts heard live in the app settings by file, like the layout
 * (ScoreLayoutStore), until the per-score configurations table exists (roadmap 3.4).
 */
class PlaybackViewModel(app: Application, private val score: String) : AndroidViewModel(app) {

    private val context: Context get() = getApplication()

    private val _state = MutableStateFlow(PlayState.STOPPED)
    val state: StateFlow<PlayState> = _state.asStateFlow()

    private val _loop = MutableStateFlow(Loop())
    val loop: StateFlow<Loop> = _loop.asStateFlow()

    // ids of the notes that started last: the cursor, and what the page turns follow
    private val _cursor = MutableStateFlow<List<String>>(emptyList())
    val cursor: StateFlow<List<String>> = _cursor.asStateFlow()

    // the notes put under the cursor by hand (⏮, a long press): the page goes to them even when
    // they were the cursor's already
    val shown = NotesToShow()

    // the notes [turnAhead] bars after the cursor: where the reader looks, for the page turns
    private val _ahead = MutableStateFlow<List<String>>(emptyList())
    val ahead: StateFlow<List<String>> = _ahead.asStateFlow()

    /** Bars ahead of the music the pages turn (the metronome setting, shared by playback). */
    var turnAhead = 0

    // the tempo changed by hand holds for the session; the score's setting, else the tempo printed
    private val _tempo = MutableStateFlow(SessionTempos.session.start(score, Settings.scoreTempo(context, score)))
    val tempo: StateFlow<Float> = _tempo.asStateFlow()

    // semitones the music is heard up or down, the score shown staying as it is
    private val _transpose = MutableStateFlow(Settings.playbackTranspose(context, score))
    val transpose: StateFlow<Int> = _transpose.asStateFlow()

    // null: the parts shown are the parts heard
    private val _heard = MutableStateFlow(Settings.heardParts(context, score))
    val heard: StateFlow<Set<String>?> = _heard.asStateFlow()

    // the metronome's clicks over the music: on or off (for the whole app), the beat heard, and
    // the settings they take (the viewer's metronome: sound, volume, accent, subdivision, meter)
    private val _clicking = MutableStateFlow(Settings.playbackClicks(context))
    val clicking: StateFlow<Boolean> = _clicking.asStateFlow()
    private val _tick = MutableStateFlow<Tick?>(null)
    val tick: StateFlow<Tick?> = _tick.asStateFlow()

    // the bar of the score the music is in (0 the first), for the band
    private val _bar = MutableStateFlow<Int?>(null)
    val bar: StateFlow<Int?> = _bar.asStateFlow()

    // the music silenced at once, the parts heard kept as they are: the metronome alone, the
    // playback bar going on. Per score
    private val _musicOff = MutableStateFlow(Settings.musicOff(context, score))
    val musicOff: StateFlow<Boolean> = _musicOff.asStateFlow()
    private var metronome: MetronomeSettings? = null
    private var grid: BeatGrid? = null
    // the count-in of the last ▶ while it lasts: the music waits for it, the beats are counted
    private var countIn: CountIn? = null

    // the sound chosen for each part, by part id (a part left out plays the file's instrument)
    private val _partSounds = MutableStateFlow(Settings.partSounds(context, score))
    val partSounds: StateFlow<Map<String, PartSound>> = _partSounds.asStateFlow()

    private val _failed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = _failed.asStateFlow()

    // bumped by ⏮ before anything was played: the viewer shows the first page
    private val _toFirstPage = MutableStateFlow(0)
    val toFirstPage: StateFlow<Int> = _toFirstPage.asStateFlow()

    /** Set by a page turned by hand while playing: the pages stop following until the music is on screen again. */
    var followPaused = false
        private set

    private var pages: MusicXmlPages? = null
    private var shownParts: Set<String> = emptySet()
    private var attachedFor: Any? = null
    private val player: LivePlayer? get() = madePlayer.value
    private var playback: Playback? = null
    // the music the player plays now, to set the parts' sounds on its channels
    private var song: MidiSong? = null
    // a part's sound the user is trying, not saved: the part, and its sound (null: the file's)
    private var trying: Pair<String, PartSound?>? = null
    // the parts' new sounds being read, before they are heard
    private var swapping: Job? = null
    // the last playback of this layout, kept after a stop: ⏮ can still show where it goes
    private var lastPlayback: Playback? = null
    private var starting: Job? = null
    private var settling: Job? = null
    private var following: Job? = null
    private var warming: Job? = null
    private var position = 0.0
    // where ▶ starts next, when it is not "the page on screen": after ⏮, or a stop in a loop
    private var resumeAt: Double? = null
    // what the opening of the score warmed (set off the main thread, read by ▶)
    @Volatile private var warmed: Warmed? = null

    /**
     * The score to play, with the [shown] parts. [loaded] stands for what the score was loaded
     * with (transposition, parts, lyrics): a new one has new note ids, so the music stops. A new
     * size or a turned screen keeps the ids, and the music goes on.
     */
    fun attach(pages: MusicXmlPages?, shown: Set<String>, loaded: Any) {
        if (pages !== this.pages || loaded != attachedFor) {
            stop()
            lastPlayback = null
            // the music stands at the start: the band shows its first bar until it moves
            _bar.value = pages?.let { 0 }
            resumeAt = null
            warming?.cancel()
            warming = pages?.let {
                viewModelScope.launch {
                    delay(WARM_DELAY_MS.milliseconds)
                    it.preparePlayback()
                    // the sound bank and the samples of the piece too (decoded once, then kept):
                    // ▶ then starts at once
                    runCatching {
                        val made = livePlayer()
                        it.playback(liveSound())?.let { pb ->
                            withContext(Dispatchers.Default) {
                                val read = MidiSong.read(pb.midi).holding(pb.holds)
                                val sounds = channelSounds(pb, read)
                                made.setSounds(sounds)
                                made.warm(read)
                                // ▶ takes it as it is when nothing changed
                                warmed = Warmed(pb.midi, read, sounds)
                            }
                        }
                    }
                }
            }
        }
        this.pages = pages
        shownParts = shown
        attachedFor = loaded
    }

    /**
     * ▶ / ⏸. From a pause it goes on, or starts at [onScreen] when another page is shown since;
     * otherwise it starts where ⏮ put it, at the start of the
     * loop, or at [onScreen], the first notes of the page shown, so the music starts where the
     * eyes are.
     */
    fun playPause(onScreen: Set<String>) {
        when (_state.value) {
            PlayState.PLAYING -> pause()
            // another page shown since the pause: the music starts there
            PlayState.PAUSED -> playback?.let { resumeElsewhere(_cursor.value, onScreen, it.onsets) }?.let(::resumeFrom) ?: resume()
            PlayState.PREPARING -> Unit
            PlayState.STOPPED -> start(onScreen)
        }
    }

    /**
     * ⏮: back to the start of the loop, or of the piece. Playing, the music goes on from there;
     * paused or stopped, the page and the highlight go there at once, and ▶ starts there.
     */
    fun restart() {
        val at = _loop.value.restartAt()
        position = at
        followPaused = false
        val pb = playback ?: lastPlayback
        val p = player
        countIn = null
        if (playback != null && p != null) p.seek(at) else resumeAt = at
        if (pb != null) showNotesAt(pb, at) else _toFirstPage.value++
    }

    /**
     * A long press on a measure ([quarters]: where it is first played): the music plays from
     * there, at once when it plays, from a pause or a stop too.
     */
    fun playFromMeasure(quarters: Double) {
        position = quarters
        followPaused = false
        countIn = null
        when (_state.value) {
            PlayState.PLAYING -> player?.seek(quarters)
            PlayState.PAUSED -> resumeFrom(quarters)
            PlayState.PREPARING -> resumeAt = quarters
            PlayState.STOPPED -> {
                resumeAt = quarters
                start(emptySet())
            }
        }
    }

    fun toggleLoop() = setLoop(_loop.value.toggle())

    fun tapA() = setLoop(_loop.value.tapA(position))

    fun tapB() = setLoop(_loop.value.tapB(position))

    /**
     * The music heard now, in quarter notes, for the playback bar: where the player is, or where
     * ⏮ put the music before ▶; null when nothing is to show.
     */
    fun positionNow(): Double? = when {
        playback != null -> player?.position?.let { heard -> countIn?.from?.takeIf { heard < it } ?: heard }
        _cursor.value.isNotEmpty() -> position
        else -> null
    }

    /** The playback being heard, or the last one: its notes and bars for the playback bar. */
    val currentPlayback: Playback? get() = playback ?: lastPlayback

    fun setTempo(factor: Float) {
        val f = factor.coerceIn(MIN_TEMPO_FACTOR, MAX_TEMPO_FACTOR)
        if (f == _tempo.value) return
        _tempo.value = f
        SessionTempos.session.set(score, f)
        // the live player takes it at once
        player?.tempoFactor = f.toDouble()
    }

    /** Plays the music [semitones] up or down, at once; the score shown does not change. */
    fun setTranspose(semitones: Int) {
        val s = semitones.coerceIn(-MAX_TRANSPOSE, MAX_TRANSPOSE)
        if (s == _transpose.value) return
        _transpose.value = s
        Settings.setPlaybackTranspose(context, score, s)
        player?.transpose(s)
    }

    fun setHeard(id: String, heard: Boolean, parts: List<Part>) {
        val now = heardParts(_heard.value, shownParts, parts)
        val next = if (heard) now + id else now - id
        _heard.value = next
        Settings.setHeardParts(context, score, next)
        // silent at once; heard again once the new parts' music is ready (at once when stopped)
        if (next.isEmpty() || playback == null) player?.muted = silent()
        // all muted: the music goes on as it is, unheard
        if (next.isNotEmpty()) soundChanged()
    }

    /**
     * Part [id] plays [sound] (null: the instrument its file gives it), from its next notes on
     * when the music plays.
     */
    fun setPartSound(id: String, sound: PartSound?) {
        trying = null
        val next = if (sound == null) _partSounds.value - id else _partSounds.value + (id to sound)
        if (next != _partSounds.value) {
            _partSounds.value = next
            Settings.setPartSounds(context, score, next)
        }
        soundsChanged()
    }

    /**
     * Part [id] heard with [sound] (null: the instrument its file gives it) while the user tries
     * sounds, nothing saved; [setPartSound] keeps one, and a null [id] goes back to the saved ones.
     */
    fun tryPartSound(id: String?, sound: PartSound?) {
        trying = id?.let { it to sound }
        soundsChanged()
    }

    // the parts' sounds on the player's channels, from its next notes on
    // The new sounds are heard once their samples are read (decoding a bank of the user's takes
    // seconds on a slow tablet): the old ones play meanwhile, and a newer choice drops this one.
    private fun soundsChanged() {
        swapping?.cancel()
        val pb = playback ?: return
        val playing = song ?: return
        swapping = viewModelScope.launch {
            try {
                val sounds = withContext(Dispatchers.Default) {
                    channelSounds(pb, playing).also { s -> player?.warm(playing, s) { !isActive } }
                }
                if (isActive) player?.setSounds(sounds)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(LOG_TAG, "new sound not set: ${e.message}", e)
            }
        }
    }

    /** The music silenced, or heard again with the parts heard; the metronome and the bar go on. */
    fun toggleMusic() {
        _musicOff.value = !_musicOff.value
        Settings.setMusicOff(context, score, _musicOff.value)
        player?.muted = silent()
    }

    // nothing to hear of the music: silenced, or every part muted
    private fun silent() = _musicOff.value || _heard.value?.isEmpty() == true

    /** The metronome's clicks over the music, on or off; they follow the music from where it is. */
    fun toggleClicks() {
        val on = !_clicking.value
        _clicking.value = on
        Settings.setPlaybackClicks(context, on)
        player?.clicking = on
    }

    /** The metronome's settings, for its clicks over the music: a change is heard at once. */
    fun setMetronome(settings: MetronomeSettings) {
        if (settings == metronome) return
        metronome = settings
        val pb = playback ?: return
        val music = song ?: return
        applyClicks(pb, music)
    }

    // the clicks of [music]'s bars ([pb]) with the metronome's settings, to the player
    private fun applyClicks(pb: Playback, music: MidiSong) {
        val m = metronome ?: return
        val p = player ?: return
        val beats = BeatGrid(pb.bars, music.length, m.meter, m.subdivision, m.accent)
        grid = beats
        val sounds = ClickKind.entries.map { Clicks.of(m.sound, it, p.sampleRate) }
        // the flash alone: the beats are seen, not heard
        val gain = if (m.mode == MetronomeMode.VISUAL) 0f else m.volume / 100f * CLICK_LEVEL
        p.setClicks(beats.at, IntArray(beats.kinds.size) { beats.kinds[it].ordinal }, sounds, gain)
        p.clicking = _clicking.value
    }

    /** A page turned by hand during playback: let the reader look ahead or back. */
    fun pageTurnedByHand() {
        if (_state.value == PlayState.PLAYING) followPaused = true
    }

    /** The music reached the page on screen again: the pages follow it again. */
    fun musicOnScreen() {
        followPaused = false
    }

    /** The music of the score as laid out now: its bars and notes, for the metronome. */
    suspend fun music(): Playback? = pages?.playback(sound())

    fun stop() {
        starting?.cancel()
        starting = null
        settling?.cancel()
        settling = null
        following?.cancel()
        following = null
        player?.pause()
        playback = null
        song = null
        countIn = null
        _tick.value = null
        followPaused = false
        _ahead.value = emptyList()
        _cursor.value = emptyList()
        _state.value = PlayState.STOPPED
    }

    init {
        // working ahead could be heard as hiccups in the music
        viewModelScope.launch { _state.collect { ScorePrecompute.playing = it == PlayState.PLAYING } }
    }

    override fun onCleared() {
        stop()
        player?.release()
        madePlayer.forget()
        ScorePrecompute.playing = false
    }

    private fun pause() {
        player?.pause()
        _state.value = PlayState.PAUSED
    }

    private fun resume() {
        val p = player ?: return
        playFrom(p, p.position)
        _state.value = PlayState.PLAYING
        follow()
    }

    // ▶ after a pause, from [quarters] (the page shown) rather than where the music paused
    private fun resumeFrom(quarters: Double) {
        val p = player ?: return
        position = quarters
        followPaused = false
        playFrom(p, quarters)
        _state.value = PlayState.PLAYING
        follow()
    }

    private fun setLoop(next: Loop) {
        _loop.value = next
        player?.setLoop(next.on, next.start, next.b)
    }

    // nothing heard: the music of the parts shown, which the player keeps silent
    private fun sound() = SoundSpec(audible = _heard.value?.ifEmpty { null }, tempo = _tempo.value.toDouble())

    // the music for the live player: at the written tempo, which the player scales as it goes
    private fun liveSound() = sound().copy(tempo = 1.0)

    // the player, made once with the default bank of the preferences (read the first time)
    // and only once: the warming of an attached score and ▶ may ask for it at the same time
    private val madePlayer = MadeOnce {
        withContext(Dispatchers.Default) {
            LivePlayer(SoundBank.load(context, SoundBank.usable(context, Settings.soundBank(context))))
        }.also { made ->
            made.onEnd = { viewModelScope.launch { onEnd() } }
            made.muted = silent()
        }
    }

    private suspend fun livePlayer(): LivePlayer = madePlayer.get()

    // The sound of each channel of [music] from the parts' sounds: a part plays on the channels of
    // its tracks. Reads the banks it needs: off the main thread.
    private fun channelSounds(pb: Playback, music: MidiSong): List<ChannelSound?> {
        val out = arrayOfNulls<ChannelSound>(MIDI_CHANNELS)
        val tried = trying
        val sounds = if (tried == null) _partSounds.value
        else tried.second?.let { _partSounds.value + (tried.first to it) } ?: (_partSounds.value - tried.first)
        val default = SoundBank.usable(context, Settings.soundBank(context))
        for (part in pages?.parts.orEmpty()) {
            // what the part plays: its sound, or the score's; from another bank when that one is
            // gone, not ready, or without the instrument (resolveSound)
            val score = part.scoreSound(default)
            val sound = SoundBank.resolve(context, sounds[part.id], score)
            // the score's own instrument in the default bank: the player's bank plays the file
            if (sound == score) continue
            val font = SoundBank.load(context, sound.bankId)
            for (track in pb.partTracks[part.id].orEmpty()) {
                for (channel in music.trackChannels.getOrNull(track).orEmpty()) {
                    out[channel] = ChannelSound(font, sound.bank, sound.program)
                }
            }
        }
        return out.toList()
    }

    // the highlight and the page go to the notes at [quarters], without playing
    private fun showNotesAt(pb: Playback, quarters: Double) {
        _bar.value = pb.barAt(quarters)
        val index = pb.onsetIndexAt(quarters).coerceAtLeast(0)
        pb.onsets.getOrNull(index)?.let {
            _ahead.value = emptyList()
            _cursor.value = it.notes
            shown.show(it.notes)
        }
    }

    private fun start(onScreen: Set<String>) {
        val pages = pages ?: return
        // only one start at a time: two quick taps must not end up with two players
        stop()
        _state.value = PlayState.PREPARING
        _failed.value = false
        // how long ▶ takes to sound (the maintainer wants it under half a second)
        val tapped = SystemClock.uptimeMillis()
        starting = viewModelScope.launch {
            try {
                val pb = pages.playback(liveSound()) ?: run {
                    stop()
                    _failed.value = true
                    return@launch
                }
                val loop = _loop.value
                val from = resumeAt
                    ?: loop.a?.takeIf { loop.on }
                    ?: pb.onsets.firstOrNull { o -> o.notes.any { it in onScreen } }?.quarters
                    ?: 0.0
                // what the opening of the score warmed, when it is this music: read and warmed once
                val ready = warmed?.takeIf { it.midi.contentEquals(pb.midi) }
                val read = ready?.song ?: withContext(Dispatchers.Default) { MidiSong.read(pb.midi).holding(pb.holds) }
                val next = livePlayer()
                // the parts' sounds, and the samples read now, not by the first notes on the audio thread
                withContext(Dispatchers.Default) {
                    val sounds = channelSounds(pb, read)
                    next.setSounds(sounds)
                    if (ready == null || !sameSounds(ready.sounds, sounds) { a, b -> a.font === b.font && a.bank == b.bank && a.program == b.program }) {
                        next.warm(read)
                        warmed = Warmed(pb.midi, read, sounds)
                    }
                }
                if (!isActive) return@launch
                next.tempoFactor = _tempo.value.toDouble()
                next.transpose(_transpose.value)
                next.setLoop(loop.on, loop.start, loop.b)
                next.setSong(read)
                song = read
                playback = pb
                applyClicks(pb, read)
                playFrom(next, from)
                Log.i(LOG_TAG, "playing ${SystemClock.uptimeMillis() - tapped} ms after ▶")
                lastPlayback = pb
                position = from
                resumeAt = null
                followPaused = false
                _state.value = PlayState.PLAYING
                follow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(LOG_TAG, "playback could not start: ${e::class.simpleName}: ${e.message}", e)
                stop()
                _failed.value = true
            }
        }
    }

    // The player starts at [from] after the bars of count-in of the metronome's settings: always
    // counted, heard with the clicks on, else only seen (the beats and the flash), to stay discreet.
    private fun playFrom(p: LivePlayer, from: Double) {
        val c = metronome?.let { CountIn(it.countIn, it.meter, it.subdivision, it.accent, from) }?.takeIf { it.length > 0 }
        countIn = c
        // the offset of the sound may have changed in the preferences since the last time
        p.offsetMs = Settings.soundOffsetMs(context)
        if (c == null) p.play(from) else p.play(from, c.length, c.at, IntArray(c.kinds.size) { c.kinds[it].ordinal })
    }

    // New parts heard: the MIDI is written again (a few milliseconds) once the taps settle, and
    // the live player takes it where the music is, without a gap.
    private fun soundChanged() {
        settling?.cancel()
        if (playback == null) return
        settling = viewModelScope.launch {
            delay(SETTLE_MS.milliseconds)
            val pages = pages ?: return@launch
            try {
                val pb = pages.playback(liveSound()) ?: return@launch
                // the samples first, then the new music with its sounds: nothing is decoded while it plays
                val (read, sounds) = withContext(Dispatchers.Default) {
                    val music = MidiSong.read(pb.midi).holding(pb.holds)
                    val chosen = channelSounds(pb, music)
                    player?.warm(music, chosen)
                    music to chosen
                }
                if (playback == null) return@launch
                player?.setSounds(sounds)
                player?.setSong(read)
                song = read
                player?.muted = silent()
                playback = pb
                lastPlayback = pb
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // the old parts go on: better than silence
                Log.e(LOG_TAG, "new parts could not be prepared: ${e::class.simpleName}: ${e.message}", e)
            } finally {
                if (settling === coroutineContext[Job]) settling = null
            }
        }
    }

    // the end of the music (the loop wraps in the player itself)
    private fun onEnd() {
        if (playback != null) stop()
    }

    private fun follow() {
        following?.cancel()
        following = viewModelScope.launch {
            var last = -2
            while (isActive) {
                val p = player ?: break
                val pb = playback ?: break
                if (!p.playing) break
                // while counting in, the music stands where it starts
                val heard = p.position
                val counting = countIn?.takeIf { heard < it.from }
                if (counting == null) countIn = null
                position = counting?.from ?: heard
                val index = pb.onsetIndexAt(position)
                if (index != last && index >= 0) {
                    last = index
                    _ahead.value = pb.notesAhead(position, turnAhead) ?: pb.onsets[index].notes
                    _cursor.value = pb.onsets[index].notes
                }
                _tick.value = counting?.tickAt(heard) ?: grid?.tickAt(position)
                _bar.value = pb.barAt(position)
                delay(FOLLOW_MS.milliseconds)
            }
        }
    }

    companion object {
        /** One ViewModel per score: [score] keys both the ViewModel and its saved settings. */
        fun factory(context: Context, score: String) = viewModelFactory {
            initializer { PlaybackViewModel(context.applicationContext as Application, score) }
        }
    }
}

/** The bar (0-based) at [quarters], from the bar lines of the score; 0 before the first. */
fun Playback.barAt(quarters: Double): Int = bars.indexOfLast { it <= quarters + 1e-6 }.coerceAtLeast(0)

/** The first notes of bar [bar], or null past the last bar. */
fun Playback.notesOfBar(bar: Int): List<String>? =
    bars.getOrNull(bar)?.let { start -> onsets.firstOrNull { it.quarters >= start - 1e-6 }?.notes }

/** The notes [bars] bars after [quarters], where the reader looks ahead; null when not looking ahead. */
fun Playback.notesAhead(quarters: Double, bars: Int): List<String>? =
    if (bars <= 0) null else notesOfBar(barAt(quarters) + bars) ?: onsets.lastOrNull()?.notes

