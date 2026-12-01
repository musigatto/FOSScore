package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * A scan's fermata is an arc and a dot, two blobs: the classifier names the arc alone a fermata,
 * and an arc with no dot under it is a tie or a slur (Mistral gagnant, measure 17's left hand: a
 * tie whose ends sat on a staff line, kept with stubs of the line, was read as a fermata).
 */
class ScanFermatasTest {
    private val space = 20.0
    private val classes = listOf("fermataAbove", "slur", "augmentationDot")

    private fun names(blobs: List<Blob>, fermatas: Int): List<String> {
        val model = Golden.model
        assumeTrue(model != null)
        val rules = SymbolRules(blobs, emptyList(), space, 2.0, InkMask(800, 400), model!!)
        val scores = blobs.indices.map { if (it < fermatas) doubleArrayOf(0.8, 0.2, 0.0) else doubleArrayOf(0.0, 0.0, 1.0) }
        return rules.predict(scores, classes).names
    }

    @Test
    fun anArcOverADotIsAFermata() {
        val arc = Blob(1, 100, 100, 140, 115, InkMask(41, 16))
        val dot = Blob(1, 116, 108, 123, 115, InkMask(8, 8))
        assertEquals(listOf("fermataAbove", "augmentationDot"), names(listOf(arc, dot), 1))
    }

    @Test
    fun anArcWithNoDotIsATie() {
        val arc = Blob(1, 100, 100, 140, 115, InkMask(41, 16))
        val dot = Blob(1, 200, 108, 207, 115, InkMask(8, 8)) // a dot, but not under it
        assertEquals(listOf("slur", "augmentationDot"), names(listOf(arc, dot), 1))
    }
}
