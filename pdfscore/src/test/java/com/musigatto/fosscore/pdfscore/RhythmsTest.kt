package com.musigatto.fosscore.pdfscore

import com.musigatto.fosscore.pdfscore.music.Articulation
import com.musigatto.fosscore.pdfscore.music.BeamMark
import com.musigatto.fosscore.pdfscore.music.Chord
import com.musigatto.fosscore.pdfscore.music.Fraction
import com.musigatto.fosscore.pdfscore.music.NoteType
import com.musigatto.fosscore.pdfscore.music.Rest
import com.musigatto.fosscore.pdfscore.music.Stem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RhythmsTest {
    private val space = 5.0
    private val top = 100.0
    private val bottomLine = top + 4 * space
    private val g4 = top + 3 * space // second line from the bottom
    private val c5 = top + 1.5 * space // third space
    private val stemLength = 3.5 * space

    private val staffLines = (0..4).map { DrawnLine(50.0, top + it * space, 550.0, top + it * space, 0.5) }
    private val clef = DrawnGlyph("gClef", Box(55.0, top - 1.5 * space, 55.0 + 2.7 * space, top + 5.5 * space))

    private fun head(x: Double, y: Double, name: String = "noteheadBlack", height: Double = 1.0) =
        DrawnGlyph(name, Box(x, y - height * space / 2, x + 1.3 * height * space, y + height * space / 2))

    private fun stemUp(head: DrawnGlyph) = DrawnLine(head.box.right, head.box.centerY, head.box.right, head.box.centerY - stemLength, 0.5)
    private fun stemDown(head: DrawnGlyph) = DrawnLine(head.box.left, head.box.centerY, head.box.left, head.box.centerY + stemLength, 0.5)

    private fun barline(x: Double) = DrawnLine(x, top, x, bottomLine, 0.8)

    /** The ledger line at [y] across [head] (a note out of the staff stands on its ledger lines). */
    private fun ledger(head: DrawnGlyph, y: Double) = DrawnLine(head.box.left - 1.0, y, head.box.right + 1.0, y, 0.5)

    /** A flat beam joining stems up from [x1] to [x2], [index] 0 at the stems' ends, 1 under it... */
    private fun flatBeamUp(x1: Double, x2: Double, endY: Double, index: Int) =
        DrawnLine(x1, endY + 0.25 * space + index * 0.75 * space, x2, endY + 0.25 * space + index * 0.75 * space, 0.5 * space)

    private fun dot(afterHead: DrawnGlyph, y: Double) =
        DrawnGlyph("augmentationDot", Box(afterHead.box.right + 0.5 * space, y - 0.2 * space, afterHead.box.right + 0.9 * space, y + 0.2 * space))

    private fun read(
        glyphs: List<DrawnGlyph>,
        lines: List<DrawnLine>,
        shapes: List<DrawnShape> = emptyList(),
        texts: List<DrawnText> = emptyList(),
    ): List<MeasureReading> {
        val page = PageDrawing(600.0, 800.0, listOf(clef) + glyphs, staffLines + lines, shapes, texts)
        val reading = StaffNotes.read(page, Staves.find(page)).single().single()
        return Rhythms.read(page, reading)
    }

    private fun types(measure: MeasureReading) = measure.events.map { it.event.duration.type }
    private fun onsets(measure: MeasureReading) = measure.events.map { it.event.onset }

    @Test
    fun theHeadAndItsStemGiveQuarterHalfAndWhole() {
        val quarter = head(100.0, g4)
        val half = head(130.0, g4, "noteheadHalf")
        val whole = head(160.0, g4, "noteheadWhole")
        val measure = read(listOf(quarter, half, whole), listOf(stemUp(quarter), stemUp(half))).single()
        assertEquals(listOf(NoteType.QUARTER, NoteType.HALF, NoteType.WHOLE), types(measure))
        assertEquals(listOf(Stem.UP, Stem.UP, Stem.NONE), measure.events.map { (it.event as Chord).stem })
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 4), Fraction.of(3, 4)), onsets(measure))
        assertEquals(listOf("G4"), (measure.events[0].event as Chord).pitches.map { it.toString() })
        assertEquals(quarter.box, measure.events[0].box)
    }

    /**
     * A chord of half notes stem down whose lowest head a scan read shifted right, off its stem
     * (a piece a staff line cut off): a half head always has a stem, so it joins the chord it is
     * stacked with instead of being played after it (Mistral gagnant's rolled chords).
     */
    @Test
    fun aStemlessHalfHeadStackedWithAChordJoinsIt() {
        val upper = head(100.0, c5, "noteheadHalf")
        val lower = head(100.0 + 0.7 * space, g4, "noteheadHalf")
        val stem = DrawnLine(upper.box.left, upper.box.centerY, upper.box.left, upper.box.centerY + 4 * space, 0.5)
        val measure = read(listOf(upper, lower), listOf(stem)).single()
        val chord = measure.events.single().event as Chord
        assertEquals(listOf("G4", "C5"), chord.pitches.map { it.toString() })
        assertEquals(NoteType.HALF, chord.duration.type)
    }

    @Test
    fun aStemDownStartsAtTheHeadsLeftSide() {
        val note = head(100.0, c5)
        val chord = read(listOf(note), listOf(stemDown(note))).single().events.single().event as Chord
        assertEquals(Stem.DOWN, chord.stem)
        assertEquals(NoteType.QUARTER, chord.duration.type)
    }

    @Test
    fun aFlagMakesAnEighth() {
        val note = head(100.0, g4)
        val stem = stemUp(note)
        val flag = DrawnGlyph("flag8thUp", Box(stem.x1, stem.y2, stem.x1 + 0.9 * space, stem.y2 + 3 * space))
        val measure = read(listOf(note, flag), listOf(stem)).single()
        assertEquals(listOf(NoteType.EIGHTH), types(measure))
    }

    @Test
    fun beamsCountAtEachStem() {
        // two sixteenths beamed together, then two eighths: two beams, then one
        val heads = (0 until 4).map { head(100.0 + it * 3 * space, g4) }
        val stems = heads.map { stemUp(it) }
        val end = stems[0].y2
        val beams = listOf(
            flatBeamUp(stems[0].x1, stems[1].x1, end, 0), flatBeamUp(stems[0].x1, stems[1].x1, end, 1),
            flatBeamUp(stems[2].x1, stems[3].x1, end, 0),
        )
        val measure = read(heads, stems + beams).single()
        assertEquals(listOf(NoteType.SIXTEENTH, NoteType.SIXTEENTH, NoteType.EIGHTH, NoteType.EIGHTH), types(measure))
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 16), Fraction.of(1, 8), Fraction.of(1, 4)), onsets(measure))
    }

    private fun beamMarks(measure: MeasureReading) = measure.events.map { (it.event as Chord).beams }

    /** Each beam at a stem begins, goes on or ends there, level 1 the outer one (at the stems' ends). */
    @Test
    fun eachStemKnowsWhereItsBeamsBeginAndEnd() {
        // three sixteenths under two beams, then two eighths under one
        val heads = (0 until 5).map { head(100.0 + it * 3 * space, g4) }
        val stems = heads.map { stemUp(it) }
        val end = stems[0].y2
        val beams = listOf(
            flatBeamUp(stems[0].x1, stems[2].x1, end, 0), flatBeamUp(stems[0].x1, stems[2].x1, end, 1),
            flatBeamUp(stems[3].x1, stems[4].x1, end, 0),
        )
        val measure = read(heads, stems + beams).single()
        val (begin, go, stop) = Triple(BeamMark.BEGIN, BeamMark.CONTINUE, BeamMark.END)
        assertEquals(listOf(listOf(begin, begin), listOf(go, go), listOf(stop, stop), listOf(begin), listOf(stop)), beamMarks(measure))
    }

    /** A dotted eighth then a sixteenth: one beam joins them, the sixteenth's second is a hook pointing back. */
    @Test
    fun aShortBeamIsAHookOnItsStem() {
        val heads = listOf(head(100.0, g4), head(115.0, g4))
        val stems = heads.map { stemUp(it) }
        val end = stems[0].y2
        val hook = flatBeamUp(stems[1].x1 - 1.2 * space, stems[1].x1, end, 1)
        val measure = read(heads, stems + flatBeamUp(stems[0].x1, stems[1].x1, end, 0) + hook).single()
        assertEquals(listOf(listOf(BeamMark.BEGIN), listOf(BeamMark.END, BeamMark.BACKWARD_HOOK)), beamMarks(measure))
    }

    /** MuseScore 3 draws some beams twice, one exactly over the other: still one beam. */
    @Test
    fun aBeamDrawnTwiceIsOneBeam() {
        val heads = listOf(head(100.0, g4), head(115.0, g4))
        val stems = heads.map { stemUp(it) }
        val beam = flatBeamUp(stems[0].x1, stems[1].x1, stems[0].y2, 0)
        val measure = read(heads, stems + beam + beam).single()
        assertEquals(listOf(NoteType.EIGHTH, NoteType.EIGHTH), types(measure))
    }

    /** Verovio draws a beam in pieces from stem to stem: the middle stem, where two pieces meet, still has one beam there. */
    @Test
    fun aBeamInPiecesIsOneBeam() {
        val heads = (0 until 3).map { head(100.0 + it * 3 * space, g4) }
        val stems = heads.map { stemUp(it) }
        val end = stems[0].y2
        val pieces = listOf(flatBeamUp(stems[0].x1, stems[1].x1, end, 1), flatBeamUp(stems[1].x1, stems[2].x1, end, 1))
        val measure = read(heads, stems + flatBeamUp(stems[0].x1, stems[2].x1, end, 0) + pieces).single()
        assertEquals(listOf(NoteType.SIXTEENTH, NoteType.SIXTEENTH, NoteType.SIXTEENTH), types(measure))
    }

    /** The same with slanting pieces, as four-cornered shapes. */
    @Test
    fun aSlantingBeamInPiecesIsOneBeam() {
        val heads = (0 until 3).map { head(100.0 + it * 3 * space, g4 - it * space / 2) }
        val stems = heads.map { stemUp(it) }
        fun slanting(a: DrawnLine, b: DrawnLine, index: Int): DrawnShape {
            val dy = index * 0.75 * space
            return DrawnShape(
                listOf(Point(a.x1, a.y2 + dy), Point(b.x1, b.y2 + dy), Point(b.x1, b.y2 + dy + 0.5 * space), Point(a.x1, a.y2 + dy + 0.5 * space), Point(a.x1, a.y2 + dy)),
                curved = false,
            )
        }
        val shapes = listOf(slanting(stems[0], stems[2], 0), slanting(stems[0], stems[1], 1), slanting(stems[1], stems[2], 1))
        val measure = read(heads, stems, shapes).single()
        assertEquals(listOf(NoteType.SIXTEENTH, NoteType.SIXTEENTH, NoteType.SIXTEENTH), types(measure))
    }

    /** A sixteenth then a dotted eighth: the sixteenth's short beam stops before the next stem, and is not its. */
    @Test
    fun aShortBeamBelongsOnlyToTheStemItTouches() {
        val heads = listOf(head(100.0, g4), head(115.0, g4))
        val stems = heads.map { stemUp(it) }
        val end = stems[0].y2
        val hook = flatBeamUp(stems[0].x1, stems[1].x1 - 0.35 * space, end, 1)
        val measure = read(heads, stems + flatBeamUp(stems[0].x1, stems[1].x1, end, 0) + hook).single()
        assertEquals(listOf(NoteType.SIXTEENTH, NoteType.EIGHTH), types(measure))
    }

    /** A stem drawn in two pieces, one from the heads, one on to the beam: one stem. */
    @Test
    fun aStemInTwoPiecesReachesItsBeam() {
        val heads = listOf(head(100.0, g4), head(115.0, g4))
        val stems = heads.map { stemUp(it) }
        val first = stems[0]
        val middle = first.y1 - 1.5 * space
        val pieces = listOf(DrawnLine(first.x1, first.y1, first.x1, middle, 0.5), DrawnLine(first.x1, middle, first.x1, first.y2, 0.5))
        val measure = read(heads, pieces + stems[1] + flatBeamUp(first.x1, stems[1].x1, first.y2, 0)).single()
        assertEquals(listOf(NoteType.EIGHTH, NoteType.EIGHTH), types(measure))
    }

    @Test
    fun aSlantingBeamIsAFourCorneredShape() {
        val low = head(100.0, g4)
        val high = head(115.0, c5)
        val s1 = stemUp(low)
        val s2 = stemUp(high)
        val beam = DrawnShape(
            listOf(Point(s1.x1, s1.y2), Point(s2.x1, s2.y2), Point(s2.x1, s2.y2 + 0.5 * space), Point(s1.x1, s1.y2 + 0.5 * space), Point(s1.x1, s1.y2)),
            curved = false,
        )
        val measure = read(listOf(low, high), listOf(s1, s2), listOf(beam)).single()
        assertEquals(listOf(NoteType.EIGHTH, NoteType.EIGHTH), types(measure))
    }

    @Test
    fun aDotAfterTheHeadMakesItLongerByHalf() {
        val dotted = head(100.0, g4) // on a line: its dot sits in the space above
        val eighth = head(130.0, g4)
        val stem2 = stemUp(eighth)
        val flag = DrawnGlyph("flag8thUp", Box(stem2.x1, stem2.y2, stem2.x1 + 0.9 * space, stem2.y2 + 3 * space))
        val measure = read(listOf(dotted, dot(dotted, g4 - 0.5 * space), eighth, flag), listOf(stemUp(dotted), stem2)).single()
        assertEquals(listOf(1, 0), measure.events.map { it.event.duration.dots })
        assertEquals(listOf(Fraction.ZERO, Fraction.of(3, 8)), onsets(measure))
    }

    /**
     * A dotted quarter over the first eighth of a group, on the eighth's stem (Mistral gagnant's
     * 12/8, 30): only the upper head has a dot, where a dotted chord has one for each head. Two
     * notes: a dotted quarter, and an eighth with the rest of its group.
     */
    @Test
    fun aDotForOneHeadOfAChordFarApartIsAnotherVoicesNote() {
        val e5 = top + 0.5 * space
        val upper = head(100.0, e5)
        val lower = head(100.0, g4)
        val second = head(115.0, g4)
        val third = head(130.0, g4)
        val end = g4 + stemLength
        val stems = listOf(
            DrawnLine(upper.box.left, e5, upper.box.left, end, 0.5),
            stemDown(second), stemDown(third),
            DrawnLine(upper.box.left, end - 0.25 * space, third.box.left, end - 0.25 * space, 0.5 * space),
        )
        val measure = read(listOf(upper, lower, second, third, dot(upper, e5)), stems).single()
        val chords = measure.events.map { it.event as Chord }
        val quarter = chords.single { chord -> chord.pitches.map { it.toString() } == listOf("E5") }
        assertEquals(NoteType.QUARTER, quarter.duration.type)
        assertEquals(1, quarter.duration.dots)
        val eighths = chords.filter { it !== quarter }
        assertEquals(listOf(NoteType.EIGHTH, NoteType.EIGHTH, NoteType.EIGHTH), eighths.map { it.duration.type })
        assertEquals(listOf(0, 0, 0), eighths.map { it.duration.dots })
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 8), Fraction.of(1, 4)), eighths.map { it.onset })
    }

    /**
     * A chord whose top head lost its dot, glued to the tie that starts from it (Mistral gagnant,
     * 50), is one dotted chord, no two voices.
     */
    @Test
    fun aChordWhoseUndottedHeadStartsATieIsOneDottedChord() {
        val e5 = top + 0.5 * space
        val upper = head(100.0, e5)
        val lower = head(100.0, g4)
        val next = head(140.0, e5)
        val tie = arc(upper.box.right + 0.2 * space, e5 - 0.6 * space, next.box.left - 0.2 * space, e5 - 0.6 * space, -0.4 * space)
        val stems = listOf(DrawnLine(upper.box.left, e5, upper.box.left, g4 + stemLength, 0.5), stemDown(next))
        val measure = read(listOf(upper, lower, dot(lower, g4), next), stems, listOf(tie)).single()
        val chord = measure.events.first().event as Chord
        assertEquals(2, chord.pitches.size)
        assertEquals(1, chord.duration.dots)
    }

    /** A dotted note just before a barline keeps its dot: repeat dots come in pairs, one over the other. */
    @Test
    fun aDotByTheBarlineIsTheLastNotesDot() {
        val note = head(100.0, g4)
        val dotGlyph = dot(note, g4 - 0.5 * space)
        val bar = barline(dotGlyph.box.right + 0.8 * space)
        val measures = read(listOf(note, dotGlyph), listOf(stemUp(note), bar))
        assertEquals(1, measures.first().events.single().event.duration.dots)
    }

    /** Two dots one over the other by a barline are a repeat's, no note's. */
    @Test
    fun repeatDotsByTheBarlineAreNoNotesDots() {
        val note = head(100.0, g4)
        val x = note.box.right + 0.5 * space
        val repeat = listOf(top + 1.5 * space, top + 2.5 * space).map { y -> DrawnGlyph("augmentationDot", Box(x, y - 0.2 * space, x + 0.4 * space, y + 0.2 * space)) }
        val measures = read(listOf(note) + repeat, listOf(stemUp(note), barline(x + 1.2 * space)))
        assertEquals(0, measures.first().events.single().event.duration.dots)
    }

    /** A dot on a head's edge is no augmentation dot, not even of the note before it. */
    @Test
    fun aDotOnAHeadIsNotTheDotOfTheNoteBefore() {
        val eighth = head(100.0, c5)
        val quarter = head(113.5, c5)
        val stem = stemUp(eighth)
        val flag = DrawnGlyph("flag8thUp", Box(stem.x1, stem.y2, stem.x1 + 0.9 * space, stem.y2 + 3 * space))
        val onHead = DrawnGlyph("augmentationDot", Box(quarter.box.right - 0.2 * space, c5 - 0.2 * space, quarter.box.right + 0.2 * space, c5 + 0.2 * space))
        val measure = read(listOf(eighth, flag, quarter, onHead), listOf(stem, stemUp(quarter))).single()
        assertEquals(listOf(0, 0), measure.events.map { it.event.duration.dots })
    }

    /** A thin arc from ([x1], [y1]) to ([x2], [y2]), bulging [bulge] down (up when negative), filled as a program draws a tie or a slur. */
    private fun arc(x1: Double, y1: Double, x2: Double, y2: Double, bulge: Double): DrawnShape {
        val outer = (0..16).map { i ->
            val t = i / 16.0
            Point(x1 + (x2 - x1) * t, y1 + (y2 - y1) * t + 4 * bulge * t * (1 - t))
        }
        val inner = outer.reversed().map { Point(it.x, it.y - 0.15 * space * Math.signum(bulge)) }
        return DrawnShape(outer + inner + outer.first(), curved = true)
    }

    private fun tied(measure: MeasureReading) = measure.events.map { (it.event as Chord).ties }

    /** A wavy line drawn upright, in pieces, just before a chord: the chord is rolled (an arpeggio). */
    @Test
    fun anUprightWavyLineBeforeAChordIsAnArpeggio() {
        val low = head(100.0, g4)
        val high = head(100.0, c5)
        val stem = DrawnLine(low.box.right, g4, low.box.right, c5 - stemLength, 0.5)
        val wiggles = (0 until 3).map { i -> DrawnGlyph("wiggleTrill", Box(95.0, c5 - 1.0 + i * 5.0, 98.5, c5 + 6.0 + i * 5.0)) }
        val plain = head(140.0, c5)
        val trill = DrawnGlyph("wiggleTrill", Box(135.0, top - 3 * space, 150.0, top - 2.3 * space))
        val measure = read(listOf(low, high, plain) + wiggles + trill, listOf(stem, stemUp(plain))).single()
        assertEquals(listOf(true, false), measure.events.map { (it.event as Chord).arpeggiate })
    }

    /** A fermata over a note or a rest holds it: each gets it. */
    @Test
    fun aFermataIsOnTheNoteOrRestUnderIt() {
        val note = head(100.0, g4)
        val rest = DrawnGlyph("restQuarter", Box(140.0, top + 0.5 * space, 144.0, top + 3.5 * space))
        val fermatas = listOf(
            DrawnGlyph("fermataAbove", Box(99.0, top - 3 * space, 108.0, top - 1.5 * space)),
            DrawnGlyph("fermataAbove", Box(137.5, top - 3 * space, 146.5, top - 1.5 * space)),
        )
        val measure = read(listOf(note, rest) + fermatas, listOf(stemUp(note))).single()
        assertEquals(listOf(true, true), measure.events.map { (it.event as? Chord)?.fermata ?: (it.event as Rest).fermata })
    }

    /** A curve from beside a note to beside the next one on its line is a tie: the first note's. */
    @Test
    fun aCurveBetweenTwoNotesOnOneLineIsATie() {
        val a = head(100.0, g4)
        val b = head(130.0, g4)
        val tie = arc(a.box.right + 0.2 * space, g4 + 0.6 * space, b.box.left - 0.2 * space, g4 + 0.6 * space, 0.6 * space)
        val measure = read(listOf(a, b), listOf(stemUp(a), stemUp(b)), listOf(tie)).single()
        assertEquals(listOf(setOf(0), emptySet<Int>()), tied(measure))
    }

    /**
     * Ties under a chord of thirds, each from under its head (Mistral gagnant, the chord after the
     * fermata of measure 80, a scan's: the upper ties begin at the height of the head under their
     * own): each was taken for the next head's, the lowest two for one head, and the chord's
     * middle note lost its tie. They keep the order of the heads, one tie a head.
     */
    @Test
    fun tiesUnderAChordOfThirdsStartFromTheHeadsOverThem() {
        val ys = listOf(c5, c5 + space, c5 + 2 * space)
        val first = ys.map { head(100.0, it) }
        val second = ys.map { head(140.0, it) }
        val begins = listOf(1.0, 1.0, 0.4).zip(ys) { off, y -> y + off * space }
        val ties = begins.map { y -> arc(first[0].box.right + 0.2 * space, y, second[0].box.left - 0.2 * space, y, 0.5 * space) }
        val stems = listOf(first, second).map { chord -> DrawnLine(chord[0].box.right, chord.last().box.centerY, chord[0].box.right, c5 - stemLength, 0.5) }
        val measure = read(first + second, stems, ties).single()
        assertEquals(listOf(setOf(0, 1, 2), emptySet<Int>()), tied(measure))
    }

    /**
     * A tie from a head shared by two stems is the voice's of the note it ends on (Lettre à France,
     * measures 9-12: the stem down's half started a tie too, which ended a measure later, a long
     * arc over the staff).
     */
    @Test
    fun aTieFromASharedHeadIsTheVoiceOfItsEnd() {
        val shared = head(100.0, g4)
        val next = head(130.0, g4)
        val tie = arc(shared.box.right + 0.2 * space, g4 - 0.6 * space, next.box.left - 0.2 * space, g4 - 0.6 * space, -0.6 * space)
        val measure = read(listOf(shared, next), listOf(stemUp(shared), stemDown(shared), stemUp(next)), listOf(tie)).single()
        val sharedTies = measure.events.filter { it.box.left == shared.box.left }.associate { (it.event as Chord).stem to (it.event as Chord).ties }
        assertEquals(mapOf(Stem.UP to setOf(0), Stem.DOWN to emptySet<Int>()), sharedTies)
    }

    /** A tie from a shared head to a whole note (no stem to go by) stays: the stem up's. */
    @Test
    fun aTieFromASharedHeadToAWholeNoteStays() {
        val shared = head(100.0, g4)
        val whole = head(200.0, g4, name = "noteheadWhole")
        val tie = arc(shared.box.right + 0.2 * space, g4 - 0.6 * space, whole.box.left - 0.2 * space, g4 - 0.6 * space, -0.6 * space)
        val measures = read(listOf(shared, whole), listOf(stemUp(shared), stemDown(shared), barline(170.0)), listOf(tie))
        val sharedTies = measures[0].events.associate { (it.event as Chord).stem to (it.event as Chord).ties }
        assertEquals(mapOf(Stem.UP to setOf(0), Stem.DOWN to emptySet<Int>()), sharedTies)
    }

    /**
     * Two tied notes as close as a unison's heads, on stems of their own, are tied (Lucie, measure
     * 126's sixteenths: a tie's end was looked for half a space past its start, and they were lost).
     */
    @Test
    fun closeNotesOnTheirOwnStemsAreTied() {
        val a = head(100.0, g4)
        val b = head(a.box.right + 0.45 * space, g4)
        val tie = arc(a.box.right - 0.2 * space, g4 + 0.6 * space, b.box.left + 0.2 * space, g4 + 0.6 * space, 0.4 * space)
        val measure = read(listOf(a, b), listOf(stemUp(a), stemUp(b)), listOf(tie)).single()
        assertEquals(listOf(setOf(0), emptySet<Int>()), tied(measure))
    }

    /**
     * A tie from one of two heads side by side (two voices on one note, the second set off) goes
     * on to the next note, not to the head beside it (the choirs' whole notes of Pas de boogie
     * woogie, tied from measure 3 to 4).
     */
    @Test
    fun aTieFromAUnisonGoesOnToTheNextNote() {
        val a = head(100.0, g4, name = "noteheadWhole")
        val beside = head(a.box.right + 0.3 * space, g4, name = "noteheadWhole")
        val next = head(200.0, g4, name = "noteheadWhole")
        val tie = arc(beside.box.right + 0.2 * space, g4 + 0.6 * space, next.box.left - 0.2 * space, g4 + 0.6 * space, 0.6 * space)
        val measures = read(listOf(a, beside, next), listOf(barline(170.0)), listOf(tie))
        assertTrue(measures[0].events.any { (it.event as Chord).ties.isNotEmpty() })
    }

    /**
     * A long tie bulges more: from a whole note to the next measure's (Pas de boogie woogie, the
     * choirs' whole notes from measure 3 to 4), two spaces high over twenty-five long.
     */
    @Test
    fun aLongTieBulgesMore() {
        val a = head(100.0, g4, name = "noteheadWhole")
        val b = head(240.0, g4, name = "noteheadWhole")
        val tie = arc(a.box.right + 0.2 * space, g4 + 0.6 * space, b.box.left - 0.2 * space, g4 + 0.6 * space, 2.2 * space)
        val measures = read(listOf(a, b), listOf(barline(170.0)), listOf(tie))
        assertEquals(listOf(setOf(0)), tied(measures[0]))
    }

    /**
     * A tie from a dotted note starts after its dot, and may end over the next head, set off in a
     * chord with a second (Né en 17 à Leidenstadt, measure 16's right hand: these ties were lost,
     * the chords played again).
     */
    @Test
    fun aTieStartsAfterTheDot() {
        val a = head(100.0, g4, name = "noteheadHalf")
        val dot = DrawnGlyph("augmentationDot", Box(a.box.right + 0.6 * space, g4 - 0.2 * space, a.box.right + 0.95 * space, g4 + 0.2 * space))
        val b = head(140.0, g4)
        val tie = arc(dot.box.right + 0.15 * space, g4 + 0.6 * space, b.box.right + 0.2 * space, g4 + 0.6 * space, 0.6 * space)
        val measure = read(listOf(a, dot, b), listOf(stemUp(a), stemUp(b)), listOf(tie)).single()
        assertEquals(setOf(0), (measure.events.first().event as Chord).ties)
    }

    /**
     * Each note of a dotted chord with a second (its head set off right, the dots lined up after
     * it) has its tie: its own, at its height, not its neighbour's beside it (Né en 17 à
     * Leidenstadt, measure 16: only the set-off note was tied, the others played again).
     */
    @Test
    fun eachNoteOfADottedChordWithASecondHasItsTie() {
        val a4 = g4 - 0.5 * space
        val low = head(100.0, g4, name = "noteheadHalf")
        val second = head(low.box.right - 0.1 * space, a4, name = "noteheadHalf")
        val high = head(100.0, c5, name = "noteheadHalf")
        val stem = DrawnLine(low.box.right, g4, low.box.right, c5 - stemLength, 0.5)
        val dots = listOf(g4, a4, c5).map { y -> DrawnGlyph("augmentationDot", Box(second.box.right + 0.5 * space, y - 0.2 * space, second.box.right + 0.85 * space, y + 0.2 * space)) }
        val next = listOf(g4, a4, c5).map { head(200.0, it) }
        val nextStem = DrawnLine(next[0].box.right, g4, next[0].box.right, c5 - stemLength, 0.5)
        val from = dots[0].box.right + 0.15 * space
        val ties = listOf(g4 + 0.6 * space, a4, c5 - 0.6 * space).zip(listOf(0.5, 0.3, -0.5)).map { (y, bulge) ->
            arc(from, y, next[0].box.left - 0.2 * space, y, bulge * space)
        }
        val measure = read(listOf(low, second, high) + dots + next, listOf(stem, nextStem), ties).single()
        assertEquals(setOf(0, 1, 2), (measure.events.first().event as Chord).ties)
    }

    /**
     * Ties from a chord with a second start right of the chord, past the head set off, and stop
     * at the barline, more than a space before the next measure's chord (Né en 17 à
     * Leidenstadt, the accented chord ending measure 16).
     */
    @Test
    fun tiesFromAChordWithASecondOverTheBarline() {
        val a4 = g4 - 0.5 * space
        val low = head(100.0, g4)
        val second = head(low.box.right - 0.1 * space, a4)
        val stem = DrawnLine(low.box.right, g4, low.box.right, a4 + stemLength, 0.5)
        val bar = barline(second.box.right + 3.0 * space)
        val next = listOf(g4, a4).map { head(second.box.right + 4.4 * space, it) }
        val nextStem = DrawnLine(next[0].box.right, g4, next[0].box.right, a4 - stemLength, 0.5)
        val from = second.box.right + 0.2 * space
        val to = bar.x1 - 0.1 * space
        val ties = listOf(arc(from, g4 + 0.6 * space, to, g4 + 0.6 * space, 0.5 * space), arc(from, a4 - 0.6 * space, to, a4 - 0.6 * space, -0.5 * space))
        val measures = read(listOf(low, second) + next, listOf(stem, nextStem, bar), ties)
        assertEquals(setOf(0, 1), (measures[0].events.single().event as Chord).ties)
    }

    /**
     * A tie to a chord with a second ends before the chord, not before its head set off right
     * (Né en 17 à Leidenstadt, 18-19 and 19-20: the middle note of the chords was played again).
     */
    @Test
    fun aTieToTheHeadSetOffInAChordWithASecond() {
        val a4 = g4 - 0.5 * space
        val chord = listOf(g4, a4, c5).map { head(100.0, it) }
        val stem = DrawnLine(chord[0].box.right, g4, chord[0].box.right, c5 - stemLength, 0.5)
        // the next chord, stem up: its A set off right of the stem, beside its G
        val low = head(150.0, g4)
        val second = head(low.box.right - 0.1 * space, a4)
        val high = head(150.0, c5)
        val nextStem = DrawnLine(low.box.right, g4, low.box.right, c5 - stemLength, 0.5)
        // as LilyPond ends them: 1.36 spaces before the chord (2.6 before its head set off)
        val to = low.box.left - 1.36 * space
        val ties = listOf(g4 + 0.6 * space, a4, c5 - 0.6 * space).zip(listOf(0.5, 0.3, -0.5)).map { (y, bulge) ->
            arc(chord[0].box.right + 0.2 * space, y, to, y, bulge * space)
        }
        val measure = read(chord + listOf(low, second, high), listOf(stem, nextStem), ties).single()
        assertEquals(setOf(0, 1, 2), (measure.events.first().event as Chord).ties)
    }

    /** A curve from one note to a note on another line is a slur, no tie. */
    @Test
    fun aCurveToAnotherLineIsNoTie() {
        val a = head(100.0, g4)
        val b = head(130.0, c5)
        val slur = arc(a.box.centerX, g4 + 0.8 * space, b.box.centerX, c5 + 0.8 * space, 0.8 * space)
        val measure = read(listOf(a, b), listOf(stemDown(a), stemDown(b)), listOf(slur)).single()
        assertEquals(listOf(emptySet<Int>(), emptySet<Int>()), tied(measure))
    }

    /** In a chord, the tie by each head says which of its notes is tied (counted from the lowest). */
    @Test
    fun aTieInAChordIsTheNoteItStartsBeside() {
        val low = head(100.0, g4)
        val high = head(100.0, c5)
        val next = head(130.0, c5)
        val tie = arc(high.box.right + 0.2 * space, c5, next.box.left - 0.2 * space, c5, -0.5 * space)
        val measure = read(listOf(low, high, next), listOf(DrawnLine(low.box.right, g4, low.box.right, c5 - stemLength, 0.5), stemUp(next)), listOf(tie)).single()
        assertEquals(listOf(setOf(1), emptySet<Int>()), tied(measure))
    }

    /** A tie running to the end of the staff goes on over the line break: still a tie. */
    @Test
    fun aTieToTheStaffsEndIsATie() {
        val a = head(520.0, g4)
        val tie = arc(a.box.right + 0.2 * space, g4 + 0.6 * space, 549.0, g4 + 0.6 * space, 0.4 * space)
        val measure = read(listOf(a), listOf(stemUp(a)), listOf(tie)).single()
        assertEquals(listOf(setOf(0)), tied(measure))
    }

    /**
     * A tie from the last note to the double barline, a key announcing the next line after it,
     * goes on over the line break too (Né en 17 à Leidenstadt, 49: the E played again in 50).
     */
    @Test
    fun aTieToTheBarlineBeforeTheNextLinesKeyIsATie() {
        val a = head(480.0, g4)
        val tie = arc(a.box.right + 0.2 * space, g4 + 0.6 * space, 500.0, g4 + 0.6 * space, 0.4 * space)
        val natural = DrawnGlyph("accidentalNatural", Box(520.0, top - space, 523.0, top + space))
        val measure = read(listOf(a, natural), listOf(stemUp(a), barline(505.0), barline(507.0)), listOf(tie)).first()
        assertEquals(listOf(setOf(0)), tied(measure))
    }

    /**
     * A staccato over a note (its stem down) can sit at the height of the note before it: it is
     * the staccato of the note it is over, not a dot of the one before.
     */
    @Test
    fun aStaccatoOverANoteIsNoDotOfTheNoteBefore() {
        val eighth = head(100.0, c5)
        val quarter = head(111.0, c5 + 0.5 * space)
        val s1 = stemDown(eighth)
        val flag = DrawnGlyph("flag8thDown", Box(s1.x1, s1.y2 - 3 * space, s1.x1 + 0.9 * space, s1.y2))
        val staccato = DrawnGlyph(
            "augmentationDot",
            Box(quarter.box.centerX - 0.2 * space, quarter.box.centerY - 1.2 * space, quarter.box.centerX + 0.2 * space, quarter.box.centerY - 0.8 * space),
        )
        val measure = read(listOf(eighth, flag, quarter, staccato), listOf(s1, stemDown(quarter))).single()
        assertEquals(listOf(0, 0), measure.events.map { it.event.duration.dots })
        assertEquals(listOf(emptySet(), setOf(Articulation.STACCATO)), measure.events.map { (it.event as Chord).articulations })
    }

    /**
     * A dot well under a note (Verovio draws the dot of a note it hides) is no staccato: a staccato
     * sits in the space next to the head, or past the stem's end.
     */
    @Test
    fun aDotFarUnderANoteIsNoStaccato() {
        val note = head(100.0, g4)
        val dot = DrawnGlyph(
            "augmentationDot",
            Box(note.box.left - 0.2 * space, note.box.bottom + 1.3 * space, note.box.left + 0.2 * space, note.box.bottom + 1.7 * space),
        )
        val chord = read(listOf(note, dot), listOf(stemUp(note))).single().events.single().event as Chord
        assertEquals(emptySet<Articulation>(), chord.articulations)
    }

    /**
     * A dotted quarter, stem down, over the first eighth of a group, stem up: its dot lies on the
     * eighth's stem side, between its head and its stem's end. It is the quarter's dot, no
     * staccato of the eighth (Mistral gagnant, 39: three dotted quarters played as quarters).
     */
    @Test
    fun aDotAlongAStemIsNoStaccato() {
        val upper = head(100.0, c5)
        val lower = head(upper.box.right + 0.1 * space, c5 + 3 * space)
        val up = stemUp(lower)
        val flag = DrawnGlyph("flag8thUp", Box(up.x1, up.y2, up.x1 + 0.9 * space, up.y2 + 3 * space))
        val dot = DrawnGlyph(
            "augmentationDot",
            Box(lower.box.centerX - 0.2 * space, c5 + 0.4 * space, lower.box.centerX + 0.2 * space, c5 + 0.8 * space),
        )
        val events = read(listOf(upper, lower, flag, dot), listOf(stemDown(upper), up)).single().events.map { it.event as Chord }
        assertEquals(1, events.single { it.stem == Stem.DOWN }.duration.dots)
        assertEquals(emptySet<Articulation>(), events.single { it.stem == Stem.UP }.articulations)
    }

    /**
     * The same dot moved a space down off its head, out of the other voice's beam, right after it:
     * still the quarter's dot (Mistral gagnant, 39).
     */
    @Test
    fun aDotASpaceUnderTheHeadItFollowsIsItsDot() {
        val upper = head(100.0, c5)
        val lower = head(upper.box.right + 0.1 * space, c5 + 3 * space)
        val up = stemUp(lower)
        val flag = DrawnGlyph("flag8thUp", Box(up.x1, up.y2, up.x1 + 0.9 * space, up.y2 + 3 * space))
        val dot = DrawnGlyph(
            "augmentationDot",
            Box(lower.box.centerX - 0.2 * space, c5 + 0.8 * space, lower.box.centerX + 0.2 * space, c5 + 1.2 * space),
        )
        val events = read(listOf(upper, lower, flag, dot), listOf(stemDown(upper), up)).single().events.map { it.event as Chord }
        assertEquals(1, events.single { it.stem == Stem.DOWN }.duration.dots)
        assertEquals(0, events.single { it.stem == Stem.UP }.duration.dots)
    }

    /**
     * A dot against the end of the eighth's stem, where its beam is, is no staccato either: the
     * quarter's dot (Mistral gagnant, 39, the second group).
     */
    @Test
    fun aDotAgainstAStemsEndIsNoStaccato() {
        val upper = head(100.0, c5)
        val lower = head(upper.box.right + 0.1 * space, c5 + 3 * space)
        val up = stemUp(lower) // its end at c5 - 0.5 space
        val flag = DrawnGlyph("flag8thUp", Box(up.x1, up.y2, up.x1 + 0.9 * space, up.y2 + 3 * space))
        val dot = DrawnGlyph(
            "augmentationDot",
            Box(lower.box.centerX - 0.2 * space, c5 - 0.8 * space, lower.box.centerX + 0.2 * space, c5 - 0.4 * space),
        )
        val events = read(listOf(upper, lower, flag, dot), listOf(stemDown(upper), up)).single().events.map { it.event as Chord }
        assertEquals(1, events.single { it.stem == Stem.DOWN }.duration.dots)
        assertEquals(emptySet<Articulation>(), events.single { it.stem == Stem.UP }.articulations)
    }

    /**
     * A dot just after a head and at its height is its dot, even past the end of another voice's
     * stem under it (where the beam is drawn: Mistral gagnant, 39).
     */
    @Test
    fun aDotJustAfterAHeadIsItsDotBeforeAnyStaccato() {
        val upper = head(100.0, c5 - 0.5 * space)
        val lower = head(upper.box.right + 0.1 * space, c5 + 3 * space)
        val up = stemUp(lower) // its end at c5 - 0.5 space
        val flag = DrawnGlyph("flag8thUp", Box(up.x1, up.y2, up.x1 + 0.9 * space, up.y2 + 3 * space))
        val x = upper.box.right + 0.3 * space
        val dot = DrawnGlyph("augmentationDot", Box(x, c5 - 1.1 * space, x + 0.4 * space, c5 - 0.7 * space))
        val events = read(listOf(upper, lower, flag, dot), listOf(stemDown(upper), up)).single().events.map { it.event as Chord }
        assertEquals(1, events.single { it.stem == Stem.DOWN }.duration.dots)
        assertEquals(emptySet<Articulation>(), events.single { it.stem == Stem.UP }.articulations)
    }

    /** A staccato past the end of the stem (where two voices share the staff) is the note's. */
    @Test
    fun aStaccatoPastTheStemsEndIsItsStaccato() {
        val note = head(100.0, g4)
        val stem = stemUp(note)
        val staccato = DrawnGlyph("augmentationDot", Box(note.box.centerX - 0.2 * space, stem.y2 - 1.0 * space, note.box.centerX + 0.2 * space, stem.y2 - 0.6 * space))
        val chord = read(listOf(note, staccato), listOf(stem)).single().events.single().event as Chord
        assertEquals(setOf(Articulation.STACCATO), chord.articulations)
    }

    /** A staccato pressed against its head (stem up, the dot just under it) is still its staccato. */
    @Test
    fun aStaccatoTouchingItsHeadIsItsStaccato() {
        val note = head(100.0, top - space)
        val staccato = DrawnGlyph(
            "augmentationDot",
            Box(note.box.centerX - 0.15 * space, note.box.bottom - 0.2 * space, note.box.centerX + 0.15 * space, note.box.bottom + 0.1 * space),
        )
        val chord = read(listOf(note, staccato), listOf(stemUp(note))).single().events.single().event as Chord
        assertEquals(0, chord.duration.dots)
        assertEquals(setOf(Articulation.STACCATO), chord.articulations)
    }

    /** A rest drawn under a head is hidden by it: no reader sees it, so it is not read. */
    @Test
    fun aRestHiddenUnderAHeadIsNotRead() {
        val note = head(100.0, top - 0.5 * space)
        val hidden = DrawnGlyph("restWhole", Box(note.box.left, note.box.centerY, note.box.right, note.box.bottom))
        val measure = read(listOf(note, hidden), listOf(stemUp(note))).single()
        assertEquals(listOf(NoteType.QUARTER), types(measure))
        assertTrue(measure.events.single().event is Chord)
    }

    /**
     * A rest under the chords, drawn at the time of one of them, is another voice's: it starts
     * then (the voice's time before it is hidden rests).
     */
    @Test
    fun aRestBesideAChordIsAnotherVoice() {
        val chords = (0 until 4).map { head(100.0 + it * 20, g4) }
        val ledger = bottomLine + space
        val rest = DrawnGlyph("restHalf", Box(137.0, ledger - 0.5 * space, 149.0, ledger))
        val measure = read(chords + rest, chords.map { stemUp(it) }).single()
        val voice1 = measure.events.filter { it.event.voice == 1 }
        val voice2 = measure.events.filter { it.event.voice == 2 }
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 4), Fraction.of(1, 2), Fraction.of(3, 4)), voice1.map { it.event.onset })
        assertEquals(listOf(Fraction.of(1, 2)), voice2.map { it.event.onset })
        assertEquals(NoteType.HALF, (voice2.single().event as Rest).duration.type)
    }

    /**
     * A left hand in two voices: a half note stem down, and over it a rest then notes stem up (the
     * rest is drawn above the half note, at its time). The notes stem up are the rest's voice, the
     * half notes the other: put in one voice, the measure lasted twice its length and the music
     * played late, its bar going back and forth (J'te l'dis quand même, 2026-11-18).
     */
    @Test
    fun theNotesOnTheStemsOfARestsSideAreItsVoice() {
        val halves = listOf(head(100.0, bottomLine, "noteheadHalf"), head(150.0, bottomLine, "noteheadHalf"))
        val rests = listOf(100.0, 150.0).map { x -> DrawnGlyph("restQuarter", Box(x, top + 0.5 * space, x + 1.1 * space, top + 2.5 * space)) }
        val quarters = listOf(head(125.0, g4), head(175.0, c5))
        val measure = read(halves + rests + quarters, halves.map { stemDown(it) } + quarters.map { stemUp(it) }).single()
        val restVoice = measure.events.first { it.event is Rest }.event.voice
        val withRests = measure.events.filter { it.event.voice == restVoice }
        val others = measure.events.filter { it.event.voice != restVoice }
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 4), Fraction.of(1, 2), Fraction.of(3, 4)), withRests.map { it.event.onset })
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 2)), others.map { it.event.onset })
        assertEquals(listOf(NoteType.HALF, NoteType.HALF), others.map { it.event.duration.type })
    }

    /** The same under a whole note, which has no stem: the notes with a stem are the rest's voice. */
    @Test
    fun theNotesWithAStemBesideARestOverAWholeNoteAreItsVoice() {
        val whole = head(100.0, bottomLine, "noteheadWhole")
        val rest = DrawnGlyph("restQuarter", Box(100.0, top + 0.5 * space, 100.0 + 1.1 * space, top + 2.5 * space))
        val quarters = listOf(head(125.0, g4), head(150.0, c5), head(175.0, g4))
        val measure = read(listOf(whole, rest) + quarters, quarters.map { stemUp(it) }).single()
        val restVoice = measure.events.first { it.event is Rest }.event.voice
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 4), Fraction.of(1, 2), Fraction.of(3, 4)),
            measure.events.filter { it.event.voice == restVoice }.map { it.event.onset })
        assertEquals(listOf(NoteType.WHOLE), measure.events.filter { it.event.voice != restVoice }.map { it.event.duration.type })
    }

    /**
     * One head with two stems, up on its right and down on its left: a melody and an
     * accompaniment on one staff that strike the same note. It is a note of both voices (Lettre à
     * France, measure 9; it was given to one stem only, and the other voice lost it).
     */
    @Test
    fun aHeadWithTwoStemsIsANoteOfBothVoices() {
        val shared = head(100.0, g4)
        val measure = read(listOf(shared), listOf(stemUp(shared), stemDown(shared))).single()
        assertEquals(2, measure.events.size)
        assertEquals(2, measure.events.map { it.event.voice }.distinct().size)
        assertEquals(listOf("G4", "G4"), measure.events.map { (it.event as Chord).pitches.single().toString() })
        assertEquals(setOf(Stem.UP, Stem.DOWN), measure.events.map { (it.event as Chord).stem }.toSet())
    }

    /**
     * A head shared by a stem up and a stem down goes to each stem's voice, even when other notes
     * of the measure do not tell the voices by their stems (Lettre à France, measure 15: one pair
     * of stems down struck together, and the shared B♭s down all went to the upper voice, which
     * overflowed its measure).
     */
    @Test
    fun aSharedHeadGoesToTheVoiceOfEachStem() {
        val shared = head(100.0, c5)
        val high = head(160.0, c5)
        val low = head(160.5, g4 + space)
        val measure = read(listOf(shared, high, low), listOf(stemUp(shared), stemDown(shared), stemDown(high), stemDown(low))).single()
        val sharedEvents = measure.events.filter { it.box.left == shared.box.left }.map { it.event as Chord }
        assertEquals(mapOf(Stem.UP to 1, Stem.DOWN to 2), sharedEvents.associate { it.stem to it.voice })
    }

    @Test
    fun aWholeRestHangsFromALineAndAHalfRestSitsOnOne() {
        // measure 1: a half rest on the middle line, then a half note; measure 2: a whole rest alone
        val halfRest = DrawnGlyph("restWhole", Box(100.0, top + 1.5 * space, 106.0, top + 2 * space))
        val note = head(130.0, g4, "noteheadHalf")
        val wholeRest = DrawnGlyph("restWhole", Box(220.0, top + space, 226.0, top + 1.5 * space))
        val measures = read(listOf(halfRest, note, wholeRest), listOf(stemUp(note), barline(200.0)))
        assertEquals(listOf(NoteType.HALF, NoteType.HALF), types(measures[0]))
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 2)), onsets(measures[0]))
        val rest = measures[1].events.single().event as Rest
        assertEquals(NoteType.WHOLE, rest.duration.type)
        assertTrue(rest.wholeMeasure)
    }

    @Test
    fun stemsUpAndDownStruckTogetherAreTwoVoices() {
        // voice 1: two half notes, stems up; voice 2: a quarter rest, then three quarters, stems down
        val upper = listOf(head(100.0, top + 0.5 * space, "noteheadHalf"), head(140.0, top + 0.5 * space, "noteheadHalf"))
        val lowerRest = DrawnGlyph("restQuarter", Box(100.0, top + 2.5 * space, 104.0, top + 5 * space))
        val lower = listOf(head(120.0, bottomLine), head(140.0, bottomLine), head(160.0, bottomLine))
        val measure = read(upper + lowerRest + lower, upper.map { stemUp(it) } + lower.map { stemDown(it) }).single()
        val voice1 = measure.events.filter { it.event.voice == 1 }
        val voice2 = measure.events.filter { it.event.voice == 2 }
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 2)), voice1.map { it.event.onset })
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 4), Fraction.of(1, 2), Fraction.of(3, 4)), voice2.map { it.event.onset })
        assertTrue(voice2.first().event is Rest)
    }

    /**
     * A melody over chords, both with stems up (the chords' stems stop under the melody's heads):
     * still two voices, the upper one first.
     */
    @Test
    fun twoVoicesWithStemsUpGoByHeight() {
        val melodyY = top - 1.5 * space // B5
        val melody = listOf(head(100.0, melodyY), head(115.0, melodyY))
        val melodyStems = melody.map { DrawnLine(it.box.right, melodyY, it.box.right, melodyY - 2.5 * space, 0.5) }
        val flag = DrawnGlyph("flag8thUp", Box(melodyStems[1].x1, melodyStems[1].y2, melodyStems[1].x1 + 0.9 * space, melodyStems[1].y2 + 2 * space))
        val chord = head(100.0, g4)
        val chordStem = DrawnLine(chord.box.right, g4, chord.box.right, melodyY + space, 0.5)
        val measure = read(melody + flag + chord, melodyStems + chordStem + melody.map { ledger(it, top - space) }).single()
        val voice1 = measure.events.filter { it.event.voice == 1 }.map { (it.event as Chord).pitches.map { p -> p.toString() } }
        val voice2 = measure.events.filter { it.event.voice == 2 }.map { (it.event as Chord).pitches.map { p -> p.toString() } }
        assertEquals(listOf(listOf("B5"), listOf("B5")), voice1)
        assertEquals(listOf(listOf("G4")), voice2)
    }

    /**
     * Chords whose stem runs up to a melody's half note, whose own stem goes on from it: one line on
     * the page, two voices (a stem holds notes of one value).
     */
    @Test
    fun aHalfNoteOnTheStemOfBlackOnesIsAnotherVoice() {
        val melodyY = top - 1.5 * space
        val half = head(100.0, melodyY, "noteheadHalf")
        val chord = listOf(head(100.0, g4), head(100.0, bottomLine))
        val line = DrawnLine(half.box.right, bottomLine, half.box.right, melodyY - 3 * space, 0.5)
        val next = head(120.0, g4)
        val measure = read(listOf(half) + chord + next, listOf(line, stemUp(next), ledger(half, top - space))).single()
        val voice1 = measure.events.filter { it.event.voice == 1 }.map { it.event.duration.type }
        val voice2 = measure.events.filter { it.event.voice == 2 }.map { it.event.duration.type }
        assertEquals(listOf(NoteType.HALF), voice1)
        assertEquals(listOf(NoteType.QUARTER, NoteType.QUARTER), voice2)
    }

    @Test
    fun stemsTurningAtTheMiddleLineStayOneVoice() {
        val low = head(100.0, g4)
        val high = head(125.0, top)
        val measure = read(listOf(low, high), listOf(stemUp(low), stemDown(high))).single()
        assertEquals(listOf(1, 1), measure.events.map { it.event.voice })
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 4)), onsets(measure))
    }

    @Test
    fun aGraceNoteTakesNoTime() {
        val grace = head(100.0, c5, height = 0.65)
        val note = head(110.0, g4)
        val measure = read(listOf(grace, note), listOf(stemUp(grace), stemUp(note))).single()
        val chords = measure.events.map { it.event as Chord }
        assertEquals(listOf(true, false), chords.map { it.grace })
        assertEquals(listOf(Fraction.ZERO, Fraction.ZERO), chords.map { it.onset })
    }

    /**
     * A grace note alone, its flag too small to be read, is an eighth (an acciaccatura, slashed),
     * not a quarter (J'ai encore rêvé d'elle, tenor, measure 40).
     */
    /**
     * Two whole notes side by side, a little apart (two voices on one note, the second head set
     * off: Pas de boogie woogie, measure 15), are struck together: one after the other they would
     * last two measures.
     */
    @Test
    fun wholeNotesSideBySideAreStruckTogether() {
        val first = head(100.0, c5, name = "noteheadWhole")
        val second = head(first.box.right + 0.3 * space, c5, name = "noteheadWhole")
        val measure = read(listOf(first, second), emptyList()).single()
        assertEquals(listOf(Fraction.ZERO), measure.events.map { it.event.onset }.distinct())
    }

    /** X heads are a drum's, not pitches (a snare drum over a piano, J'ai encore rêvé d'elle measure 41). */
    @Test
    fun xHeadsAreMarked() {
        val drum = head(100.0, c5, name = "noteheadXBlack")
        val note = head(130.0, g4)
        val measure = read(listOf(drum, note), listOf(stemUp(drum), stemUp(note))).single()
        assertEquals(listOf(setOf(0), emptySet<Int>()), measure.events.map { (it.event as Chord).crossHeads })
    }

    @Test
    fun aGraceNoteAloneIsAnEighth() {
        val grace = head(100.0, c5, height = 0.65)
        val note = head(110.0, g4)
        val measure = read(listOf(grace, note), listOf(stemUp(grace), stemUp(note))).single()
        val chords = measure.events.map { it.event as Chord }
        assertEquals(listOf(NoteType.EIGHTH, NoteType.QUARTER), chords.map { it.duration.type })
    }

    /**
     * The accidental of the note a grace note leads to stands between them: the grace note is
     * further from its note by its width (Je suis malade, 40: a slashed D flat 2.7 spaces before
     * a D natural, played as an eighth of its own).
     */
    @Test
    fun aGraceNoteLeadsToItsNotePastItsAccidental() {
        val grace = head(100.0, c5, height = 0.65)
        val natural = DrawnGlyph("accidentalNatural", Box(108.0, c5 - 1.4 * space, 111.0, c5 + 1.4 * space))
        val note = head(113.5, c5)
        val measure = read(listOf(grace, natural, note), listOf(stemUp(grace), stemUp(note))).single()
        assertEquals(listOf(true, false), measure.events.map { (it.event as Chord).grace })
    }

    /**
     * A grace note has a stem: a small whole head is a curve misread (a slur's end in J'ai encore
     * rêvé d'elle, measure 28), and read as a grace note it broke the beam it sat in.
     */
    @Test
    fun aSmallWholeHeadIsNoGraceNote() {
        val first = head(100.0, g4)
        val misread = head(110.0, c5, name = "noteheadWhole", height = 0.7)
        val second = head(120.0, g4)
        val measure = read(listOf(first, misread, second), listOf(stemUp(first), stemUp(second))).single()
        assertEquals(listOf("G4", "G4"), measure.events.map { (it.event as Chord).pitches.single().toString() })
    }

    /**
     * A whole rest drawn beside a whole chord, over it: the melody rests the whole measure while
     * the choir holds its chord, two voices (Pas de boogie woogie, 10: one voice, the rest after
     * the chord, overflowed and was cut with its fermata).
     */
    @Test
    fun aWholeRestBesideAWholeChordIsAVoiceOfItsOwn() {
        val d = head(80.0, bottomLine + space / 2, name = "noteheadWhole")
        val f = head(80.0, bottomLine - space / 2, name = "noteheadWhole")
        val rest = DrawnGlyph("restWhole", Box(150.0, top + space, 157.0, top + 1.5 * space))
        val measure = read(listOf(d, f, rest), listOf(ledger(d, bottomLine + space))).single()
        val events = measure.events.map { it.event }
        val silence = events.filterIsInstance<com.musigatto.fosscore.pdfscore.music.Rest>().single()
        val chord = events.filterIsInstance<Chord>().single()
        assertEquals(Fraction.ZERO, silence.onset)
        assertEquals(Fraction.ZERO, chord.onset)
        assertEquals(listOf(1, 2), listOf(silence.voice, chord.voice))
    }

    /**
     * Two small whole heads one on the other are a chord, not a curve misread: a choir's whole
     * notes tied over from the line before, alone in their measure (Pas de boogie woogie, 10; lost,
     * their tie ended on the choir's next D and F, in 25 and 47).
     */
    @Test
    fun aChordOfSmallWholeHeadsIsAChord() {
        val g = head(100.0, g4, name = "noteheadWhole", height = 0.7)
        val b = head(100.0, g4 - space, name = "noteheadWhole", height = 0.7)
        // the next measure's notes, of the normal size
        val next = listOf(250.0, 300.0, 350.0, 400.0).map { head(it, g4) }
        val measure = read(listOf(g, b) + next, listOf(barline(200.0)) + next.map { stemUp(it) }).first()
        assertEquals(listOf("B4", "G4"), measure.events.flatMap { (it.event as Chord).pitches.map { p -> p.toString() } }.sorted())
    }

    /**
     * Small notes struck with the other voice's notes (a cue line, "synthé" over a piano's chords)
     * are a voice of their own, not grace notes: read as grace notes, their rest came first and
     * the piano's rest after it, the piano a beat late (J'ai encore rêvé d'elle, measure 18).
     */
    /**
     * Rests drawn under the notes with stems up and over the notes with stems down say the stems
     * tell the voices: up the upper voice, down the lower one (Pas de boogie woogie, measure 41:
     * the melody's B♭ and rests over the choirs' notes, which went to the melody's voice).
     */
    @Test
    fun restsBesideBothStemsSayTheStemsTellTheVoices() {
        val melody = head(100.0, c5)
        val underMelody = DrawnGlyph("restQuarter", Box(100.0, g4, 100.0 + 1.1 * space, g4 + 2 * space))
        val choirs = listOf(140.0, 160.0).map { head(it, g4) }
        val overChoirs = DrawnGlyph("restQuarter", Box(140.0, top - 2 * space, 140.0 + 1.1 * space, top))
        val measure = read(listOf(melody, underMelody, overChoirs) + choirs, listOf(stemUp(melody)) + choirs.map { stemDown(it) }).single()
        val voiceOf: Map<String, Int> = measure.events.associate { placed ->
            val key = (placed.event as? Chord)?.let { c -> "${c.pitches.single()}@${placed.box.left}" } ?: "rest@${placed.box.top}"
            key to placed.event.voice
        }
        assertEquals(1, voiceOf["C5@100.0"])
        assertEquals(2, voiceOf["G4@140.0"])
        assertEquals(2, voiceOf["G4@160.0"])
    }

    /**
     * Small notes spaced as notes are, leading to no normal note close after them, are a voice of
     * their own, not grace notes (the choirs' "boogie woogie" in small notes, Pas de boogie woogie
     * measure 41): read as grace notes, they took no time and the other voice overflowed.
     */
    @Test
    fun smallNotesSpacedAsNotesAreAVoice() {
        // the melody's notes, normal ones, then the choirs' small ones
        val normals = listOf(80.0, 95.0, 110.0, 125.0).map { head(it, g4) }
        val smalls = listOf(150.0, 170.0, 190.0).map { head(it, c5, height = 0.65) }
        val measure = read(normals + smalls, normals.map { stemUp(it) } + smalls.map { stemDown(it) }).single()
        val chords = measure.events.map { it.event as Chord }.filter { it.pitches.single().toString() == "C5" }
        assertEquals(listOf(false, false, false), chords.map { it.grace })
        assertEquals(3, chords.map { it.onset }.distinct().size)
    }

    @Test
    fun smallNotesStruckWithTheOtherVoiceAreACueVoice() {
        val upperRest = DrawnGlyph("restQuarter", Box(100.0, top - 0.5 * space, 100.0 + 1.1 * space, top + 1.5 * space))
        val lowerRest = DrawnGlyph("restQuarter", Box(100.0, top + 2.5 * space, 100.0 + 1.1 * space, top + 4.5 * space))
        val cues = listOf(150.0, 200.0, 250.0).map { head(it, top, height = 0.65) }
        val notes = listOf(150.0, 200.0, 250.0).map { head(it, g4) }
        val measure = read(listOf(upperRest, lowerRest) + cues + notes, cues.map { stemUp(it) } + notes.map { stemDown(it) }).single()
        val cueChords = measure.events.filter { (it.event as? Chord)?.pitches?.single()?.toString() == "F5" }.map { it.event as Chord }
        assertEquals(listOf(false, false, false), cueChords.map { it.grace })
        assertEquals(listOf(Fraction.of(1, 4), Fraction.of(1, 2), Fraction.of(3, 4)), cueChords.map { it.onset })
        val rests = measure.events.filter { it.event is Rest }
        assertEquals(listOf(Fraction.ZERO, Fraction.ZERO), rests.map { it.event.onset })
        val lower = measure.events.filter { (it.event as? Chord)?.pitches?.single()?.toString() == "G4" }
        assertEquals(listOf(Fraction.of(1, 4), Fraction.of(1, 2), Fraction.of(3, 4)), lower.map { it.event.onset })
    }

    /**
     * A whole note over chords with a rest beside it: a rest further on, among the chords, is
     * theirs (it went to the whole note's voice, the chords' measure a beat too long: J'ai encore
     * rêvé d'elle, measure 19).
     */
    @Test
    fun aRestAmongAVoicesChordsIsTheirs() {
        val whole = head(100.0, top, "noteheadWhole")
        val firstRest = DrawnGlyph("restQuarter", Box(100.0, top + 2.5 * space, 100.0 + 1.1 * space, top + 4.5 * space))
        val notes = listOf(150.0, 250.0).map { head(it, g4) }
        val laterRest = DrawnGlyph("restQuarter", Box(200.0, top + 2.5 * space, 200.0 + 1.1 * space, top + 4.5 * space))
        val measure = read(listOf(whole, firstRest, laterRest) + notes, notes.map { stemDown(it) }).single()
        val lower = measure.events.filter { it.box.left > 99.0 && it.event.let { e -> e is Rest || (e as Chord).pitches.single().toString() == "G4" } }
        assertEquals(setOf(2), lower.map { it.event.voice }.toSet())
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 4), Fraction.of(1, 2), Fraction.of(3, 4)), lower.map { it.event.onset })
    }

    /**
     * A whole note under a line of notes on stems, struck with its first: the whole note is a
     * voice, every note on a stem the other, however low (Lettre à France, measure 45: the low
     * notes of the line went to the whole note's voice, both past the measure's end).
     */
    @Test
    fun aWholeNoteUnderNotesOnStemsIsAVoiceOfItsOwn() {
        val whole = head(100.0, top + 6 * space, "noteheadWhole")
        val ledgers = listOf(DrawnLine(97.0, top + 5 * space, 110.0, top + 5 * space, 0.5), DrawnLine(97.0, top + 6 * space, 110.0, top + 6 * space, 0.5))
        val quarters = listOf(head(100.0, g4), head(125.0, top + 5 * space), head(150.0, g4), head(175.0, top + 5 * space))
        val measure = read(listOf(whole) + quarters, ledgers + quarters.map { stemUp(it) }).single()
        val chords = measure.events.map { it.event as Chord }
        assertEquals(listOf("G4", "C4", "G4", "C4"), chords.filter { it.voice == 1 }.map { it.pitches.single().toString() })
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 4), Fraction.of(1, 2), Fraction.of(3, 4)), chords.filter { it.voice == 1 }.map { it.onset })
        assertEquals(listOf("A3"), chords.filter { it.voice == 2 }.map { it.pitches.single().toString() })
    }

    /** Stems of two staves on almost the same x stay two stems: the upper one keeps its flag. */
    @Test
    fun stemsOfTwoStavesOnOneXStayApart() {
        val lowerTop = top + 10 * space
        val lowerLines = (0..4).map { DrawnLine(50.0, lowerTop + it * space, 550.0, lowerTop + it * space, 0.5) }
        val system = listOf(DrawnLine(50.0, top, 50.0, lowerTop + 4 * space, 0.8))
        val upper = head(100.0, g4)
        val upperStem = stemUp(upper)
        val flag = DrawnGlyph("flag8thUp", Box(upperStem.x1, upperStem.y2, upperStem.x1 + 0.9 * space, upperStem.y2 + 3 * space))
        val lower = head(100.0 - 0.01, lowerTop + 3 * space)
        val fClef = DrawnGlyph("fClef", Box(55.0, lowerTop - 0.2 * space, 55.0 + 2.7 * space, lowerTop + 3.3 * space))
        val page = PageDrawing(
            600.0, 800.0, listOf(clef, fClef, upper, flag, lower),
            staffLines + lowerLines + system + upperStem + stemUp(lower), emptyList(), emptyList(),
        )
        val staves = StaffNotes.read(page, Staves.find(page)).single()
        assertEquals(listOf(NoteType.EIGHTH), types(Rhythms.read(page, staves[0]).single()))
        assertEquals(listOf(NoteType.QUARTER), types(Rhythms.read(page, staves[1]).single()))
    }

    /** An italic "3" in a text font, its baseline at [y], centred on [x]. */
    private fun number(text: String, x: Double, y: Double) = DrawnText(text, "Edwin-Italic", x - 0.3 * 2 * space, y, 2 * space)

    /** A quarter and an eighth under a bracketed "3": three eighths in the time of two. */
    @Test
    fun aBracketedThreeMakesATriplet() {
        val quarter = head(100.0, g4)
        val eighth = head(115.0, g4)
        val after = head(140.0, g4)
        val s2 = stemUp(eighth)
        val flag = DrawnGlyph("flag8thUp", Box(s2.x1, s2.y2, s2.x1 + 0.9 * space, s2.y2 + 3 * space))
        // the bracket over the stems' ends: a hook down at each end, the "3" in its middle
        val y = s2.y2 - 1.5 * space
        val bracket = listOf(
            DrawnLine(quarter.box.left, y, 108.0, y, 0.5), DrawnLine(112.0, y, s2.x1, y, 0.5),
            DrawnLine(quarter.box.left, y, quarter.box.left, y + 0.75 * space, 0.5), DrawnLine(s2.x1, y, s2.x1, y + 0.75 * space, 0.5),
        )
        val measure = read(
            listOf(quarter, eighth, flag, after), listOf(stemUp(quarter), s2, stemUp(after)) + bracket,
            texts = listOf(number("3", 110.0, y + 0.5 * space)),
        ).single()
        assertEquals(listOf(Fraction.of(2, 3), Fraction.of(2, 3), Fraction.of(1)), measure.events.map { it.event.duration.tuplet })
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 6), Fraction.of(1, 4)), onsets(measure))
    }

    /**
     * A rest that starts a bracket: the hook is drawn right of the rest's middle, the rest still
     * takes part in the triplet.
     */
    @Test
    fun aRestStartingABracketIsInTheTriplet() {
        val rest = DrawnGlyph("restQuarter", Box(100.0, top + space, 104.6, top + 4 * space))
        val eighth = head(112.0, g4)
        val after = head(130.0, g4)
        val s2 = stemUp(eighth)
        val flag = DrawnGlyph("flag8thUp", Box(s2.x1, s2.y2, s2.x1 + 0.9 * space, s2.y2 + 3 * space))
        val y = s2.y2 - 1.5 * space
        val hook = 103.0
        val bracket = listOf(
            DrawnLine(hook, y, 108.0, y, 0.5), DrawnLine(113.0, y, s2.x1, y, 0.5),
            DrawnLine(hook, y, hook, y + 0.75 * space, 0.5), DrawnLine(s2.x1, y, s2.x1, y + 0.75 * space, 0.5),
        )
        val measure = read(
            listOf(rest, eighth, flag, after), listOf(s2, stemUp(after)) + bracket,
            texts = listOf(number("3", (hook + s2.x1) / 2, y + 0.5 * space)),
        ).single()
        assertEquals(listOf(Fraction.of(2, 3), Fraction.of(2, 3), Fraction.of(1)), measure.events.map { it.event.duration.tuplet })
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 6), Fraction.of(1, 4)), onsets(measure))
    }

    /** Three beamed eighths with a "3" over their beam and no bracket. */
    @Test
    fun aThreeOverABeamMakesATriplet() {
        val heads = (0 until 3).map { head(100.0 + it * 3 * space, g4) }
        val after = head(150.0, g4)
        val stems = heads.map { stemUp(it) }
        val beam = flatBeamUp(stems[0].x1, stems[2].x1, stems[0].y2, 0)
        val measure = read(
            heads + after, stems + beam + stemUp(after),
            texts = listOf(number("3", stems[1].x1, stems[0].y2 - 0.5 * space)),
        ).single()
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 12), Fraction.of(1, 6), Fraction.of(1, 4)), onsets(measure))
    }

    /** A fingering "3" over a quarter is no triplet: a third of a quarter is no note's value. */
    @Test
    fun aFingeringIsNoTuplet() {
        val note = head(100.0, g4)
        val next = head(120.0, g4)
        val measure = read(listOf(note, next), listOf(stemDown(note), stemDown(next)), texts = listOf(number("3", 103.0, top - space))).single()
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 4)), onsets(measure))
    }

    /**
     * A "3" high over a melody's stems may be closer to the staff above it (another system): it
     * still goes with the notes it is nearest to.
     */
    @Test
    fun aTupletNumberGoesWithTheNearestNotes() {
        val lowerTop = top + 15 * space
        val lowerLines = (0..4).map { DrawnLine(50.0, lowerTop + it * space, 550.0, lowerTop + it * space, 0.5) }
        val lowerClef = DrawnGlyph("gClef", Box(55.0, lowerTop - 1.5 * space, 55.0 + 2.7 * space, lowerTop + 5.5 * space))
        val upperNote = head(100.0, top + 2 * space)
        val melodyY = lowerTop - 1.5 * space
        val quarter = head(100.0, melodyY)
        val eighth = head(115.0, melodyY)
        val s1 = stemUp(quarter)
        val s2 = stemUp(eighth)
        val flag = DrawnGlyph("flag8thUp", Box(s2.x1, s2.y2, s2.x1 + 0.9 * space, s2.y2 + 3 * space))
        val after = head(140.0, melodyY)
        val y = s2.y2 - 1.5 * space
        val bracket = listOf(
            DrawnLine(quarter.box.left, y, s2.x1, y, 0.5),
            DrawnLine(quarter.box.left, y, quarter.box.left, y + 0.75 * space, 0.5), DrawnLine(s2.x1, y, s2.x1, y + 0.75 * space, 0.5),
        )
        val page = PageDrawing(
            600.0, 800.0, listOf(clef, lowerClef, upperNote, quarter, eighth, flag, after),
            staffLines + lowerLines + bracket + listOf(stemUp(upperNote), s1, s2, stemUp(after)) + listOf(quarter, eighth, after).map { ledger(it, lowerTop - space) },
            emptyList(),
            listOf(number("3", 110.0, y + 0.3 * space)),
        )
        val systems = StaffNotes.read(page, Staves.find(page))
        assertEquals(2, systems.size)
        val lower = Rhythms.read(page, systems[1].single()).single()
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 6), Fraction.of(1, 4)), onsets(lower))
    }
}
