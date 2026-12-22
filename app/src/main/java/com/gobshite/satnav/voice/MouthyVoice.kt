package com.gobshite.satnav.voice

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Mouthy's own voices. Kokoro describes each voice as a table of numbers, so mixing the
 * tables of real British voices gives brand-new voices that belong to nobody else.
 * They're written into three slots of voices.bin that the app never uses (51–53).
 */
object MouthyVoice {
    private const val VERSION = "mouthy-blend-1"
    private const val ROWS = 510 * 256
    private val blends = mapOf(
        51 to mapOf(27 to 0.5f, 26 to 0.5f),              // Gruff: Lewis + George
        52 to mapOf(25 to 0.6f, 27 to 0.4f),              // Smooth: Fable + Lewis
        53 to mapOf(26 to 0.45f, 24 to 0.35f, 27 to 0.2f) // Rough: George + Daniel + Lewis
    )

    fun ensure(voices: File) {
        val marker = File(voices.parentFile, VERSION)
        if (marker.exists() || !voices.exists() || voices.length() < 54L * ROWS * 4) return
        RandomAccessFile(voices, "rw").use { f ->
            fun read(slot: Int): FloatArray {
                val b = ByteArray(ROWS * 4); f.seek(slot.toLong() * ROWS * 4); f.readFully(b)
                return FloatArray(ROWS).also { ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }
            }
            for ((slot, mix) in blends) {
                val out = FloatArray(ROWS)
                for ((src, w) in mix) { val v = read(src); for (i in 0 until ROWS) out[i] += v[i] * w }
                val bb = ByteBuffer.allocate(ROWS * 4).order(ByteOrder.LITTLE_ENDIAN)
                bb.asFloatBuffer().put(out)
                f.seek(slot.toLong() * ROWS * 4); f.write(bb.array())
            }
        }
        marker.writeText("ok")
    }
}
