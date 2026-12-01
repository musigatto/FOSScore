package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ledger lines taken out of a scan, and what is no ledger line. */
class LedgerLinesTest {
    // a staff with lines every 20 rows from row 100, columns 0..299
    private val staff = BitmapStaff(doubleArrayOf(100.0, 120.0, 140.0, 160.0, 180.0), 0, 299, 300, intArrayOf(0))

    private fun page(): InkMask {
        val m = InkMask(300, 300)
        for (k in 0 until 5) for (x in 0..299) for (y in 100 + 20 * k..101 + 20 * k) m[x, y] = true
        return m
    }

    /**
     * A tie over the staff whose flat top lies where the first ledger line would: it was erased as
     * one, the tie cut in pieces nothing read (Mistral gagnant, measure 3).
     */
    @Test
    fun aTieAtALedgerLinesHeightIsKept() {
        val m = page()
        for (x in 40..160) {
            val y = (80 + 0.0012 * (x - 100) * (x - 100)).toInt() // flat top at row 80, a space over the staff
            for (t in 0..2) m[x, y + t] = true
        }
        val free = LineRemoval.remove(m, listOf(staff), 2.0)
        assertTrue((40..160).all { x -> (60..99).any { free[x, it] } })
    }

    /** A head on the first ledger line over the staff: the line is erased, the head kept. */
    @Test
    fun aLedgerLineHoldingAHeadIsErased() {
        val m = page()
        for (x in 190..225) for (y in 80..81) m[x, y] = true // the ledger line
        for (x in 196..219) for (y in 71..89) m[x, y] = true // its head
        val found = mutableListOf<LineRemoval.Ledger>()
        val free = LineRemoval.remove(m, listOf(staff), 2.0, found)
        assertEquals(1, found.size)
        assertFalse(free[192, 80])
        assertTrue(free[205, 80])
    }

    /** A note two ledger lines over the staff: the inner line, with no head, leads to it. */
    @Test
    fun anInnerLedgerLineLeadingToAHeadIsErased() {
        val m = page()
        for (x in 190..225) for (y in 80..81) m[x, y] = true
        for (x in 190..225) for (y in 60..61) m[x, y] = true
        for (x in 196..219) for (y in 51..69) m[x, y] = true // the head on the second line
        val found = mutableListOf<LineRemoval.Ledger>()
        LineRemoval.remove(m, listOf(staff), 2.0, found)
        assertEquals(2, found.size)
    }

    /**
     * An eighth rest's slanted stroke across a staff line (Hallelujah's scan, measure 3): each
     * column was kept only where the stroke touched the line from above or from below, the line
     * erased between them, the rest cut in two pieces the model did not know.
     */
    @Test
    fun aSlantedStrokeAcrossALineStaysWhole() {
        val m = InkMask(300, 300)
        for (k in 0 until 5) for (x in 0..299) for (y in 100 + 20 * k..103 + 20 * k) m[x, y] = true
        // the rest as the scan has it, its stroke over and under the line at rows 120..123
        val rest = listOf(
            106 to ".....####..............",
            107 to "...########............",
            108 to "..#########............",
            109 to ".###########...........",
            110 to ".###########........##.",
            111 to ".###########......####.",
            112 to "..#########.....######.",
            113 to "..#########..########..",
            114 to "...##################..",
            115 to ".....#########....###..",
            116 to ".................###...",
            117 to ".................###...",
            118 to "................###....",
            119 to "...............####....",
            124 to "..............###......",
            125 to ".............####......",
            126 to ".............###.......",
            127 to ".............###.......",
            128 to "............####.......",
            129 to "............###........",
            130 to "...........####........",
            131 to "..........####.........",
            132 to "..........###..........",
            133 to ".........####..........",
            134 to ".........####..........",
            135 to "........####...........",
            136 to "........####...........",
            137 to ".......#####...........",
            138 to ".......####............",
        )
        for ((y, row) in rest) row.forEachIndexed { x, c -> if (c == '#') m[150 + x, y] = true }
        val staff = BitmapStaff(doubleArrayOf(101.5, 121.5, 141.5, 161.5, 181.5), 0, 299, 300, intArrayOf(0))
        val free = LineRemoval.remove(m, listOf(staff), 4.0)
        val window = InkMask(30, 36)
        for (y in 0 until 36) for (x in 0 until 30) window[x, y] = free[147 + x, 104 + y]
        assertEquals(1, Components.of(window).count)
    }

    /**
     * A tie under the staff between two heads in the space under its last line, its flat bottom
     * where the first ledger line would be: the heads over it need no ledger line, and the tie was
     * erased as one (Mistral gagnant, the left hand's ties of measures 14, 17 and 21).
     */
    @Test
    fun aTieUnderHeadsNeedingNoLedgerLineIsKept() {
        val m = page()
        for (x0 in intArrayOf(50, 90)) for (x in x0..x0 + 23) for (y in 182..194) m[x, y] = true // the heads
        for (x in 52..112) {
            val y = (200 - 0.006 * (x - 82) * (x - 82)).toInt() // flat bottom at row 200, under the heads
            for (t in 0..2) m[x, y + t] = true
        }
        val free = LineRemoval.remove(m, listOf(staff), 2.0)
        assertTrue((56..108).all { x -> (195..215).any { free[x, it] } })
    }

    /**
     * A note three ledger lines over a staff close under another one (Hallelujah's left hand,
     * measure 62): the staff over erased the outer ledger lines first, from its side, and the inner
     * one, no longer led to from the head, stayed and the note was lost.
     */
    @Test
    fun anInnerLedgerLineTheStaffOverErasedLeadsToTheHead() {
        val m = InkMask(300, 400)
        for (top in intArrayOf(100, 280)) for (k in 0 until 5) for (x in 0..299) for (y in top + 20 * k..top + 1 + 20 * k) m[x, y] = true
        for (y in intArrayOf(220, 240, 260)) for (x in 190..225) for (t in 0..1) m[x, y + t] = true // the ledger lines
        for (x in 196..219) for (y in 211..229) m[x, y] = true // the head on the outer one
        val over = BitmapStaff(doubleArrayOf(100.0, 120.0, 140.0, 160.0, 180.0), 0, 299, 300, intArrayOf(0))
        val under = BitmapStaff(doubleArrayOf(280.0, 300.0, 320.0, 340.0, 360.0), 0, 299, 300, intArrayOf(0))
        val free = LineRemoval.remove(m, listOf(over, under), 2.0)
        assertFalse((190..195).any { x -> free[x, 260] || free[x, 240] || free[x, 220] })
    }

    /**
     * Two ties one over the other between the staves of a system, their flat bottoms where the
     * staff under has its fourth and fifth ledger lines (Mistral gagnant, after the fermata of
     * measure 80): together they spanned a head's height over the line, and both were erased.
     */
    @Test
    fun twoTiesOneOverTheOtherAreNoLedgerLines() {
        val m = InkMask(300, 420)
        for (top in intArrayOf(100, 316)) for (k in 0 until 5) for (x in 0..299) for (y in top + 20 * k..top + 1 + 20 * k) m[x, y] = true
        for (bottom in intArrayOf(218, 238)) for (x in 110..190) {
            val y = (bottom - 0.006 * (x - 150) * (x - 150)).toInt() // flat bottom at the next staff's ledger lines
            for (t in 0..2) m[x, y - t] = true
        }
        val over = BitmapStaff(doubleArrayOf(100.0, 120.0, 140.0, 160.0, 180.0), 0, 299, 300, intArrayOf(0))
        val under = BitmapStaff(doubleArrayOf(316.0, 336.0, 356.0, 376.0, 396.0), 0, 299, 300, intArrayOf(0))
        val free = LineRemoval.remove(m, listOf(over, under), 2.0)
        assertTrue((112..188).all { x -> (200..220).any { free[x, it] } && (221..240).any { free[x, it] } })
    }

    /**
     * A tie whose flat top lies on a staff line (Mistral gagnant, the chord after the fermata of
     * measure 80): stroke and line together were short enough to erase, and the tie was cut in
     * two at its legs, read as no tie.
     */
    @Test
    fun aTieAlongAStaffLineStaysWhole() {
        val m = InkMask(300, 300)
        for (k in 0 until 5) for (x in 0..299) for (y in 100 + 20 * k..101 + 20 * k) m[x, y] = true
        // the tie as the scan has it (each character two columns), the line at rows 120..121
        val tie = listOf(
            119 to "......................#####.........................",
            122 to "..........#############################.............",
            123 to ".......##################################...........",
            124 to "......####################################..........",
            125 to "....########........................########........",
            126 to "..#########...........................########......",
            127 to ".#######................................######......",
            128 to "######....................................######....",
            129 to "#####.......................................####....",
            130 to "#####.........................................###...",
            131 to "#####..........................................###..",
            132 to "#####...........................................###.",
            133 to "#####...........................................###.",
        )
        for ((y, row) in tie) row.forEachIndexed { i, c -> if (c == '#') for (d in 0..1) m[100 + 2 * i + d, y] = true }
        val free = LineRemoval.remove(m, listOf(staff), 2.2)
        val window = InkMask(110, 20)
        for (y in 0 until 20) for (x in 0 until 110) window[x, y] = free[98 + x, 117 + y]
        assertEquals(1, Components.of(window).count)
    }
}
