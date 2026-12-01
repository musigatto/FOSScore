package com.musigatto.fosscore.pdfscore

import com.musigatto.fosscore.pdfscore.music.Chord
import com.musigatto.fosscore.pdfscore.music.Lyric
import com.musigatto.fosscore.pdfscore.music.Lyric.Syllabic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTest {
    private val space = 5.0
    private val top = 100.0
    private val g4 = top + 3 * space

    private val staffLines = (0..4).map { DrawnLine(50.0, top + it * space, 550.0, top + it * space, 0.5) }
    private val clef = DrawnGlyph("gClef", Box(55.0, top - 1.5 * space, 55.0 + 2.7 * space, top + 5.5 * space))

    private fun head(x: Double) = DrawnGlyph("noteheadBlack", Box(x, g4 - space / 2, x + 1.3 * space, g4 + space / 2))
    private fun stem(head: DrawnGlyph) = DrawnLine(head.box.right, head.box.centerY, head.box.right, head.box.centerY - 3.5 * space, 0.5)

    /** Each note's lyric, left to right, null when it has none. */
    private fun sung(heads: List<DrawnGlyph>, texts: List<DrawnText>): List<Lyric?> {
        val page = PageDrawing(600.0, 800.0, listOf(clef) + heads, staffLines + heads.map { stem(it) }, emptyList(), texts)
        val reading = StaffNotes.read(page, Staves.find(page)).single().single()
        val attached = Lyrics.attach(page, listOf(reading to Rhythms.read(page, reading)))
        return attached.single().second.flatMap { m -> m.events.map { (it.event as Chord).lyrics.firstOrNull() } }
    }

    /** A syllable written under each note: the hyphen at a syllable's end says the word goes on. */
    @Test
    fun syllablesUnderTheNotesAreTheirLyrics() {
        val heads = listOf(head(100.0), head(130.0), head(160.0))
        val under = top + 4 * space + 3 * space
        val texts = listOf(
            DrawnText("Lu-", "font_1", 99.0, under, 10.0),
            DrawnText("cie", "font_1", 129.0, under, 10.0),
            DrawnText("vit,", "font_1", 160.0, under, 10.0),
        )
        assertEquals(
            listOf(Lyric("Lu", Syllabic.BEGIN), Lyric("cie", Syllabic.END), Lyric("vit,", Syllabic.SINGLE)),
            sung(heads, texts),
        )
    }

    /** Lyrics over a piano staff (a song's words written over its accompaniment) go with the notes under them. */
    @Test
    fun wordsOverTheStaffAreItsLyrics() {
        val heads = listOf(head(100.0), head(130.0))
        val over = top - 2 * space
        val texts = listOf(DrawnText("je", "font_1", 100.0, over, 10.0), DrawnText("sais", "font_1", 128.0, over, 10.0))
        assertEquals(listOf(Lyric("je", Syllabic.SINGLE), Lyric("sais", Syllabic.SINGLE)), sung(heads, texts))
    }

    /** Words close together come as one run of text: each word goes to the note it stands by. */
    @Test
    fun aRunOfWordsIsSplitOverItsNotes() {
        val heads = listOf(head(100.0), head(115.0), head(140.0))
        val under = top + 4 * space + 3 * space
        val texts = listOf(DrawnText("on  vit,  Lu-", "font_1", 99.0, under, 10.0), DrawnText("cie", "font_1", 139.0, under, 10.0))
        assertEquals(
            listOf(Lyric("on", Syllabic.SINGLE), Lyric("vit,", Syllabic.SINGLE), Lyric("Lu", Syllabic.BEGIN)),
            sung(heads, texts).take(3),
        )
    }

    /** A font's ligature ("ﬁ" as one glyph) is read as its letters: the lyric is the word. */
    @Test
    fun ligaturesAreTheirLetters() {
        val heads = listOf(head(100.0))
        val texts = listOf(DrawnText("ﬁn", "font_1", 100.0, top + 7 * space, 10.0))
        assertEquals(listOf(Lyric("fin", Syllabic.SINGLE)), sung(heads, texts))
    }

    /** The staff read with its lyrics: its measures, each with its notes' lyrics and its syllables with no note. */
    private fun attached(heads: List<DrawnGlyph>, texts: List<DrawnText>, singers: List<Staff> = emptyList()): List<MeasureReading> {
        val page = PageDrawing(600.0, 800.0, listOf(clef) + heads, staffLines + heads.map { stem(it) }, emptyList(), texts)
        val reading = StaffNotes.read(page, Staves.find(page)).single().single()
        return Lyrics.attach(page, listOf(reading to Rhythms.read(page, reading)), singers).single().second
    }

    private fun lyricsOf(measures: List<MeasureReading>) = measures.flatMap { m -> m.events.map { (it.event as Chord).lyrics } }

    /**
     * Two lines of lyrics under a staff are two verses, each sung on the notes by itself: mixed,
     * the words of one took the notes of the other (Je suis malade 37 -> 100 of 102 measures).
     */
    @Test
    fun twoLinesUnderAStaffAreTwoVerses() {
        val heads = listOf(head(100.0), head(130.0))
        val first = top + 6 * space
        val second = first + 2.2 * space
        val texts = listOf(
            DrawnText("la", "font_1", 100.0, first, 10.0), DrawnText("li", "font_1", 130.0, first, 10.0),
            DrawnText("lo", "font_1", 100.0, second, 10.0), DrawnText("lu", "font_1", 130.0, second, 10.0),
        )
        assertEquals(
            listOf(
                listOf(Lyric("la", Syllabic.SINGLE, 1), Lyric("lo", Syllabic.SINGLE, 2)),
                listOf(Lyric("li", Syllabic.SINGLE, 1), Lyric("lu", Syllabic.SINGLE, 2)),
            ),
            lyricsOf(attached(heads, texts)),
        )
    }

    /**
     * Over the staff, verse 1 is the line nearest it (Lettre à France); a word or two alone on a
     * line (a word read between the lyrics and the staff) comes after the lines of lyrics.
     */
    @Test
    fun overTheStaffTheNearestLineIsVerseOne() {
        val heads = listOf(head(100.0), head(130.0), head(160.0))
        fun line(y: Double, vararg words: String) = words.mapIndexed { i, w -> DrawnText(w, "font_1", 100.0 + 30 * i, y, 10.0) }
        val texts = line(top - 1.5 * space, "Dé") + line(top - 3 * space, "a", "b", "c") + line(top - 5 * space, "do", "re", "mi")
        assertEquals(
            listOf(Lyric("a", Syllabic.SINGLE, 1), Lyric("do", Syllabic.SINGLE, 2), Lyric("Dé", Syllabic.SINGLE, 3)),
            lyricsOf(attached(heads, texts)).first(),
        )
    }

    /**
     * A syllable with no note under it (lyrics written over a piano part that does not play the
     * melody) is kept where it is written, in its measure: J'te l'dis quand même's lyrics were lost.
     */
    @Test
    fun aSyllableWithNoNoteUnderItIsKeptWhereItIsWritten() {
        val measures = attached(listOf(head(100.0)), listOf(DrawnText("loin", "font_1", 99.0, top + 7 * space, 10.0), DrawnText("d'ici", "font_1", 300.0, top + 7 * space, 10.0)))
        assertEquals(listOf(listOf(Lyric("loin", Syllabic.SINGLE))), lyricsOf(measures))
        val floating = measures.flatMap { it.lyrics }.single()
        assertEquals(Lyric("d'ici", Syllabic.SINGLE), floating.lyric)
        assertTrue(floating.x > 300.0 && floating.x < 320.0)
    }

    /**
     * A word read from the pixels has its width: its middle is known. Two syllables read as one
     * ("Pour-quoi") are placed by their share of its letters, each on its note.
     */
    @Test
    fun aWordReadFromThePixelsIsPlacedByItsLetters() {
        val heads = listOf(head(107.0), head(128.0))
        val read = DrawnText("Pour-quoi", DrawnText.READ_LYRICS_FONT, 100.0, top + 7 * space, 8.0, width = 40.0)
        assertEquals(listOf(Lyric("Pour", Syllabic.BEGIN), Lyric("quoi", Syllabic.END)), sung(heads, listOf(read)))
    }

    /** A chord symbol, a dynamic or a melisma's line read from the pixels is no syllable; a lone capital is a word. */
    @Test
    fun chordsAndDynamicsReadAreNoLyrics() {
        val heads = listOf(head(100.0), head(130.0), head(160.0), head(190.0))
        val over = top - 2 * space
        val texts = listOf("Gm", "mp", "___", "A").mapIndexed { i, w -> DrawnText(w, DrawnText.READ_LYRICS_FONT, 98.0 + 30 * i, over, 8.0, width = 8.0) }
        assertEquals(listOf(null, null, null, Lyric("A", Syllabic.SINGLE)), sung(heads, texts))
    }

    /** A line of lyrics nearer the staff of another system (over it) is that system's, not this one's (under). */
    @Test
    fun aLineBetweenTwoSystemsGoesToTheNearestStaff() {
        val below = Staff((0..4).map { top + 11 * space + it * space }, 50.0, 550.0)
        // 4 spaces under this staff (in its lyrics), 3 over the next system's
        val text = DrawnText("loin", "font_1", 99.0, top + 8 * space, 10.0)
        val own = Staff((0..4).map { top + it * space }, 50.0, 550.0)
        val measures = attached(listOf(head(100.0)), listOf(text), listOf(own, below))
        assertEquals(listOf(emptyList<Lyric>()), lyricsOf(measures))
        assertEquals(emptyList<PlacedLyric>(), measures.flatMap { it.lyrics })
        // without the next system, it is this staff's
        assertEquals(listOf(listOf(Lyric("loin", Syllabic.SINGLE))), lyricsOf(attached(listOf(head(100.0)), listOf(text), listOf(own))))
    }

    /**
     * A keyboard's left hand (the lower staff of its brace) sings nothing: the words under it are
     * the next system's, over its voice (Lucie: a line of another verse read under the piano).
     */
    @Test
    fun aKeyboardsLeftHandSingsNothing() {
        val low = top + 10 * space
        val lines = staffLines + (0..4).map { DrawnLine(50.0, low + it * space, 550.0, low + it * space, 0.5) }
        val bass = DrawnGlyph("fClef", Box(55.0, low, 55.0 + 2.7 * space, low + 3 * space))
        val note = DrawnGlyph("noteheadBlack", Box(100.0, low + 1.5 * space, 106.5, low + 2.5 * space))
        val text = DrawnText("loin", "font_1", 99.0, low + 7 * space, 10.0)
        val brace = DrawnGlyph("brace", Box(42.0, top - 1.0, 48.0, low + 4 * space + 1.0))
        val page = PageDrawing(600.0, 800.0, listOf(brace, clef, head(100.0), bass, note), lines + stem(head(100.0)) + stem(note), emptyList(), listOf(text))
        val system = StaffNotes.read(page, Staves.find(page)).single()
        val attached = Lyrics.attach(page, system.map { it to Rhythms.read(page, it) }, braces = listOf(0..1))
        assertEquals(emptyList<Lyric>(), attached.flatMap { (_, m) -> m.flatMap { it.events.flatMap { e -> (e.event as Chord).lyrics } + it.lyrics.map { l -> l.lyric } } })
    }

    /**
     * A syllable after the system's last barline is sung in its last measure: in a measure of its
     * own, it made one measure more, and every measure after it came one late (Lucie, read by MuPDF).
     */
    @Test
    fun aSyllableAfterTheLastBarlineIsInTheLastMeasure() {
        val barlines = listOf(250.0, 550.0).map { DrawnLine(it, top, it, top + 4 * space, 0.8) }
        val heads = listOf(head(100.0), head(300.0))
        val texts = listOf(DrawnText("fin", "font_1", 556.0, top + 7 * space, 10.0))
        val page = PageDrawing(600.0, 800.0, listOf(clef) + heads, staffLines + barlines + heads.map { stem(it) }, emptyList(), texts)
        val reading = StaffNotes.read(page, Staves.find(page)).single().single()
        val measures = Lyrics.attach(page, listOf(reading to Rhythms.read(page, reading))).single().second
        assertEquals(listOf(1), measures.filter { it.lyrics.isNotEmpty() }.map { it.index })
        assertEquals(listOf(0, 1), measures.map { it.index })
    }

    /** A measure number, a tempo's "= 62", a direction and an instrument's name are no lyrics. */
    @Test
    fun numbersTemposDirectionsAndNamesAreNoLyrics() {
        val heads = listOf(head(100.0), head(130.0))
        val over = top - 2 * space
        val texts = listOf(
            DrawnText("23", "font_1", 52.0, over, 8.0),
            // a measure number as MuPDF writes it
            DrawnText("1 2", "font_1", 56.0, over, 8.0),
            DrawnText("= 62", "font_4", 100.0, over, 12.0),
            DrawnText("Rall.", "font_4", 128.0, over, 12.0),
            DrawnText("Pia.", "font_1", 20.0, g4, 12.0),
        )
        assertEquals(listOf<Lyric?>(null, null), sung(heads, texts))
        // nor sung where no note is
        assertEquals(emptyList<PlacedLyric>(), attached(heads, texts).flatMap { it.lyrics })
    }
}
