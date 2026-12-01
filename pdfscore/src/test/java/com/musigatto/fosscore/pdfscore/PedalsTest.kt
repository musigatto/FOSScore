package com.musigatto.fosscore.pdfscore

import org.junit.Assert.assertEquals
import org.junit.Test

class PedalsTest {
    private val space = 5.0

    // a voice over a piano's two braced staves
    private fun staff(top: Double) = Staff((0..4).map { top + it * space }, 50.0, 550.0)
    private val voice = staff(100.0)
    private val right = staff(160.0)
    private val left = staff(220.0)
    private val system = StaffSystem(listOf(voice, right, left), listOf(1..2))
    private val under = left.bottom + 2 * space

    private fun page(glyphs: List<DrawnGlyph> = emptyList(), lines: List<DrawnLine> = emptyList()) =
        PageDrawing(600.0, 800.0, glyphs, lines, emptyList(), emptyList())

    private fun ped(x: Double) = DrawnGlyph("keyboardPedalPed", Box(x, under - space, x + 3 * space, under + space))
    private fun star(x: Double) = DrawnGlyph("keyboardPedalUp", Box(x, under - 0.8 * space, x + 1.5 * space, under + 0.8 * space))
    private fun level(from: Double, to: Double, y: Double = under + space) = DrawnLine(from, y, to, y, 0.7)
    private fun hook(x: Double, y: Double = under + space) = DrawnLine(x, y, x, y - 1.5 * space, 0.7)

    /** "Ped." and its star under the piano's left hand: pressed, then let go, on that staff (Lucie). */
    @Test
    fun aPedSignAndItsStarPressAndLetGo() {
        val marks = Pedals.read(page(listOf(ped(100.0), star(300.0))), listOf(system)).single()
        assertEquals(listOf(PedalMark(2, 100.0, PedalMark.Kind.DOWN), PedalMark(2, 300.0, PedalMark.Kind.UP)), marks)
    }

    /**
     * "Ped." and a line from it to a hook up: let go at the hook, the measure before it when the
     * hook stands on a barline (Pas de boogie woogie, printed without fonts).
     */
    @Test
    fun aPedalLineIsLetGoAtItsHook() {
        val marks = Pedals.read(page(listOf(ped(100.0)), listOf(level(116.0, 300.0), hook(300.0))), listOf(system)).single()
        assertEquals(listOf(PedalMark.Kind.DOWN, PedalMark.Kind.UP), marks.map { it.kind })
        assertEquals(300.0 - 0.3 * space, marks[1].x, 1e-9)
    }

    /** A line hooked at both ends, with no sign: pressed at the first hook, let go at the second. */
    @Test
    fun aBracketLineIsAPedal() {
        val marks = Pedals.read(page(lines = listOf(hook(100.0), level(100.0, 300.0), hook(300.0))), listOf(system)).single()
        assertEquals(listOf(PedalMark.Kind.DOWN, PedalMark.Kind.UP), marks.map { it.kind })
    }

    /**
     * A beam drawn as a thick stroke under the left hand, its stems rising from its ends: no pedal
     * (Lettre à France, LilyPond printed without fonts, read a pedal on every beat of measure 4).
     */
    @Test
    fun aBeamWithItsStemsIsNoPedal() {
        val y = under + space
        val beam = listOf(DrawnLine(100.0, y, 130.0, y, 0.5 * space), hook(100.0), hook(130.0))
        assertEquals(emptyList<PedalMark>(), Pedals.read(page(lines = beam), listOf(system)).single())
    }

    /** A notch up in the line: let go and pressed again there; the line goes on after it to its hook. */
    @Test
    fun aNotchChangesThePedal() {
        val y = under + space
        val notch = listOf(DrawnLine(195.0, y, 200.0, y - space, 0.7), DrawnLine(200.0, y - space, 205.0, y, 0.7))
        val marks = Pedals.read(page(listOf(ped(100.0)), listOf(level(116.0, 195.0), level(205.0, 300.0), hook(300.0)) + notch), listOf(system)).single()
        assertEquals(listOf(PedalMark.Kind.DOWN, PedalMark.Kind.CHANGE, PedalMark.Kind.UP), marks.map { it.kind })
        assertEquals(200.0, marks[1].x, 1e-9)
    }

    /**
     * A bracket hooked at both ends under a staff that is no keyboard's (the voice): a tuplet's,
     * not a pedal (Lucie read two pedals in measures 35 and 37).
     */
    @Test
    fun aBracketUnderTheVoiceIsNoPedal() {
        val y = voice.bottom + 3 * space
        val bracket = listOf(DrawnLine(100.0, y, 100.0, y - space, 0.7), DrawnLine(100.0, y, 160.0, y, 0.7), DrawnLine(160.0, y, 160.0, y - space, 0.7))
        assertEquals(emptyList<PedalMark>(), Pedals.read(page(lines = bracket), listOf(system)).single())
    }

    /**
     * The pedal stays down over a line's end. "Ped." opening the next system says it still is
     * (MuseScore's "(Ped.)"); further on, "Ped." while it is down lets it go and presses it again.
     */
    @Test
    fun thePedalIsPlayedAcrossSystems() {
        val first = listOf(PedalMark(2, 400.0, PedalMark.Kind.DOWN))
        val second = listOf(PedalMark(2, 60.0, PedalMark.Kind.DOWN), PedalMark(2, 200.0, PedalMark.Kind.DOWN), PedalMark(2, 300.0, PedalMark.Kind.UP))
        val played = Pedals.played(listOf(first, second), listOf(listOf(0, 1, 2), listOf(0, 1, 2)))
        assertEquals(mapOf(2 to listOf(Pedal(400.0, true))), played[0])
        assertEquals(mapOf(2 to listOf(Pedal(200.0, false), Pedal(200.0, true), Pedal(300.0, false))), played[1])
    }

    /** A line coming from the system before is let go at its hook only if the pedal is down. */
    @Test
    fun aRunningLineLetsGoOnlyAPedalDown() {
        val end = listOf(PedalMark(2, 150.0, PedalMark.Kind.UP, whileDown = true))
        assertEquals(mapOf(2 to emptyList<Pedal>()), Pedals.played(listOf(end), listOf(listOf(0, 1, 2)))[0])
        val down = listOf(PedalMark(2, 400.0, PedalMark.Kind.DOWN))
        assertEquals(mapOf(2 to listOf(Pedal(150.0, false))), Pedals.played(listOf(down, end), listOf(listOf(0, 1, 2), listOf(0, 1, 2)))[1])
    }
}
