package io.github.jonathanlongden.limitwatch

import io.github.jonathanlongden.limitwatch.core.SignConfirm
import io.github.jonathanlongden.limitwatch.core.SignLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class SignLogicTest {
    private val white = 0xFFF2F2F2.toInt()
    private val red = 0xFFD7191F.toInt()
    private val grass = 0xFF3F6B33.toInt()

    /** A picture with a sign of diameter [d] centred at ([cx],[cy]); ring optional. */
    private fun picture(w: Int, h: Int, cx: Int, cy: Int, d: Int, ring: Boolean): IntArray {
        val px = IntArray(w * h) { grass }
        val r = d / 2.0
        for (y in 0 until h) for (x in 0 until w) {
            val dist = hypot((x - cx).toDouble(), (y - cy).toDouble())
            if (dist <= r) px[y * w + x] = if (ring && dist >= r * 0.8) red else white
        }
        return px
    }

    private fun digitBox(cx: Int, cy: Int, d: Int): IntArray {
        val dh = (d * 0.36).toInt(); val dw = (d * 0.5).toInt()
        return intArrayOf(cx - dw / 2, cy - dh / 2, cx + dw / 2, cy + dh / 2)
    }

    @Test fun ringFoundAroundSign() {
        for (d in listOf(60, 120, 220)) {
            val px = picture(640, 360, 320, 180, d, ring = true)
            val (l, t, r, b) = digitBox(320, 180, d).toList()
            val s = SignLogic.ringScore(px, 640, 360, l, t, r, b)
            assertTrue("diameter $d gave $s", s >= 0.9)
        }
    }

    @Test fun noRingNoSign() {
        val px = picture(640, 360, 320, 180, 120, ring = false)
        val (l, t, r, b) = digitBox(320, 180, 120).toList()
        assertTrue(SignLogic.ringScore(px, 640, 360, l, t, r, b) < SignLogic.RING_NEEDED)
    }

    @Test fun signHalfOffThePictureIgnored() {
        val px = picture(640, 360, 630, 180, 120, ring = true)
        val (l, t, r, b) = digitBox(630, 180, 120).toList()
        assertEquals(0.0, SignLogic.ringScore(px, 640, 360, l, t, r, b), 0.0)
    }

    @Test fun parsesLimits() {
        assertEquals(30, SignLogic.parse("30"))
        assertEquals(30, SignLogic.parse("3O"))
        assertEquals(50, SignLogic.parse(" 50 "))
        assertNull(SignLogic.parse("35"))
        assertNull(SignLogic.parse("300"))
        assertNull(SignLogic.parse("A30"))
    }

    @Test fun needsTwoMatchingReads() {
        val c = SignConfirm()
        assertNull(c.add(30, 0))
        assertEquals(30, c.add(30, 400))
        assertNull(c.add(30, 800))            // same sign still in view: not repeated
        assertNull(c.add(40, 5000))
        assertEquals(40, c.add(40, 5300))
    }

    @Test fun oneOffMisreadIgnored() {
        val c = SignConfirm()
        assertNull(c.add(80 - 30, 0))
        assertNull(c.add(30, 5000))           // the earlier 50 is too old to back it up
    }
}
