package io.github.jonathanlongden.limitwatch.core

import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The plain maths behind reading speed limit signs from the camera, kept free of Android so it
 * can be unit tested. The camera side finds numbers with on-device text recognition; this decides
 * whether a number is really on a UK speed limit sign (a red ring round it) and when a reading is
 * steady enough to trust.
 */
object SignLogic {
    private val LIMITS = setOf(10, 20, 30, 40, 50, 60, 70)

    /** "30", "3O", "30." → 30. Anything that isn't a UK limit → null. */
    fun parse(text: String): Int? {
        val t = text.trim().uppercase().replace('O', '0').replace('D', '0').replace('I', '1').replace('L', '1')
            .filter { it.isDigit() }
        if (t.length != 2 || text.trim().length > 3) return null
        return t.toIntOrNull()?.takeIf { it in LIMITS }
    }

    /** Is this ARGB pixel the red of a sign ring (also allowing for dull light and dusk)? */
    fun isRed(argb: Int): Boolean {
        val r = (argb shr 16) and 0xFF; val g = (argb shr 8) and 0xFF; val b = argb and 0xFF
        return r >= 80 && r > g * 1.6 && r > b * 1.4
    }

    /**
     * How much of a ring round the number is red, 0..1. The number's box is [l],[t],[r],[b] in an
     * image [w]×[h] of ARGB [px]. On UK signs the ring sits roughly one number-height out from the
     * centre, so we look along spokes between 0.7 and 1.7 number-heights.
     */
    fun ringScore(px: IntArray, w: Int, h: Int, l: Int, t: Int, r: Int, b: Int): Double {
        val cx = (l + r) / 2.0; val cy = (t + b) / 2.0
        val dh = (b - t).toDouble().coerceAtLeast(4.0)
        val spokes = 48
        var hits = 0; var inside = 0
        for (s in 0 until spokes) {
            val a = 2 * Math.PI * s / spokes
            val ca = cos(a); val sa = sin(a)
            var red = false; var anyIn = false
            var k = 0.7
            while (k <= 1.7) {
                val x = (cx + ca * dh * k).roundToInt(); val y = (cy + sa * dh * k).roundToInt()
                if (x in 0 until w && y in 0 until h) {
                    anyIn = true
                    if (isRed(px[y * w + x])) { red = true; break }
                }
                k += 0.05
            }
            if (anyIn) inside++
            if (red) hits++
        }
        // A sign half off the edge of the picture doesn't count.
        if (inside < spokes * 0.75) return 0.0
        return hits.toDouble() / spokes
    }

    const val RING_NEEDED = 0.6
}

/**
 * Only trusts a sign once it's been read the same twice in a short space of time,
 * and doesn't repeat the same sign over and over while it's in view.
 */
class SignConfirm(private val windowMs: Long = 3000, private val repeatMs: Long = 20_000) {
    private val recent = ArrayDeque<Pair<Int, Long>>()
    private var lastValue = -1
    private var lastAt = 0L

    /** Feed each reading; returns the limit when it's confirmed, else null. */
    fun add(limit: Int, atMs: Long): Int? {
        recent.addLast(limit to atMs)
        while (recent.isNotEmpty() && atMs - recent.first().second > windowMs) recent.removeFirst()
        val same = recent.count { it.first == limit }
        val others = recent.count { it.first != limit }
        if (same >= 2 && same > others) {
            if (limit == lastValue && atMs - lastAt < repeatMs) { lastAt = atMs; return null }
            lastValue = limit; lastAt = atMs
            return limit
        }
        return null
    }

    fun reset() { recent.clear(); lastValue = -1; lastAt = 0 }
}
