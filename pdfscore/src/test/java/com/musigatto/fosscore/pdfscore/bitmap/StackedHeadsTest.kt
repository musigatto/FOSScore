package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A rolled chord of three half notes on one stem, as Mistral gagnant's scan has it: each head's
 * slot slants across into the next head, so with the stem erased the heads fell apart in three
 * slanted bands, none a head, and the chord was lost. Pieces whose boxes overlap, beside the
 * chord's one stem, are one stack again, cut into its heads.
 */
class StackedHeadsTest {
    private val space = 20.9

    private val heads = listOf(
        "........#######...........####",
        "........#######...........####",
        "........#######...........####",
        "......#########...........####",
        ".....##########...........####",
        "....###########...........####",
        "....###########...........####",
        "...###########...........#####",
        "..##########............#####.",
        "..#########............######.",
        ".#########............#######.",
        ".#######.............#######..",
        ".######............#########..",
        "######............#########...",
        "#####............##########...",
        "####...........###########....",
        "###..........#############....",
        "###........#############......",
        "###......##############.......",
        "###......##############.......",
        "###......##############...###.",
        "###......##############...###.",
        "###......##############...###.",
        "###......##############...###.",
        "###...###############.....###.",
        "###..##############.......####",
        "###.#############.........####",
        "###############...........####",
        "##############...........#####",
        "############............#####.",
        "###########............######.",
        "#########.............#######.",
        "#######..............########.",
        "#######............#########..",
        "######............##########..",
        "####............###########...",
        "####...........############...",
        "####.........#############....",
        "####.......#############......",
        "####.....###############......",
        "####...################.......",
        "####...################.......",
        "####...################.......",
        "####...################.......",
        "###....################.......",
        "###...###############.........",
        "###..##############...........",
        "###.#############.............",
        "###############...............",
        "##############................",
        "############..................",
        "###########...................",
        "#########.....................",
        "########......................",
        "#######.......................",
        "######........................",
    )

    @Test
    fun aStackOfHollowHeadsIsCutIntoItsHeads() {
        val img = InkMask(100, 200)
        heads.forEachIndexed { y, row -> row.forEachIndexed { x, c -> if (c == '#') img[20 + x, 20 + y] = true } }
        for (y in heads.size until 118) for (x in 0..2) img[20 + x, 20 + y] = true // the stem down
        val blobs = Blobs.find(img, listOf(Segment(20, 22, 20, 137, true)), emptyList(), space, 2.0)
        val pieces = blobs.filter { it.pass == 2 }
        assertEquals(3, pieces.size)
        assertTrue(pieces.all { it.y1 - it.y0 + 1 <= 1.0 * space })
    }

    /**
     * The same chord where the staff line under it cut the lowest head's bottom off the stack, a
     * component of its own (Mistral gagnant, measure 48): the stack looked a space short, its
     * bands fell between the heads, and the middle one was read as no head. Small stemless
     * pieces overlapping the stack belong to it.
     */
    @Test
    fun aHeadPieceALineCutOffIsPartOfTheStack() {
        val img = InkMask(100, 200)
        heads.forEachIndexed { y, row -> row.forEachIndexed { x, c -> if (c == '#') img[20 + x, 20 + y] = true } }
        for (y in heads.size until 118) for (x in 0..2) img[20 + x, 20 + y] = true // the stem down
        cutOff.forEachIndexed { y, row -> row.forEachIndexed { x, c -> if (c == '#') img[33 + x, 61 + y] = true } }
        val blobs = Blobs.find(img, listOf(Segment(20, 22, 20, 137, true)), emptyList(), space, 2.0)
        val centres = blobs.filter { it.pass == 2 }.map { (it.y0 + it.y1) / 2.0 }.sorted()
        // the heads' centres, a space apart from half a space under the stack's top
        val expected = listOf(30.0, 50.5, 71.0)
        assertEquals(3, centres.size)
        assertTrue(centres.toString(), centres.zip(expected).all { (c, e) -> kotlin.math.abs(c - e) <= 0.2 * space })
    }

    // the lowest head's bottom right, cut off by the staff line under the stack
    private val cutOff = listOf(
        ".............###.",
        ".............###.",
        ".............###.",
        ".............###.",
        ".............###.",
        ".............####",
        ".............####",
        ".............####",
        "............#####",
        "...........#####.",
        "..........######.",
        ".........#######.",
        "........#######..",
        "......#########..",
        ".....#########...",
        "...###########...",
        ".############....",
        "############.....",
        "###########......",
        "###########......",
        "##########.......",
        "##########.......",
        "##########.......",
        "##########.......",
    )
}
