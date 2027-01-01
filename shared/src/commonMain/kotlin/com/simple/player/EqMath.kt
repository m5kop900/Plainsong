package com.simple.player

import kotlin.math.ln
import kotlin.math.roundToInt

private val anchors = doubleArrayOf(60.0, 230.0, 910.0, 3600.0, 14000.0)

/** gain in decibels at the anchor frequencies */
val eqPresets: List<Pair<String, IntArray>> = listOf(
    "Flat" to intArrayOf(0, 0, 0, 0, 0),
    "Bass" to intArrayOf(6, 4, 0, 0, 0),
    "Treble" to intArrayOf(0, 0, 0, 4, 6),
    "Vocal" to intArrayOf(-2, 0, 4, 3, 0),
    "Rock" to intArrayOf(5, 2, -1, 3, 4),
    "Pop" to intArrayOf(-1, 2, 4, 2, -1),
    "Jazz" to intArrayOf(3, 1, -1, 2, 3),
    "Classical" to intArrayOf(4, 2, -1, 2, 3))

/** a preset spread over this phone's bands, in millibels within [min]..[max] */
fun presetLevels(gains: IntArray, frequencies: List<Int>, min: Int, max: Int): List<Int> = frequencies.map { hz ->
    val x = ln(hz.coerceAtLeast(1).toDouble())
    val points = anchors.map { ln(it) }
    val i = points.indexOfLast { it <= x }
    val db = if (i < 0) gains.first().toDouble() else if (i >= points.lastIndex) gains.last().toDouble()
    else gains[i] + (gains[i + 1] - gains[i]) * (x - points[i]) / (points[i + 1] - points[i])
    (db * 100).roundToInt().coerceIn(min, max)
}
