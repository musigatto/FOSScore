package com.musigatto.fosscore.pdfscore

import kotlin.math.abs

/**
 * What a piano's sustain pedal does at [x], under one staff: pressed ([Kind.DOWN]), let go
 * ([Kind.UP]), or let go and pressed again at once ([Kind.CHANGE], the notch of a pedal line). A
 * mark [whileDown] only counts while the pedal is down: the end of a line that runs on from the
 * system before, which nothing on this system says was pressed.
 */
data class PedalMark(val staff: Int, val x: Double, val kind: Kind, val whileDown: Boolean = false) {
    enum class Kind { DOWN, UP, CHANGE }
}

/** The sustain pedal pressed ([down]) or let go at [x] of a measure of one staff, as played. */
data class Pedal(val x: Double, val down: Boolean)

/**
 * Reads the sustain pedal drawn under the staves: the "Ped." sign and the star that lets it go, or
 * a pedal line ("Ped." or a hook up at its start, a hook up at its end where the pedal is let go,
 * a notch up where it is let go and pressed again).
 */
object Pedals {
    /** Each system's pedal marks, by staff (the one right over them) and left to right. */
    fun read(page: PageDrawing, systems: List<StaffSystem>): List<List<PedalMark>> = systems.map { system ->
        system.staves.indices.flatMap { s -> under(page, system, s) }.sortedBy { it.x }
    }

    private fun under(page: PageDrawing, system: StaffSystem, s: Int): List<PedalMark> {
        val staff = system.staves[s]
        val space = staff.space
        val next = system.staves.getOrNull(s + 1)?.top
        val top = staff.bottom + BAND_FROM * space
        val bottom = minOf(staff.bottom + BAND_TO * space, next?.let { it - space } ?: Double.MAX_VALUE)
        val inBand = { y: Double -> y in top..bottom }
        val across = { x: Double -> x >= staff.left - space && x <= staff.right + space }
        // a mark at the staff's end belongs to its last measure
        val last = staff.right - 0.01
        fun mark(x: Double, kind: PedalMark.Kind, whileDown: Boolean = false) = PedalMark(s, minOf(x, last), kind, whileDown)

        val signs = page.glyphs.filter { inBand(it.box.centerY) && across(it.box.left) }
        val peds = signs.filter { it.name == PED }
        val marks = peds.map { mark(it.box.left, PedalMark.Kind.DOWN) } +
            signs.filter { it.name == UP }.map { mark(it.box.left, PedalMark.Kind.UP) }

        // a pedal line is a keyboard's, under the lower staff of its brace: under another staff, a
        // line hooked at both ends is a tuplet's bracket (Lucie, under the voice)
        if (system.braces.none { it.last == s && it.first < s }) return marks
        // a thin line: a beam drawn as a stroke is thick, and its stems rise from its ends like
        // hooks (Lettre à France, LilyPond printed without fonts: a pedal on every beat of measure 4)
        val level = page.lines.filter { it.isHorizontal && it.length >= space && it.width <= THIN * space && inBand(it.y1) && across(minOf(it.x1, it.x2)) }
        val upright = page.lines.filter { it.isVertical && it.length in HOOK_MIN * space..HOOK_MAX * space && across(it.x1) }
        val slanted = page.lines.filter { !it.isVertical && !it.isHorizontal && it.length <= HOOK_MAX * space && across(minOf(it.x1, it.x2)) }
        val lines = chains(level, slanted, space).flatMap { (left, right, y) ->
            // a hook goes up from the line's end: its bottom on the line
            fun hookAt(x: Double) = upright.any { abs(it.x1 - x) <= NEAR * space && abs(maxOf(it.y1, it.y2) - y) <= NEAR * space }
            val afterSign = peds.any { it.box.right in left - SIGN_GAP * space..left + NEAR * space && y in it.box.top - space..it.box.bottom + space }
            val opening = hookAt(left)
            val closing = hookAt(right)
            // a line with a hook at both ends, or after the sign, is the pedal's; one that comes
            // from the system before (neither) only says where a pedal pressed there is let go
            val whileDown = !afterSign && !opening
            if (whileDown && left > staff.left + RUN_ON * space) return@flatMap emptyList()
            if (opening && !closing && !afterSign) return@flatMap emptyList()
            // the notches: two short slanted lines meeting over the line, one end of each on it
            val notches = slanted.mapNotNull { line ->
                val (low, high) = if (line.y1 > line.y2) (line.x1 to line.y1) to (line.x2 to line.y2) else (line.x2 to line.y2) to (line.x1 to line.y1)
                high.first.takeIf { abs(low.second - y) <= NEAR * space && low.first in left..right && y - high.second >= HOOK_MIN * space }
            }.sorted().fold(mutableListOf<Double>()) { peaks, x -> peaks.apply { if (isEmpty() || x - last() > NEAR * space) add(x) } }
            listOfNotNull(
                mark(left, PedalMark.Kind.DOWN).takeIf { opening && !afterSign },
                // the hook ends what the line covers: on a barline, the measure before it
                mark(right - NEAR * space, PedalMark.Kind.UP, whileDown).takeIf { closing },
            ) + notches.map { mark(it, PedalMark.Kind.CHANGE, whileDown) }
        }
        return marks + lines
    }

    /**
     * The level lines joined end to end (a line broken by nothing, or by a notch: a [slanted] line
     * going up from where it breaks): from, to, and their height.
     */
    private fun chains(lines: List<DrawnLine>, slanted: List<DrawnLine>, space: Double): List<Triple<Double, Double, Double>> {
        val chains = mutableListOf<Triple<Double, Double, Double>>()
        fun notchFrom(x: Double, y: Double) = slanted.any { line ->
            val (lowX, lowY) = if (line.y1 > line.y2) line.x1 to line.y1 else line.x2 to line.y2
            abs(lowX - x) <= NEAR * space && abs(lowY - y) <= NEAR * space
        }
        for (line in lines.sortedBy { minOf(it.x1, it.x2) }) {
            val from = minOf(line.x1, line.x2)
            val to = maxOf(line.x1, line.x2)
            val joined = chains.indexOfLast { (_, right, y) ->
                abs(y - line.y1) <= NEAR * space && from >= right - space &&
                    (from - right <= NEAR * space || from - right <= HOOK_MAX * space && notchFrom(right, y) && notchFrom(from, y))
            }
            if (joined >= 0) chains[joined] = chains[joined].let { Triple(it.first, maxOf(it.second, to), it.third) } else chains += Triple(from, to, line.y1)
        }
        return chains
    }

    /**
     * The pedal as played on each staff of the score ([places] says which staff of the score each
     * staff of a system is), system after system ([marks] as [read] gives them): a pedal pressed
     * stays down over the systems until it is let go. A "Ped." while it is down is a new press
     * (let go and pressed again), unless it opens its system: it then only says it is still down
     * (MuseScore writes "(Ped.)" there).
     */
    fun played(marks: List<List<PedalMark>>, places: List<List<Int>>): List<Map<Int, List<Pedal>>> {
        val down = mutableSetOf<Int>()
        return marks.zip(places).map { (system, place) ->
            val seen = mutableSetOf<Int>()
            val out = mutableMapOf<Int, MutableList<Pedal>>()
            for (mark in system) {
                val n = place.getOrNull(mark.staff) ?: continue
                val first = seen.add(n)
                val list = out.getOrPut(mark.staff) { mutableListOf() }
                val isDown = n in down
                when (mark.kind) {
                    PedalMark.Kind.DOWN -> when {
                        !isDown -> list += Pedal(mark.x, true)
                        !first -> list += listOf(Pedal(mark.x, false), Pedal(mark.x, true))
                    }
                    PedalMark.Kind.UP -> if (isDown) list += Pedal(mark.x, false)
                    PedalMark.Kind.CHANGE -> when {
                        isDown -> list += listOf(Pedal(mark.x, false), Pedal(mark.x, true))
                        !mark.whileDown -> list += Pedal(mark.x, true)
                    }
                }
                list.lastOrNull()?.let { if (it.down) down += n else down -= n }
            }
            out
        }
    }

    private const val PED = "keyboardPedalPed"
    private const val UP = "keyboardPedalUp"

    /** Where the pedal is written under its staff, in spaces under its bottom line. */
    private const val BAND_FROM = 0.5
    private const val BAND_TO = 8.0

    /** A pedal line's hooks and notches are this many spaces high. */
    private const val HOOK_MIN = 0.5
    private const val HOOK_MAX = 3.0

    /** The thickest pedal line, in spaces (Pas de boogie woogie's: 0.16; a beam's: about 0.5). */
    private const val THIN = 0.3

    /** How near (in spaces) the ends of a hook and its line meet. */
    private const val NEAR = 0.3

    /** How far right of the "Ped." sign (in spaces) its line may start. */
    private const val SIGN_GAP = 2.0

    /** How far from its system's start (in spaces) a line running on from the system before starts. */
    private const val RUN_ON = 15.0
}
