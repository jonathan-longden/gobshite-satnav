package com.gobshite.satnav.routing

import com.gobshite.satnav.roaddata.Geo
import com.gobshite.satnav.roaddata.LatLon

data class Maneuver(
    val type: Int,
    val instruction: String,
    /** e.g. "Turn left onto Mansfield Road." — used with a distance prefix. */
    val alertInstruction: String?,
    /** e.g. "Turn left onto Mansfield Road." — said just before the manoeuvre. */
    val preInstruction: String?,
    val streetNames: List<String>,
    val lengthM: Double,
    val timeS: Double,
    val beginIndex: Int,
) {
    val isDestination: Boolean get() = type in 4..6

    /** Arrow glyph for the turn panel. */
    val arrow: String
        get() = when (type) {
            9, 18, 20, 23, 37 -> "↗"
            10, 2 -> "→"
            11 -> "↘"
            12, 13 -> "↶"
            14 -> "↙"
            15, 3 -> "←"
            16, 19, 21, 24, 38 -> "↖"
            26, 27 -> "⟳"
            4, 5, 6 -> "⚑"
            else -> "↑"
        }
}

class Route(
    val points: List<LatLon>,
    val maneuvers: List<Maneuver>,
    val distanceM: Double,
    val durationS: Double,
    val hasToll: Boolean,
    val hasMotorway: Boolean,
) {
    /** Cumulative distance in metres at each shape point. */
    val cumDist: DoubleArray = DoubleArray(points.size).also { arr ->
        for (i in 1 until points.size) {
            arr[i] = arr[i - 1] + Geo.distanceM(points[i - 1].lat, points[i - 1].lon, points[i].lat, points[i].lon)
        }
    }

    /** "via A52, M1" — the roads you spend longest on. */
    val viaLabel: String
        get() = maneuvers.filter { it.streetNames.isNotEmpty() }
            .sortedByDescending { it.lengthM }
            .flatMap { it.streetNames.take(1) }
            .distinct()
            .take(2)
            .joinToString(", ")
            .let { if (it.isBlank()) "" else "via $it" }
}

/** Decodes Valhalla's polyline6 encoding. */
object Polyline6 {
    fun decode(encoded: String): List<LatLon> {
        val out = ArrayList<LatLon>()
        var index = 0
        var lat = 0L
        var lon = 0L
        while (index < encoded.length) {
            var result = 0L
            var shift = 0
            var b: Int
            do {
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f).toLong() shl shift)
                shift += 5
            } while (b >= 0x20)
            lat += if (result and 1L != 0L) (result shr 1).inv() else (result shr 1)
            result = 0L
            shift = 0
            do {
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f).toLong() shl shift)
                shift += 5
            } while (b >= 0x20)
            lon += if (result and 1L != 0L) (result shr 1).inv() else (result shr 1)
            out += LatLon(lat / 1e6, lon / 1e6)
        }
        return out
    }
}
