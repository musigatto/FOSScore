package com.musigatto.fosscore.pdfscore

import com.musigatto.fosscore.pdfscore.music.Articulation
import com.musigatto.fosscore.pdfscore.music.BeamMark
import com.musigatto.fosscore.pdfscore.music.Chord
import com.musigatto.fosscore.pdfscore.music.Duration
import com.musigatto.fosscore.pdfscore.music.Event
import com.musigatto.fosscore.pdfscore.music.Fraction
import com.musigatto.fosscore.pdfscore.music.NoteType
import com.musigatto.fosscore.pdfscore.music.Rest
import com.musigatto.fosscore.pdfscore.music.StaffMeasure
import com.musigatto.fosscore.pdfscore.music.Stem
import kotlin.math.abs

/** An event of the neutral model and where the page draws it (its heads, or its rest): what a player lights. */
data class PlacedEvent(val event: Event, val box: Box)

/** The events of one measure of a staff ([index] as [StaffNote.measure]), with where they are drawn; its [lyrics] sung where no note is drawn. */
data class MeasureReading(val index: Int, val events: List<PlacedEvent>, val lyrics: List<PlacedLyric> = emptyList()) {
    /** The measure without the page: what the rest of the app works with. */
    val measure: StaffMeasure get() = StaffMeasure(index, events.map { it.event })
}

/**
 * Reads how long each note and rest of a staff lasts, and in which voice, from the symbols' names
 * and boxes and the page's lines and shapes only, so that a scan's blobs are read by the same code:
 * - a note's value from its head (whole, half, black), then the flags or beams at its stem's end;
 * - the augmentation dots after it, the staccato dots over or under it;
 * - a rest's value from its symbol (a whole rest hangs from a line, a half rest sits on one);
 * - small notes are grace notes, unless struck with a normal note or rest (a cue line);
 * - two voices where notes with stems up and down are struck together, else one;
 * - each event's onset in its measure, the durations of its voice before it added up.
 * - tuplets from their number (and its bracket, or the beam it sits on).
 */
object Rhythms {
    /** How near (in spaces) a small note is to a normal note or rest struck with it: a cue line, not grace notes. */
    private const val CUE_ALIGN = 0.6

    /** How high a tie may bulge for its length. */
    private const val TIE_BULGE = 0.12

    /** A tie starts this far (in spaces) from its head's middle, towards the side it bulges to. */
    private const val TIE_SIDE = 0.25

    /** What leaving a tie of a chord out costs, against giving it a head farther off (in points). */
    private const val LEFT_OUT = 1000.0

    /** How much (in spaces) a stemless head overlaps a stemmed one in width to be stacked with it, in its chord. */
    private const val STACKED = 0.3


    /** How far (in spaces) a grace note may be from the note it leads to, or from the next grace note. */
    private const val GRACE_LEAD = 2.5

    fun read(page: PageDrawing, reading: StaffReading): List<MeasureReading> {
        val staff = reading.staff
        val space = staff.space
        val beams = beams(page, space)
        val stems = stems(page.lines, space)
        val normalHead = reading.notes.map { it.head.box.height }.sorted().let { if (it.isEmpty()) space else it[it.size / 2] }

        val chords = chords(reading, stems, space)
        val rests = rests(reading)
        fun small(chord: Draft) = chord.notes.all { it.head.box.height < 0.8 * normalHead }
        // small notes struck with a normal note or rest (at its x) are a cue line, played; the
        // others are grace notes, before the note they lead to
        val normal = chords.filterNot(::small) + rests
        val struck = { chord: Draft -> normal.any { abs(it.box.left - chord.box.left) < CUE_ALIGN * space } }
        // a grace note leads to the normal note close after it, maybe by other grace notes close
        // after it; small notes spaced as notes are, leading to none, are a voice of their own (the
        // choirs' small notes of Pas de boogie woogie, measure 41)
        val leading = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Draft, Boolean>())
        val accidentals = page.glyphs.filter { it.name?.startsWith("accidental") == true }.map { it.box }
        for (chord in chords.filter(::small).sortedByDescending { it.x }) {
            val next = chords.filter { it.measure == chord.measure && it.x > chord.x + 0.1 * space }.minByOrNull { it.x } ?: continue
            // the accidentals of the note it leads to stand between them, and push it away (Je suis
            // malade, 40: a slashed D flat before a D natural, 2.7 spaces from it)
            val between = accidentals.filter { it.left >= chord.box.right && it.right <= next.x + 0.2 * space && it.bottom >= next.box.top - space && it.top <= next.box.bottom + space }
                .sumOf { it.width }
            if (next.x - chord.x - between <= GRACE_LEAD * space && (!small(next) || next in leading)) leading += chord
        }
        fun cue(chord: Draft) = struck(chord) || chord !in leading
        // a grace note has a stem: a small whole head on its own is a curve misread; small whole
        // heads one on the other are a chord (a choir's, Pas de boogie woogie, 10)
        val chordDrafts = chords.filterNot { small(it) && it.type == NoteType.WHOLE && it.notes.size < 2 && !struck(it) }.map { chord ->
            val onStem = beamsAt(chord, beams, space)
            val grace = small(chord) && !cue(chord)
            val value = chord.type ?: blackValue(chord, onStem, reading.symbols, space)
            chord.copy(
                // a grace note alone is an eighth (an acciaccatura): its small flag is seldom read
                type = if (grace && value == NoteType.QUARTER && onStem.isEmpty()) NoteType.EIGHTH else value,
                grace = grace,
                beams = onStem,
            )
        } + rests
        // the ties read on the chords as drawn (before dotted voices part any)
        val ties = ties(page, reading, space, chordDrafts)
        val drafts = dottedVoices(chordDrafts, dots(chordDrafts, reading, space), space, ties)
        beamMarks(drafts)
        arpeggios(drafts, reading.symbols, space)
        fermatas(drafts, reading.symbols, space)
        val tuplets = tuplets(reading, page.lines, beams, space)

        // the chords each head is a note of (two, for a head shared by two stems)
        val owners = java.util.IdentityHashMap<StaffNote, MutableList<Draft>>().apply {
            drafts.filter { !it.rest }.forEach { draft -> draft.notes.forEach { getOrPut(it) { mutableListOf() } += draft } }
        }
        return drafts.groupBy { it.measure }.toSortedMap().map { (measure, items) -> MeasureReading(measure, timed(items, staff, tuplets, ties, owners)) }
    }

    /**
     * The notes a tie starts from. A tie is a curve from beside a head (past its middle, at its
     * height) to beside the next head on its line or space; or on to the staff's end, when the tie
     * goes on over the line break (its other half starts the next system, before the note it ends
     * on). A curve to a note on another line or space is a slur. Ties bulging one way from one
     * chord keep the order of its heads, one tie a head: when two are taken for one head, they are
     * given the chord's heads in their order (Mistral gagnant, after the fermata of measure 80:
     * three ties under a chord of thirds, a scan's, each begun nearer the head under its own).
     */
    private fun ties(page: PageDrawing, reading: StaffReading, space: Double, chords: List<Draft>): Map<StaffNote, StaffNote?> {
        val staff = reading.staff
        val notes = reading.notes
        val besideHead = { p: Point, head: Box -> abs(p.y - head.centerY) <= 1.5 * space }
        val dots = page.glyphs.filter { it.name == "augmentationDot" }.map { it.box }
        fun chordOf(note: StaffNote) = chords.firstOrNull { chord -> chord.notes.any { it === note } }?.notes.orEmpty()
        // whether a curve from [left] may start from [note], and how far from it it begins
        fun begins(left: Point, note: StaffNote): Boolean {
            val head = note.head.box
            // after its dot, when it has one (a dotted note's tie starts past the dot; a chord's dots
            // line up after its head set off right, by a second)
            // or right of its chord, past the head set off by a second
            val chordRight = chordOf(note).maxOfOrNull { it.head.box.right } ?: head.right
            val reach = dots.filter { it.left >= head.right - 0.2 * space && it.left <= head.right + 3.0 * space && abs(it.centerY - head.centerY) <= space }.maxOfOrNull { it.right } ?: chordRight
            return left.x >= head.left + 0.2 * head.width && left.x <= reach + 1.0 * space && besideHead(left, head)
        }
        // the head at its height first: in a chord with a second, the head set off right is not it;
        // its height on the side the tie bulges to (ties under a chord of thirds begin halfway
        // between two heads)
        fun cost(left: Point, bulge: Double, note: StaffNote) =
            abs(left.y - note.head.box.centerY - bulge * TIE_SIDE * space) + 0.25 * abs(left.x - note.head.box.right)
        // the note a curve to [right] from [start] ends on, when it is a tie (null: over the line break)
        fun ending(right: Point, start: StaffNote): Pair<Boolean, StaffNote?> {
            // the next note on its line, in a later column: not the head set beside it (two voices
            // on one note, Pas de boogie woogie's choirs, one chord), however close the next note is
            // (two tied sixteenths, Lucie measure 126)
            val chord = chordOf(start)
            val next = notes.filter { note -> note.step == start.step && note.head.box.left > start.head.box.right && chord.none { it === note } }.minByOrNull { it.head.box.left }
            val ends = next?.let { note ->
                val head = note.head.box
                // from before it, or from the barline before it (over the barline); before its
                // chord, for a head set off right by a second (Né en 17 à Leidenstadt, 18-20)
                val chordLeft = chordOf(note).minOfOrNull { it.head.box.left } ?: head.left
                right.x >= minOf(head.left, chordLeft) - 1.5 * space && right.x <= head.right + 0.5 * space && besideHead(right, head)
            // over the line break: to the staff's end, or to the barline before a key or clef
            // announcing the next line, with no head after it (Né en 17 à Leidenstadt, 49)
            } ?: (right.x >= staff.right - 1.5 * space || (right.x > start.head.box.right + 0.5 * space && notes.none { it.head.box.left > right.x }))
            return ends to next
        }
        class Tie(val left: Point, val right: Point, val bulge: Double, val start: StaffNote)
        val ties = mutableListOf<Tie>()
        for (curve in page.shapes) {
            val box = curve.box
            // a long tie bulges more (a whole note's to the next measure: Pas de boogie woogie's choirs)
            if (!curve.curved || box.width < 0.8 * space || box.height > maxOf(1.5 * space, TIE_BULGE * box.width)) continue
            val left = curve.points.minBy { it.x }
            val right = curve.points.maxBy { it.x }
            // 1 bulging down, -1 up: a tie bulging down starts from its head's lower half, one up from its upper half
            val middle = curve.points.minBy { abs(it.x - (left.x + right.x) / 2) }
            val bulge = Math.signum(middle.y - (left.y + right.y) / 2)
            val start = notes.filter { begins(left, it) }.minByOrNull { cost(left, bulge, it) } ?: continue
            ties += Tie(left, right, bulge, start)
        }
        // each tie's first note, and the note it ends on (null: over the line break)
        val starts = java.util.IdentityHashMap<StaffNote, StaffNote?>()
        // the chord a tie starts from, and the way it bulges
        fun side(tie: Tie) = chordOf(tie.start).ifEmpty { listOf(tie.start) }.first() to tie.bulge
        val crowded = ties.filter { tie -> ties.any { it !== tie && it.start === tie.start && it.bulge == tie.bulge } }.map { side(it) }.toSet()
        for (tie in ties.filter { side(it) !in crowded }) {
            val (ends, next) = ending(tie.right, tie.start)
            if (ends) starts[tie.start] = next
        }
        // the ties of one chord bulging one way, given its heads in their order
        for (group in ties.filter { side(it) in crowded }.groupBy { side(it) }.values) {
            val heads = chordOf(group.first().start).ifEmpty { listOf(group.first().start) }.sortedBy { it.head.box.centerY }
            val order = group.sortedBy { it.left.y }
            val ending = order.map { tie -> heads.map { head -> if (begins(tie.left, head)) ending(tie.right, head) else false to null } }
            // fewest ties left out, then least cost: dp[i][j] for the first i ties on the first j heads
            val n = order.size
            val m = heads.size
            val dp = Array(n + 1) { DoubleArray(m + 1) { Double.MAX_VALUE } }
            val taken = Array(n + 1) { IntArray(m + 1) } // 0 head skipped, 1 tie on head, 2 tie left out
            for (j in 0..m) dp[0][j] = 0.0
            for (i in 1..n) for (j in 0..m) {
                dp[i][j] = dp[i - 1][j] + LEFT_OUT
                taken[i][j] = 2
                if (j > 0 && dp[i][j - 1] < dp[i][j]) {
                    dp[i][j] = dp[i][j - 1]
                    taken[i][j] = 0
                }
                if (j > 0 && ending[i - 1][j - 1].first) {
                    val c = dp[i - 1][j - 1] + cost(order[i - 1].left, order[i - 1].bulge, heads[j - 1])
                    if (c < dp[i][j]) {
                        dp[i][j] = c
                        taken[i][j] = 1
                    }
                }
            }
            var i = n
            var j = m
            while (i > 0) when (taken[i][j]) {
                0 -> j--
                2 -> i--
                else -> {
                    starts[heads[j - 1]] = ending[i - 1][j - 1].second
                    i--
                    j--
                }
            }
        }
        return starts
    }

    /** A note or rest being read: what is known of it so far. */
    private data class Draft(
        val measure: Int,
        val box: Box,
        val notes: List<StaffNote> = emptyList(),
        val stem: Stem = Stem.NONE,
        val stemLine: DrawnLine? = null,
        val type: NoteType? = null,
        val rest: Boolean = false,
        val grace: Boolean = false,
        var dots: Int = 0,
        var staccato: Boolean = false,
        /** The beams on its stem, from the outer one (at the stem's end) in. */
        val beams: List<Beam> = emptyList(),
        var beamMarks: List<BeamMark> = emptyList(),
        var arpeggiate: Boolean = false,
        var fermata: Boolean = false,
    ) {
        val x: Double get() = box.left
    }

    /**
     * The notes on one stem make one chord: a stem runs from a head's side (its right side when up,
     * its left side when down) past it. A head with no stem (a whole note) joins the heads it touches.
     */
    private fun chords(reading: StaffReading, stems: List<DrawnLine>, space: Double): List<Draft> {
        val byStem = LinkedHashMap<DrawnLine, MutableList<StaffNote>>()
        val stemless = mutableListOf<StaffNote>()
        for (note in reading.notes) {
            val head = note.head.box
            val touching = if (headValue(note.head.name) == NoteType.WHOLE || headValue(note.head.name) == NoteType.BREVE) emptyList()
            else stems.filter { line ->
                val top = minOf(line.y1, line.y2)
                val bottom = maxOf(line.y1, line.y2)
                minOf(abs(line.x1 - head.right), abs(line.x1 - head.left)) < 0.35 * space &&
                    head.centerY >= top - 0.6 * space && head.centerY <= bottom + 0.6 * space
            }
            // a head with a stem up on its right and one down on its left is struck by two voices
            // (a melody and its accompaniment on one staff): a note of both chords
            val up = touching.filter { abs(it.x1 - head.right) < 0.35 * space && minOf(it.y1, it.y2) < head.centerY - space }
                .minByOrNull { abs(it.x1 - head.right) }
            val down = touching.filter { abs(it.x1 - head.left) < 0.35 * space && maxOf(it.y1, it.y2) > head.centerY + space }
                .minByOrNull { abs(it.x1 - head.left) }
            val chosen = if (up != null && down != null && up !== down) listOf(up, down)
            else listOfNotNull(touching.minByOrNull { minOf(abs(it.x1 - head.right), abs(it.x1 - head.left)) })
            if (chosen.isEmpty()) stemless.add(note) else chosen.forEach { byStem.getOrPut(it) { mutableListOf() } += note }
        }
        // A black or half head has a stem: one too far from it (a scan's head read from a piece a
        // staff line cut off, its box shifted) joins the stem whose heads it is stacked with, in its
        // span (Mistral gagnant, the rolled chords of half notes: the lowest note played after)
        for (note in stemless.toList()) {
            val value = headValue(note.head.name)
            if (value == NoteType.WHOLE || value == NoteType.BREVE) continue
            val head = note.head.box
            val line = byStem.entries.firstOrNull { (line, onLine) ->
                head.centerY >= minOf(line.y1, line.y2) - 0.6 * space && head.centerY <= maxOf(line.y1, line.y2) + 0.6 * space &&
                    onLine.any { other ->
                        headValue(other.head.name) == value && other.measure == note.measure &&
                            minOf(head.right, other.head.box.right) - maxOf(head.left, other.head.box.left) >= STACKED * space
                    }
            }?.key ?: continue
            byStem.getValue(line) += note
            stemless.remove(note)
        }
        // A stem holds notes of one value: black and half heads on one line are two voices' stems
        // drawn end to end (chords whose stem runs up to the melody's half note).
        val stemmed = byStem.flatMap { (line, onLine) ->
            onLine.groupBy { headValue(it.head.name) }.map { (value, notes) ->
                val top = minOf(line.y1, line.y2)
                val bottom = maxOf(line.y1, line.y2)
                val headsY = notes.map { it.head.box.centerY }.average()
                Draft(
                    measure = notes.first().measure,
                    box = union(notes.map { it.head.box }),
                    notes = notes,
                    stem = if (bottom - headsY < headsY - top) Stem.UP else Stem.DOWN,
                    stemLine = line,
                    type = value,
                )
            }
        }
        // Stemless heads that touch (a whole-note chord, its seconds side by side) are one chord, and
        // so are those set a little apart (two voices on one note: one after the other, two whole
        // notes would last two measures, Pas de boogie woogie measure 15).
        val groups = mutableListOf<MutableList<StaffNote>>()
        for (note in stemless.sortedBy { it.head.box.left }) {
            groups.lastOrNull { group ->
                group.first().measure == note.measure && group.any { note.head.box.left <= it.head.box.right + 0.5 * space }
            }?.add(note) ?: groups.add(mutableListOf(note))
        }
        val whole = groups.map { notes ->
            Draft(notes.first().measure, union(notes.map { it.head.box }), notes, type = notes.mapNotNull { headValue(it.head.name) }.maxByOrNull { it.length } ?: NoteType.QUARTER)
        }
        return stemmed + whole
    }

    /** The beams at the end of a chord's stem, from the outer one (at the stem's end) in. */
    private fun beamsAt(chord: Draft, beams: List<Beam>, space: Double): List<Beam> {
        val stem = chord.stemLine ?: return emptyList()
        val x = stem.x1
        val top = minOf(stem.y1, stem.y2)
        val bottom = maxOf(stem.y1, stem.y2)
        val up = chord.stem == Stem.UP
        val end = if (up) top else bottom
        // how far along the stem from its end a beam may lie: never past the heads
        val reach = minOf(4.0 * space, (bottom - top) - 1.0 * space)
        val inward = { beam: Beam -> if (up) beam.yAt(x) - end else end - beam.yAt(x) }
        // a beam ends on its stems: a sixteenth's short beam stops short of the next one
        return beams.filter { beam -> x >= beam.left - 0.2 * space && x <= beam.right + 0.2 * space && inward(beam) in -0.6 * space..reach }
            .sortedBy(inward)
    }

    /**
     * What each beam does at each stem it is on: it begins at its leftmost stem, ends at its
     * rightmost one, goes on between; a beam on one stem only is a hook, pointing to the side of
     * the stem it lies on.
     */
    private fun beamMarks(drafts: List<Draft>) {
        val stemsOf = java.util.IdentityHashMap<Beam, MutableList<Draft>>()
        drafts.forEach { draft -> draft.beams.forEach { stemsOf.getOrPut(it) { mutableListOf() } += draft } }
        for (draft in drafts) {
            val x = draft.stemLine?.x1 ?: continue
            draft.beamMarks = draft.beams.map { beam ->
                val xs = stemsOf[beam].orEmpty().mapNotNull { it.stemLine?.x1 }
                when {
                    xs.size <= 1 -> if (beam.right - x < x - beam.left) BeamMark.BACKWARD_HOOK else BeamMark.FORWARD_HOOK
                    xs.none { it < x } -> BeamMark.BEGIN
                    xs.none { it > x } -> BeamMark.END
                    else -> BeamMark.CONTINUE
                }
            }
        }
    }

    /**
     * The rolled chords: a wavy line drawn upright (in pieces, each taller than wide; a trill's line
     * lies flat) just before the chord, at its height.
     */
    private fun arpeggios(drafts: List<Draft>, symbols: List<DrawnGlyph>, space: Double) {
        val wiggles = symbols.filter { it.name.orEmpty().startsWith("wiggle") && it.box.height > it.box.width }
        for (chord in drafts.filter { !it.rest }) {
            chord.arpeggiate = wiggles.any { wiggle ->
                wiggle.box.right >= chord.box.left - 2.0 * space && wiggle.box.right <= chord.box.left + 0.2 * space &&
                    wiggle.box.bottom >= chord.box.top - space && wiggle.box.top <= chord.box.bottom + space
            }
        }
    }

    /** The notes and rests held by a fermata: the nearest one under it (or over it, a fermata below), in its width. */
    private fun fermatas(drafts: List<Draft>, symbols: List<DrawnGlyph>, space: Double) {
        symbols.filter { it.name.orEmpty().startsWith("fermata") }.forEach { fermata ->
            val below = fermata.name.orEmpty().contains("Below")
            drafts.filter {
                fermata.box.centerX >= it.box.left - 0.5 * space && fermata.box.centerX <= it.box.right + 0.5 * space &&
                    if (below) fermata.box.top >= it.box.centerY else fermata.box.bottom <= it.box.centerY
            }.minByOrNull { abs(it.box.centerY - fermata.box.centerY) }?.fermata = true
        }
    }

    /** A black note's value: a quarter, less by each flag or beam ([beams]) at the end of its stem. */
    private fun blackValue(chord: Draft, beams: List<Beam>, symbols: List<DrawnGlyph>, space: Double): NoteType {
        val stem = chord.stemLine ?: return NoteType.QUARTER
        val x = stem.x1
        val end = if (chord.stem == Stem.UP) minOf(stem.y1, stem.y2) else maxOf(stem.y1, stem.y2)
        val beamCount = beams.size
        val flagCount = symbols.filter { it.name.orEmpty().startsWith("flag") }
            .filter { flag ->
                abs(flag.box.left - x) < 0.5 * space &&
                    flag.box.bottom >= end - 1.0 * space && flag.box.top <= end + 1.0 * space
            }
            .maxOfOrNull { FLAG.find(it.name.orEmpty())?.groupValues?.get(1)?.toIntOrNull()?.let(::flagsOf) ?: 0 } ?: 0
        return NoteType.withBeams(maxOf(beamCount, flagCount)) ?: NoteType.HUNDRED_TWENTY_EIGHTH
    }

    /** 8 → 1 flag, 16 → 2, 32 → 3... */
    private fun flagsOf(denominator: Int): Int = Integer.numberOfTrailingZeros(denominator) - 2

    private val FLAG = Regex("^flag(\\d+)")

    /** An x head (a drum's, with no pitch): SMuFL's noteheadX… and noteheadCircleX… */
    private fun crossHead(name: String?): Boolean = name?.let { it.startsWith("noteheadX") || it.startsWith("noteheadCircleX") } == true

    /** The value a head shows by itself (whole, half), null for a black one (its stem says the rest). */
    private fun headValue(name: String?): NoteType? = when {
        name == null -> null
        name.contains("DoubleWhole") -> NoteType.BREVE
        name.contains("Whole") -> NoteType.WHOLE
        name.contains("Half") -> NoteType.HALF
        else -> null
    }

    private fun rests(reading: StaffReading): List<Draft> {
        val staff = reading.staff
        return reading.symbols.filter { glyph ->
            // a rest drawn under a head is hidden by it: nothing a reader sees
            reading.notes.none { covered(glyph.box, it.head.box) >= 0.5 }
        }.mapNotNull { glyph ->
            val type = when (glyph.name) {
                "restDoubleWhole" -> NoteType.BREVE
                // drawn alike: a whole rest hangs from a line, a half rest sits on one
                "restWhole", "restHalf" -> if (!onLine(staff, glyph.box.top) && onLine(staff, glyph.box.bottom)) NoteType.HALF else NoteType.WHOLE
                "restQuarter" -> NoteType.QUARTER
                "rest8th" -> NoteType.EIGHTH
                "rest16th" -> NoteType.SIXTEENTH
                "rest32nd" -> NoteType.THIRTY_SECOND
                "rest64th" -> NoteType.SIXTY_FOURTH
                "rest128th" -> NoteType.HUNDRED_TWENTY_EIGHTH
                else -> return@mapNotNull null
            }
            Draft(reading.barlines.count { it < glyph.box.centerX }, glyph.box, type = type, rest = true)
        }
    }

    /** Whether [y] is on a line of the staff, or where a ledger line would be. */
    private fun onLine(staff: Staff, y: Double): Boolean {
        val halfSpaces = (staff.bottom - y) / (staff.space / 2)
        val step = Math.round(halfSpaces)
        return step % 2 == 0L && abs(halfSpaces - step) < 0.35
    }

    /**
     * The dots of each note or rest. A dot over or under a chord's heads (in their width, above or
     * below them) is its staccato: drawn like an augmentation dot, told apart by where it sits. The
     * other dots are augmentation dots: one belongs to the nearest note or rest on its left whose
     * head (or rest) it sits beside; repeat dots by a barline are not. Several in a row are a double
     * dot.
     */
    private fun dots(drafts: List<Draft>, reading: StaffReading, space: Double): Map<Draft, List<DrawnGlyph>> {
        val owned = java.util.IdentityHashMap<Draft, MutableList<DrawnGlyph>>()
        val chords = drafts.filter { !it.rest }
        val allDots = reading.symbols.filter { it.name == "augmentationDot" }
        // repeat dots: by a barline, two one over the other, a space apart
        fun isRepeatDot(dot: DrawnGlyph) = reading.barlines.any { abs(it - dot.box.centerX) < 1.2 * space } &&
            allDots.any { other -> other !== dot && abs(other.box.centerX - dot.box.centerX) < 0.3 * space && abs(abs(other.box.centerY - dot.box.centerY) - space) < 0.3 * space }
        // a dot just after a head, at its height, is its augmentation dot before any staccato (a
        // dotted quarter's dot against the beam of the voice under it: Mistral gagnant, 39)
        fun dotOfAHead(dot: DrawnGlyph) = chords.any { chord ->
            val gap = dot.box.left - chord.box.right
            gap >= -0.1 * space && gap <= 0.8 * space && chord.notes.any { abs(it.head.box.centerY - dot.box.centerY) <= 0.6 * space }
        }
        allDots
            .filterNot { isRepeatDot(it) }
            .filterNot { dot -> !dotOfAHead(dot) && staccatoOf(dot, chords, space)?.also { it.staccato = true } != null }
            // another dot drawn on a head is some other mark
            .filter { dot -> reading.notes.none { overlap(it.head.box, dot.box) } }
            .sortedBy { it.box.left }
            .forEach { dot ->
                fun beside(draft: Draft, reach: Double, height: Double): Boolean {
                    val gap = dot.box.left - draft.box.right
                    return gap >= -0.2 * space && gap <= reach &&
                        if (draft.rest) dot.box.centerY >= draft.box.top - 0.5 * space && dot.box.centerY <= draft.box.bottom + 0.5 * space
                        else draft.notes.any { abs(it.head.box.centerY - dot.box.centerY) <= height }
                }
                (
                    drafts.filter { beside(it, 2.5 * space + 1.2 * space * (owned[it]?.size ?: 0), 0.75 * space) }.maxByOrNull { it.box.right }
                        // else a dot moved a space down off its head, out of another voice's beam
                        // (Mistral gagnant, 39), right after it
                        ?: drafts.filter { !it.rest && owned[it] == null && beside(it, 1.0 * space, 1.15 * space) }.maxByOrNull { it.box.right }
                    )?.let { owned.getOrPut(it) { mutableListOf() } += dot }
            }
        for ((draft, list) in owned) {
            // one row of dots per head: the longest row is the chord's
            draft.dots = list.groupBy { Math.round(it.box.centerY / (0.5 * space)) }.values.maxOf { it.size }
        }
        return owned
    }

    /**
     * Two voices on one stem told apart by their dots: every head of a dotted chord has its dot,
     * so a chord whose heads far apart (over a space and a half) are dotted for some and not for
     * the others is two notes. The dotted heads are a note of their own, worth what their head is
     * worth when the beams or flag are the others' (a dotted quarter over the first eighth of a
     * group: Mistral gagnant's 12/8, 30; read as one dotted eighth, the measure ran long). Not
     * when each head with no dot starts a tie: its dot, against the tie, was lost in it (Mistral
     * gagnant, 50: a dotted chord tied over, its top note read short in a voice of its own).
     */
    private fun dottedVoices(drafts: List<Draft>, dots: Map<Draft, List<DrawnGlyph>>, space: Double, ties: Map<StaffNote, StaffNote?>): List<Draft> = drafts.flatMap { draft ->
        val own = dots[draft]
        if (draft.rest || own == null || draft.notes.size < 2) return@flatMap listOf(draft)
        val dotted = draft.notes.filter { note -> own.any { abs(it.box.centerY - note.head.box.centerY) <= 0.75 * space } }
        val plain = draft.notes.filter { note -> dotted.none { it === note } }
        if (dotted.isEmpty() || plain.isEmpty() || plain.all { it in ties } ||
            plain.any { p -> dotted.any { abs(p.head.box.centerY - it.head.box.centerY) < 1.5 * space } }
        ) return@flatMap listOf(draft)
        val short = draft.type?.let { it.length < NoteType.QUARTER.length } ?: false
        val headType = headValue(dotted.first().head.name) ?: NoteType.QUARTER
        // each with its own heads' box: one over the other, they are two voices struck together
        fun box(notes: List<StaffNote>) =
            Box(notes.minOf { it.head.box.left }, notes.minOf { it.head.box.top }, notes.maxOf { it.head.box.right }, notes.maxOf { it.head.box.bottom })
        listOf(
            draft.copy(notes = plain, box = box(plain)).also { it.dots = 0 },
            draft.copy(notes = dotted, box = box(dotted), type = if (short) headType else draft.type, beams = if (short) emptyList() else draft.beams)
                .also { it.dots = draft.dots },
        )
    }

    /**
     * The chord a dot is the staccato of: the nearest one it is over or under, in its heads' width
     * (pressed against the outer head, it can overlap its edge), and close: in the space next to
     * the outer head, or just past the stem's end.
     */
    private fun staccatoOf(dot: DrawnGlyph, chords: List<Draft>, space: Double): Draft? {
        val x = dot.box.centerX
        val y = dot.box.centerY
        return chords.filter {
            val above = y < it.box.top + 0.25 * space && abs(y - it.box.top) <= 1.0 * space
            val below = y > it.box.bottom - 0.25 * space && abs(y - it.box.bottom) <= 1.0 * space
            x >= it.box.left - 0.1 * space && x <= it.box.right + 0.1 * space &&
                // by the heads on the side away from the stem: a dot on the stem's side, between a
                // head and its beam, is another voice's dot (a dotted quarter's over the first
                // eighth of a group: Mistral gagnant, 39)
                (when (it.stem) {
                    Stem.UP -> below
                    Stem.DOWN -> above
                    else -> above || below
                } || it.stemLine?.let { stem ->
                    // past the stem's end (clear of a beam there), not along it
                    val end = if (it.stem == Stem.UP) minOf(stem.y1, stem.y2) else maxOf(stem.y1, stem.y2)
                    abs(y - end) <= 1.25 * space && (if (it.stem == Stem.UP) y < end - 0.3 * space else y > end + 0.3 * space)
                } == true)
        }
            .minByOrNull { minOf(abs(y - it.box.top), abs(y - it.box.bottom)) }
    }

    /**
     * Voices and onsets of one measure. Two voices when notes on two stems are struck together:
     * - a stem up over a stem down: the stems up are voice 1, down voice 2, a rest goes by the side
     *   of the middle line it lies on;
     * - two stems the same way (a melody over chords): the notes above the gap between them are
     *   voice 1, below it voice 2.
     * Else a rest drawn beside a chord, at its time, is another voice's (voice 2 under the chords,
     * voice 1 over them); else everything is one voice. A voice is silent until it shows: an event
     * drawn at the time of another voice's starts then (the rests before it are hidden).
     */
    private fun timed(items: List<Draft>, staff: Staff, tuplets: List<Tuplet>, ties: Map<StaffNote, StaffNote?>, owners: Map<StaffNote, List<Draft>>): List<PlacedEvent> {
        // the notes a tie read ends on
        val tieEnds = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<StaffNote, Boolean>()).apply { ties.values.filterNotNull().forEach { add(it) } }
        val space = staff.space
        val chords = items.filter { !it.rest && !it.grace }
        // chords on two stems struck together: a stem up beside a stem down (heads side by side
        // for a second), or two stems on one side (a melody over chords, all stems up)
        val together = chords.flatMap { a ->
            chords.filter { b ->
                a !== b && (a.box.centerY < b.box.centerY || (a.box == b.box && a.stem == Stem.UP && b.stem == Stem.DOWN)) &&
                    abs(a.x - b.x) < (if (a.stem != b.stem && a.stem != Stem.NONE && b.stem != Stem.NONE) 1.3 else 0.3) * space
            }.map { b -> a to b }
        }
        // a head shared by a stem up and a stem down says the stems tell the voices, whatever a pair
        // of stems one way struck together says (Lettre à France, measure 15: the shared B♭s down
        // went to the upper voice, which overflowed its measure)
        val sharedHead = together.any { (a, b) -> a.box == b.box && a.stem == Stem.UP && b.stem == Stem.DOWN }
        val byStem = sharedHead || together.all { (upper, lower) -> upper.stem == Stem.UP && lower.stem == Stem.DOWN }
        // a whole note (no stem) struck with notes on stems: it is a voice, the notes on stems the
        // other, however low they go (no line between the voices then)
        val wholeVoice = when {
            byStem || together.isEmpty() -> null
            together.all { (upper, lower) -> lower.stem == Stem.NONE && upper.stem != Stem.NONE } -> 2
            together.all { (upper, lower) -> upper.stem == Stem.NONE && lower.stem != Stem.NONE } -> 1
            else -> null
        }
        // where the upper voice ends and the lower one begins, when the stems do not say it
        val split = together.map { (upper, lower) -> (upper.box.bottom + lower.box.top) / 2 }.average()
        val middle = staff.top + 2 * space
        // rest → whether it lies under the chord it is drawn beside
        val besideRests = java.util.IdentityHashMap<Draft, Boolean>()
        // the stems of the chords a rest is drawn over (they are the lower voice), and under (the upper one)
        val lowerStems = mutableSetOf<Stem>()
        val upperStems = mutableSetOf<Stem>()
        if (together.isEmpty()) {
            items.filter { it.rest }.forEach { rest ->
                chords.firstOrNull { sharedWidth(rest.box, it.box) >= 0.3 * space }?.let { chord ->
                    val under = rest.box.centerY > chord.box.centerY
                    besideRests[rest] = under
                    (if (under) upperStems else lowerStems) += chord.stem
                }
            }
        }
        // the stems say the voices when the chords beside rests have one stem (or none: a whole
        // note) and other chords another: a half or whole note under a rest, the notes after the
        // rest stem up. The chords like those beside rests are their voice, the others the other one.
        val besideStem = (lowerStems + upperStems).singleOrNull()
        val stemVoices = besideStem != null && chords.any { it.stem != besideStem }
        // rests under the chords of one stem and over those of the other: that stem is the upper
        // voice, the other the lower one (Pas de boogie woogie, measure 41)
        val bothSides = upperStems.size == 1 && lowerStems.size == 1 && upperStems != lowerStems
        // a whole rest drawn with notes it lies beside none of rests the whole measure in a voice of
        // its own: over the notes the upper voice (Pas de boogie woogie, 10: the melody rests, the
        // choir holds its chord)
        val notesY = chords.map { it.box.centerY }.average()
        val wholeRest = items.singleOrNull { it.rest && it.type == NoteType.WHOLE }
            ?.takeIf { together.isEmpty() && besideRests.isEmpty() && chords.isNotEmpty() && items.count { it.rest } == 1 }
        val wholeRestVoice = wholeRest?.let { if (it.box.centerY < notesY) 1 else 2 }
        fun voiceOf(draft: Draft): Int = when {
            wholeRestVoice != null -> if (draft === wholeRest) wholeRestVoice else 3 - wholeRestVoice
            together.isEmpty() && besideRests.isEmpty() -> 1
            together.isEmpty() && bothSides && !draft.rest -> if (draft.stem in lowerStems) 2 else 1
            together.isEmpty() && stemVoices && !draft.rest -> {
                val besideVoice = if (lowerStems.isNotEmpty()) 2 else 1
                if (draft.stem == besideStem) besideVoice else 3 - besideVoice
            }
            // a rest beside no chord, when rests lie under chords: the voice of the rest at its height
            // (a voice's rests are drawn at one height: a whole note over chords, their rests under it)
            together.isEmpty() -> besideRests[draft]?.let { under -> if (under) 2 else 1 }
                ?: when {
                    !besideRests.containsValue(true) -> 2
                    draft.rest -> besideRests.entries.minBy { abs(it.key.box.centerY - draft.box.centerY) }.let { if (it.value) 2 else 1 }
                    else -> 1
                }
            wholeVoice != null && !draft.rest -> if (draft.stem == Stem.NONE) wholeVoice else 3 - wholeVoice
            !byStem -> if (draft.box.centerY > split) 2 else 1
            draft.stem == Stem.UP -> 1
            draft.stem == Stem.DOWN -> 2
            else -> if (draft.box.centerY > middle + 0.5 * space) 2 else 1
        }
        val result = mutableListOf<PlacedEvent>()
        // the voice with the most events first: the others start where they line up with it
        val timedBefore = mutableListOf<Pair<Draft, Fraction>>()
        for ((voice, inVoice) in items.groupBy(::voiceOf).entries.sortedByDescending { it.value.size }) {
            var time = Fraction.ZERO
            val sorted = inVoice.sortedBy { it.x }
            val ratios = java.util.IdentityHashMap<Draft, Fraction>()
            for (tuplet in tuplets) {
                val under = sorted.filter { !it.grace && tuplet.holds(it, space) }
                if (tuplet.fits(under)) under.forEach { ratios[it] = tuplet.ratio }
            }
            for (draft in sorted) {
                if (!draft.grace) {
                    timedBefore.filter { (other, _) -> !other.grace && sharedWidth(draft.box, other.box) >= 0.3 * space }
                        .maxOfOrNull { it.second }?.let { if (it > time) time = it }
                }
                val duration = Duration(draft.type ?: NoteType.QUARTER, draft.dots, ratios[draft] ?: Fraction.of(1))
                val event = if (draft.rest) {
                    Rest(duration, time, voice, wholeMeasure = duration.type == NoteType.WHOLE && sorted.size == 1, fermata = draft.fermata)
                } else {
                    val notes = draft.notes.sortedBy { it.step }
                    Chord(
                        notes.map { it.pitch }, duration, draft.stem, time, voice, draft.grace,
                        if (draft.staccato) setOf(Articulation.STACCATO) else emptySet(),
                        draft.beamMarks,
                        draft.notes.firstOrNull()?.octaves ?: 0,
                        // a head shared by two stems ties in the voice whose stem the note it ends on has
                        notes.indices.filter { k ->
                            val note = notes[k]
                            val stems = owners[note].orEmpty().map { it.stem }
                            // the stems of the note it ends on, none of them this head's (a whole note): the stem up's
                            val endStems = ties[note]?.let { end -> owners[end].orEmpty().map { it.stem }.filter { it in stems } }.orEmpty()
                            // both shared too: the melody's, the stem up's (Lettre à France, measure 15)
                            note in ties && (stems.size < 2 || if (endStems.size != 1) draft.stem == Stem.UP else draft.stem in endStems)
                        }.toSet(),
                        notes.withIndex().mapNotNull { (i, note) -> note.accidental?.let { i to it } }.toMap(),
                        draft.arpeggiate,
                        draft.fermata,
                        crossHeads = notes.indices.filter { crossHead(notes[it].head.name) }.toSet(),
                        tieEnds = notes.indices.filter { notes[it] in tieEnds }.toSet(),
                        openTies = notes.indices.filter { notes[it] in ties && ties[notes[it]] == null }.toSet(),
                    )
                }
                result += PlacedEvent(event, draft.box)
                timedBefore += draft to time
                if (!draft.grace) time += duration.length
            }
        }
        return result.sortedWith(compareBy<PlacedEvent>({ it.event.onset }, { it.event.voice }))
    }

    /**
     * A tuplet's number and the stretch of the staff it covers, from [left] to [right]: its notes
     * last [ratio] of what they show (2/3 for a triplet).
     */
    private class Tuplet(val count: Int, val left: Double, val right: Double) {
        val ratio: Fraction = Fraction.of(normal(count).toLong(), count.toLong())

        /**
         * Whether the note or rest is under it: its stem (or its middle) between the ends; a rest
         * at least partly (a bracket's hook can stand right of the middle of the rest it starts on).
         */
        fun holds(draft: Draft, space: Double): Boolean {
            if (draft.rest) return minOf(draft.box.right, right) - maxOf(draft.box.left, left) >= 0.25 * space
            val x = draft.stemLine?.x1 ?: draft.box.centerX
            return (x >= left - 0.1 * space && x <= right + 0.1 * space) || draft.box.centerX in left..right
        }

        /**
         * Whether the notes under it make a tuplet: together they last [count] times one note
         * value (a quarter and an eighth under "3" are three eighths), which a fingering's "3" over
         * one note does not.
         */
        fun fits(under: List<Draft>): Boolean {
            if (under.isEmpty()) return false
            val written = under.fold(Fraction.ZERO) { sum, it -> sum + Duration(it.type ?: NoteType.QUARTER, it.dots).length }
            val unit = written * Fraction.of(1, count.toLong())
            return unit.numerator == 1L && unit.denominator.countOneBits() == 1
        }

        private companion object {
            /** How many of the written notes the tuplet's take the time of: 3 in the time of 2... */
            fun normal(count: Int): Int = when (count) {
                2 -> 3
                4 -> 3
                else -> Integer.highestOneBit(count - 1)
            }
        }
    }

    /**
     * The tuplets of a staff: a number ("tuplet3"), and the notes it covers. Those are between the
     * hooks of its bracket when it has one; else under the beam it sits on.
     */
    private fun tuplets(reading: StaffReading, lines: List<DrawnLine>, beams: List<Beam>, space: Double): List<Tuplet> =
        reading.symbols.mapNotNull { glyph ->
            val count = TUPLET.find(glyph.name.orEmpty())?.groupValues?.get(1)?.toInt() ?: return@mapNotNull null
            val number = glyph.box
            val hooks = lines.filter { it.isVertical && it.length <= 1.2 * space && abs((it.y1 + it.y2) / 2 - number.centerY) <= 1.5 * space }
            val left = hooks.filter { it.x1 < number.left && number.left - it.x1 <= 8 * space }.maxOfOrNull { it.x1 }
            val right = hooks.filter { it.x1 > number.right && it.x1 - number.right <= 8 * space }.minOfOrNull { it.x1 }
            left?.let { l -> right?.let { r -> Tuplet(count, l, r) } }
                ?: beams.filter { number.centerX in it.left..it.right && abs(it.yAt(number.centerX) - number.centerY) <= 2.5 * space }
                    .minByOrNull { abs(it.yAt(number.centerX) - number.centerY) }
                    ?.let { Tuplet(count, it.left, it.right) }
        }

    private val TUPLET = Regex("^tuplet([0-9])$")

    /**
     * The thin upright lines that may be stems, a stem drawn in pieces (one from the heads, one on
     * to the beam) joined into one.
     */
    private fun stems(lines: List<DrawnLine>, space: Double): List<DrawnLine> {
        val pieces = lines.filter { it.isVertical && it.width < 0.3 * space && it.length >= 0.5 * space }
            .map { DrawnLine(it.x1, minOf(it.y1, it.y2), it.x1, maxOf(it.y1, it.y2), it.width) }
            .sortedBy { it.x1 }
        // the pieces on one x, then each run of them that touch, top to bottom
        val columns = mutableListOf<MutableList<DrawnLine>>()
        for (piece in pieces) {
            columns.lastOrNull()?.takeIf { abs(it.first().x1 - piece.x1) < 0.1 * space }?.add(piece) ?: columns.add(mutableListOf(piece))
        }
        val joined = columns.flatMap { column ->
            column.sortedBy { it.y1 }.fold(mutableListOf<DrawnLine>()) { runs, piece ->
                runs.lastOrNull()
                    ?.takeIf { piece.y1 <= it.y2 + 0.2 * space }
                    ?.let { runs[runs.lastIndex] = DrawnLine(it.x1, it.y1, it.x1, maxOf(it.y2, piece.y2), it.width) }
                    ?: runs.add(piece)
                runs
            }
        }
        return joined.filter { it.length >= 1.5 * space }
    }

    /** A beam: a thick bar, flat or slanting, its middle at [yLeft] on its left end and [yRight] on its right one. */
    internal class Beam(val left: Double, val right: Double, val yLeft: Double, val yRight: Double) {
        fun yAt(x: Double): Double = yLeft + (yRight - yLeft) * ((x - left) / (right - left)).coerceIn(0.0, 1.0)
    }

    /**
     * The page's beams: a flat one may come as a thick line (a filled rectangle read as a line), a
     * slanting one as a four-cornered shape with upright ends; half a space thick or so.
     */
    internal fun beams(page: PageDrawing, space: Double): List<Beam> {
        val thick = 0.3 * space..0.9 * space
        val flat = page.lines.filter { it.isHorizontal && it.width in thick && it.length >= 0.8 * space }
            .map { Beam(minOf(it.x1, it.x2), maxOf(it.x1, it.x2), it.y1, it.y2) }
        val slanted = page.shapes.filter { !it.curved }.mapNotNull { shape ->
            val corners = shape.corners()
            if (corners.size != 4) return@mapNotNull null
            val sorted = corners.sortedBy { it.x }
            val leftEnd = sorted.take(2)
            val rightEnd = sorted.takeLast(2)
            if (abs(leftEnd[0].x - leftEnd[1].x) > 0.1 * space || abs(rightEnd[0].x - rightEnd[1].x) > 0.1 * space) return@mapNotNull null
            if (rightEnd[0].x - leftEnd[0].x < 0.8 * space) return@mapNotNull null
            if (abs(leftEnd[0].y - leftEnd[1].y) !in thick || abs(rightEnd[0].y - rightEnd[1].y) !in thick) return@mapNotNull null
            Beam(leftEnd[0].x, rightEnd[0].x, (leftEnd[0].y + leftEnd[1].y) / 2, (rightEnd[0].y + rightEnd[1].y) / 2)
        }
        // MuseScore 3 draws some beams twice, one over the other
        val grid = 0.05 * space
        val distinct = (flat + slanted).distinctBy { beam -> listOf(beam.left, beam.right, beam.yLeft, beam.yRight).map { Math.round(it / grid) } }
        return joined(distinct, space)
    }

    /**
     * Beams drawn in pieces from stem to stem (Verovio does) made whole: a piece that starts where
     * another ends, at its height and its slant, goes on with it. Otherwise the stem where they meet
     * would count each piece as a beam of its own.
     */
    private fun joined(beams: List<Beam>, space: Double): List<Beam> {
        val result = mutableListOf<Beam>()
        for (beam in beams.sortedBy { it.left }) {
            val index = result.indexOfFirst { before ->
                abs(beam.left - before.right) < 0.1 * space &&
                    abs(beam.yLeft - before.yRight) < 0.1 * space &&
                    abs(slope(beam) - slope(before)) < 0.05
            }
            if (index < 0) {
                result += beam
            } else {
                val before = result[index]
                result[index] = Beam(before.left, beam.right, before.yLeft, beam.yRight)
            }
        }
        return result
    }

    private fun slope(beam: Beam): Double = (beam.yRight - beam.yLeft) / maxOf(beam.right - beam.left, 1e-6)

    private fun overlap(a: Box, b: Box): Boolean =
        a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom

    /** How wide [a] and [b] lie over each other (negative when apart). */
    private fun sharedWidth(a: Box, b: Box): Double = minOf(a.right, b.right) - maxOf(a.left, b.left)

    /** How much of [a]'s area [b] covers, from 0 to 1. */
    private fun covered(a: Box, b: Box): Double {
        val width = minOf(a.right, b.right) - maxOf(a.left, b.left)
        val height = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        val area = a.width * a.height
        return if (width <= 0 || height <= 0 || area <= 0) 0.0 else width * height / area
    }

    private fun union(boxes: List<Box>): Box =
        Box(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom })
}
