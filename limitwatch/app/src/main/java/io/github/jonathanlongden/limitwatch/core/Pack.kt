package io.github.jonathanlongden.limitwatch.core

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import kotlin.math.floor

/** One road (an OpenStreetMap way). Coordinates are degrees × 1e6. */
class Road(
    val id: Long,
    /** Limit when travelling in the way's drawn direction, mph; 0 = unknown. */
    val limitForward: Int,
    /** Limit when travelling against the way's drawn direction, mph; 0 = unknown. */
    val limitBackward: Int,
    val flags: Int,
    val name: String,
    val ref: String,
    val lat: IntArray,
    val lon: IntArray,
    /** bit0/bit1: the forward/backward number is only a likely limit, not a recorded one. */
    val guess: Int = 0,
) {
    val impliedForward get() = flags and 1 != 0
    val impliedBackward get() = flags and 2 != 0
    val oneway get() = flags and 4 != 0
    /** oneway=-1: traffic flows against the drawn direction. */
    val onewayReversed get() = flags and 8 != 0
    val roadClass get() = ROAD_CLASSES.getOrElse(flags shr 4) { "other" }
    val size get() = lat.size

    /** The recorded limit, or 0. Likely (guessed) limits are never returned here, so they can't trigger warnings. */
    fun limit(forward: Boolean): Int {
        val g = if (forward) guess and 1 else guess and 2
        return if (g != 0) 0 else if (forward) limitForward else limitBackward
    }

    /** A likely limit for a road with nothing recorded (greyed on screen), or 0. */
    fun likely(forward: Boolean): Int {
        val g = if (forward) guess and 1 else guess and 2
        return if (g == 0) 0 else if (forward) limitForward else limitBackward
    }
    fun implied(forward: Boolean) = if (forward) impliedForward else impliedBackward

    /** Can a car drive along this road in the given direction? */
    fun allows(forward: Boolean) = !oneway || (forward != onewayReversed)

    /** "A60 Mansfield Road", "Mansfield Road", "A60" or "". */
    val label: String
        get() = when {
            ref.isNotEmpty() && name.isNotEmpty() -> "$ref $name"
            else -> ref.ifEmpty { name }
        }

    companion object {
        val ROAD_CLASSES = listOf(
            "motorway", "trunk", "primary", "secondary", "tertiary", "unclassified",
            "residential", "living_street", "service", "motorway_link", "trunk_link",
            "primary_link", "secondary_link", "tertiary_link", "road", "other",
        )
    }
}

class Camera(val lat: Int, val lon: Int, val limit: Int, /** degrees, -1 = unknown */ val direction: Int)

class Cell(val key: String, val roads: List<Road>, val cameras: List<Camera>)

/** The fixed grid the data packs are cut into (must match build_packs.py). */
object Grid {
    const val LAT0 = 49.8
    const val LON0 = -8.8
    const val DLAT = 0.5
    const val DLON = 0.75

    fun cellOf(lat: Double, lon: Double): Pair<Int, Int> =
        floor((lat - LAT0) / DLAT).toInt() to floor((lon - LON0) / DLON).toInt()

    fun key(row: Int, col: Int) = "${row}_$col"

    /** The cell containing the point, plus any neighbour within [marginDeg] of it. */
    fun cellsNear(lat: Double, lon: Double, marginDeg: Double = 0.05): Set<String> {
        val out = linkedSetOf<String>()
        for (dLat in listOf(0.0, -marginDeg, marginDeg)) for (dLon in listOf(0.0, -marginDeg * 1.6, marginDeg * 1.6)) {
            val (r, c) = cellOf(lat + dLat, lon + dLon)
            out += key(r, c)
        }
        return out
    }
}

object PackReader {
    fun readGzip(bytes: ByteArray, key: String): Cell = read(GZIPInputStream(ByteArrayInputStream(bytes)).readBytes(), key)

    fun read(data: ByteArray, key: String): Cell {
        val r = Reader(data)
        require(data.size >= 4 && data[0] == 'L'.code.toByte() && data[1] == 'W'.code.toByte() && data[2] == '1'.code.toByte()) { "Not a Limit Watch pack" }
        r.pos = 3
        val version = r.u8()
        require(version == 1 || version == 2) { "Unsupported pack version $version" }
        val strings = Array(r.varint().toInt()) { r.utf8(r.varint().toInt()) }
        fun str(i: Long) = if (i == 0L) "" else strings[(i - 1).toInt()]
        val n = r.varint().toInt()
        val roads = ArrayList<Road>(n)
        repeat(n) {
            val id = r.varint()
            val lf = r.u8(); val lb = r.u8(); val flags = r.u8()
            val guess = if (version >= 2) r.u8() else 0
            val name = str(r.varint()); val ref = str(r.varint())
            val pts = r.varint().toInt()
            val lat = IntArray(pts); val lon = IntArray(pts)
            var a = 0; var b = 0
            for (i in 0 until pts) {
                a += r.zig(); b += r.zig()
                lat[i] = a; lon[i] = b
            }
            roads += Road(id, lf, lb, flags, name, ref, lat, lon, guess)
        }
        val cams = ArrayList<Camera>()
        repeat(r.varint().toInt()) {
            val la = r.zig(); val lo = r.zig(); val lim = r.u8(); val dir = r.i16()
            cams += Camera(la, lo, lim, dir)
        }
        return Cell(key, roads, cams)
    }

    private class Reader(val d: ByteArray) {
        var pos = 0
        fun u8(): Int = d[pos++].toInt() and 0xFF
        fun i16(): Int { val v = (d[pos].toInt() and 0xFF) or (d[pos + 1].toInt() shl 8); pos += 2; return v.toShort().toInt() }
        fun varint(): Long {
            var result = 0L; var shift = 0
            while (true) {
                val b = u8()
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
            }
        }
        fun zig(): Int { val v = varint(); return ((v ushr 1) xor -(v and 1)).toInt() }
        fun utf8(len: Int): String { val s = String(d, pos, len, Charsets.UTF_8); pos += len; return s }
    }

    fun readStream(input: InputStream, key: String, gzip: Boolean = true): Cell {
        val bytes = input.readBytes()
        return if (gzip) readGzip(bytes, key) else read(bytes, key)
    }
}
