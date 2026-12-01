package com.musigatto.fosscore.pdfscore

import com.musigatto.fosscore.pdfscore.music.Chord
import com.musigatto.fosscore.pdfscore.music.Lyric
import com.musigatto.fosscore.pdfscore.music.Lyric.Syllabic
import kotlin.math.abs

/**
 * Reads the lyrics of a system and gives each syllable to the note it is sung on.
 * - A text is a lyric unless it is only digits (a measure number), a tempo's "= 62", a direction
 *   ("Rall."), or written left of the staves (an instrument's name).
 * - It belongs to the top staff when written over it (a song's words over its accompaniment), else
 *   to the staff it is written under.
 * - Words close together come as one run: each word's place is estimated from its characters, and
 *   it goes to the nearest note of the staff's upper voice still free, left to right.
 * - A syllable ending with a hyphen (or followed by one) begins or goes on a word; the next one goes
 *   on or ends it.
 * - Each line of lyrics of a staff (a verse, a second voice's "ouh") goes to the notes on its own,
 *   numbered from the top: mixed, the words of one line took the notes of the other.
 * - A word read from the pixels ([DrawnText.READ_LYRICS_FONT]) comes with its width: its middle is
 *   known, not estimated.
 */
/** A syllable sung where it is written, at [x], with no note drawn under it (lyrics over a piano part). */
data class PlacedLyric(val x: Double, val lyric: Lyric)

object Lyrics {
    /**
     * The [staves] of a system (each read, and its measures; [braces] as the system's) with their
     * lyrics. A line of lyrics between two systems goes to the one whose staff it is nearer, among
     * the staves that may sing ([singers]: those of the page but a keyboard's left hand): under
     * the one above, or over the one below, never both.
     */
    fun attach(
        page: PageDrawing,
        staves: List<Pair<StaffReading, List<MeasureReading>>>,
        singers: List<Staff> = emptyList(),
        braces: List<IntRange> = emptyList(),
    ): List<Pair<StaffReading, List<MeasureReading>>> {
        val top = staves.firstOrNull()?.first?.staff ?: return staves
        val own = staves.map { it.first.staff }.filterIndexed { s, _ -> braces.none { it.last == s && it.first < s } }
        if (own.isEmpty()) return staves
        val others = singers.filter { staff -> own.none { it.top == staff.top && it.left == staff.left } }
        fun distance(text: DrawnText, staff: Staff) = maxOf(0.0, staff.top - text.y, text.y - staff.bottom)
        val byStaff = page.texts.filter { lyricLike(it, top) }
            .filter { text -> others.none { distance(text, it) < own.minOf { s -> distance(text, s) } } }
            .groupBy { text -> staffOf(text, staves) }
        return staves.mapIndexed { s, (reading, measures) ->
            // a keyboard's left hand (the lower staff of its brace) sings nothing: what is under it is no lyric
            if (braces.any { it.last == s && it.first < s }) return@mapIndexed reading to measures
            val texts = byStaff[s] ?: return@mapIndexed reading to measures
            val space = reading.staff.space
            val sung = mutableMapOf<PlacedEvent, List<Lyric>>()
            val floating = mutableListOf<PlacedLyric>()
            // verse 1 is the line nearest the staff: the top one under it, the bottom one over it;
            // a word or two alone on a line (a word read between the lyrics and the staff) after the lines of lyrics
            val (over, under) = rows(texts, space).partition { row -> row.first().y < reading.staff.top }
            (under + over.reversed()).sortedBy { row -> if (row.sumOf { words(it).size } >= FULL_ROW) 0 else 1 }.forEachIndexed { r, row ->
                val line = sung(row.sortedBy { it.x }, measures, space, r + 1)
                line.onNotes.forEach { (note, lyric) -> sung[note] = sung[note].orEmpty() + lyric }
                floating += line.floating
            }
            // a syllable with no note goes to the measure it is written in, between its barlines
            // (after the system's last barline: its last measure, never one more)
            val last = maxOf(reading.barlines.size - 1, measures.maxOfOrNull { it.index } ?: 0, 0)
            val measureOf = { x: Double -> reading.barlines.count { it <= x }.coerceAtMost(last) }
            val byMeasure = floating.groupBy { measureOf(it.x) }
            val read = measures.map { measure ->
                measure.copy(
                    events = measure.events.map { placed -> sung[placed]?.let { placed.copy(event = (placed.event as Chord).copy(lyrics = it)) } ?: placed },
                    lyrics = byMeasure[measure.index].orEmpty(),
                )
            }
            // a measure with no event read keeps its lyrics too
            val empty = byMeasure.filterKeys { m -> read.none { it.index == m } }.map { (m, lyrics) -> MeasureReading(m, emptyList(), lyrics) }
            reading to (read + empty).sortedBy { it.index }
        }
    }

    /** [texts] in lines, top down: a text more than [ROW] spaces under a line's starts the next. */
    private fun rows(texts: List<DrawnText>, space: Double): List<List<DrawnText>> {
        val rows = mutableListOf<MutableList<DrawnText>>()
        for (text in texts.sortedBy { it.y }) {
            val row = rows.lastOrNull()?.takeIf { row -> text.y - row.first().y <= ROW * space }
            if (row != null) row += text else rows += mutableListOf(text)
        }
        return rows
    }

    /** The staff (index) a lyric belongs to: the top one when over it, else the one it is under; -1 for none. */
    private fun staffOf(text: DrawnText, staves: List<Pair<StaffReading, List<MeasureReading>>>): Int {
        val top = staves.first().first.staff
        if (text.y < top.top - 0.3 * top.space && text.y >= top.top - BAND * top.space) return 0
        return staves.withIndex()
            .filter { (_, s) -> text.y > s.first.staff.bottom + 0.5 * s.first.staff.space && text.y <= s.first.staff.bottom + BAND * s.first.staff.space }
            .minByOrNull { (_, s) -> text.y - s.first.staff.bottom }?.index ?: -1
    }

    private fun lyricLike(text: DrawnText, staff: Staff): Boolean {
        val words = text.text.trim()
        // a line read from the pixels over the music (DrawnText.READ_FONT) is words, never a lyric; a
        // dynamic ("mp") or a melisma's line read as underscores is none either
        return text.font != DrawnText.READ_FONT && words.isNotEmpty() && text.x >= staff.left - staff.space && !words.all { it.isDigit() || it.isWhitespace() } &&
            !words.startsWith("=") && !Directions.isWords(words) && !DYNAMIC.matches(words) && !words.all { it == '_' } &&
            !(text.font == DrawnText.READ_LYRICS_FONT && CHORD.matches(words))
    }

    /** One word of a run: its text and the x of its middle, estimated from the characters before it. */
    private class Word(val text: String, val x: Double)

    private fun words(text: DrawnText): List<Word> {
        // a word read from the pixels: its box says where it is. Syllables joined by a hyphen in it
        // ("Pour-quoi") or a hyphen before it ("-quoi") are placed by their share of its letters
        text.width?.let { width ->
            val read = text.text.trim()
            val pieces = Regex("""[$DASHES]+|[^$DASHES]+[$DASHES]?""").findAll(read).toList()
            return pieces.map { piece ->
                val middle = (piece.range.first + piece.range.last + 1) / 2.0 / read.length
                val word = if (piece.value.all { it in DASHES }) "-" else piece.value.replace(Regex("[$DASHES]$"), "-")
                Word(word, text.x + middle * width)
            }
        }
        val char = CHAR_WIDTH * text.size
        // a font's ligatures ("ﬁ" as one glyph) are their letters
        val letters = java.text.Normalizer.normalize(text.text, java.text.Normalizer.Form.NFKC)
        return Regex("""\S+""").findAll(letters).map { Word(it.value, text.x + (it.range.first + it.value.length / 2.0) * char) }.toList()
    }

    /** Each word to the nearest free note of the upper voice, left to right; then the syllables. */
    private fun sung(texts: List<DrawnText>, measures: List<MeasureReading>, space: Double, number: Int): Sung {
        val notes = measures.flatMap { it.events }.filter { (it.event as? Chord)?.let { c -> !c.grace } == true }
        val upper = notes.minOfOrNull { it.event.voice }
        val melody = notes.filter { it.event.voice == upper }.sortedBy { it.box.centerX }
        val taken = mutableMapOf<PlacedEvent, String>()
        var after = Double.NEGATIVE_INFINITY
        val order = mutableListOf<Pair<PlacedEvent?, String>>()
        val xs = mutableListOf<Double>()
        for (word in texts.flatMap { words(it) }) {
            xs += word.x
            // a lone hyphen between syllables only says the word goes on
            if (word.text.all { it == '-' }) {
                order += null to "-"
                continue
            }
            // the upper voice's note; none free there (words written over a piano part, more
            // syllables than its melody has notes), a note of another voice under the word
            fun nearest(among: List<PlacedEvent>) = among.filter { it !in taken && it.box.centerX > after && abs(it.box.centerX - word.x) <= REACH * space }
                .minByOrNull { abs(it.box.centerX - word.x) }
            val note = nearest(melody) ?: nearest(notes)
            note?.let {
                taken[it] = word.text
                after = it.box.centerX
            }
            order += note to word.text
        }
        val result = mutableMapOf<PlacedEvent, Lyric>()
        val floating = mutableListOf<PlacedLyric>()
        var inWord = false
        order.forEachIndexed { i, (note, text) ->
            if (text == "-") {
                inWord = true
                return@forEachIndexed
            }
            val goesOn = text.endsWith("-") || order.getOrNull(i + 1)?.second == "-"
            val syllabic = when {
                inWord && goesOn -> Syllabic.MIDDLE
                inWord -> Syllabic.END
                goesOn -> Syllabic.BEGIN
                else -> Syllabic.SINGLE
            }
            val lyric = Lyric(text.trimEnd('-'), syllabic, number)
            // no note under it: sung where it is written, all the same
            if (note == null) floating += PlacedLyric(xs[i], lyric) else result[note] = lyric
            inWord = goesOn
        }
        return Sung(result, floating)
    }

    /** The syllables of a line of lyrics: on their notes, and [floating] where no note is drawn under them. */
    private class Sung(val onNotes: Map<PlacedEvent, Lyric>, val floating: List<PlacedLyric>)

    /** A line of lyrics has this many words at least, to be numbered before the lines of a word or two. */
    private const val FULL_ROW = 3

    /** How far under a line of lyrics (in spaces, between baselines) a text is still on it: the next line is two or more. */
    private const val ROW = 1.0

    /** A dynamic written as text ("mp", "f", "sfz"): no syllable. */
    private val DYNAMIC = Regex("""^(p{1,4}|f{1,4}|mp|mf|sfz?|sffz|fp|sfp|rfz?)$""")

    /**
     * A chord symbol read from the pixels over the music ("Gm", "C7", "Eb/Bb", "F/A"): no syllable.
     * A lone capital is a word ("A comme..."), not a chord.
     */
    private val CHORD = Regex("""^[A-G](#|b|♯|♭)?(m|maj|min|dim|aug|sus|add|M|°|ø|\+)?\d*(\([^)]*\))?(/[A-G](#|b|♯|♭)?)?$""")
        .let { chord -> Regex("""^(?=.{2,}$)${chord.pattern.removePrefix("^")}""") }

    /** What a hyphen may be read as. */
    private const val DASHES = "-‐‑–—"

    /** How far from its staff (in spaces) a lyric is written. */
    private const val BAND = 5.0

    /** A character's width, as a share of the text's size (a guess good enough to tell words apart). */
    private const val CHAR_WIDTH = 0.5

    /** How far from a note (in spaces) the middle of its syllable may be. */
    private const val REACH = 3.0
}
