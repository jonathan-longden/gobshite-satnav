package com.gobshite.satnav.roaddata

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class LatLon(val lat: Double, val lon: Double)

/** Small geodesy helpers. Accurate enough for distances of a few km. */
object Geo {
    private const val EARTH_RADIUS_M = 6_371_000.0

    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_M * atan2(sqrt(a), sqrt(1 - a))
    }

    /** Initial bearing from point 1 to point 2, degrees 0..360. */
    fun bearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    /** Absolute difference between two bearings, 0..180. */
    fun angleDiff(a: Double, b: Double): Double {
        val d = ((a - b) % 360.0 + 540.0) % 360.0 - 180.0
        return abs(d)
    }

    /**
     * Distance in metres from a point to the segment A-B, plus the segment's bearing.
     * Uses a local flat projection centred on the point.
     */
    fun pointToSegment(p: LatLon, a: LatLon, b: LatLon): Pair<Double, Double> {
        val mPerDegLat = 111_320.0
        val mPerDegLon = 111_320.0 * cos(Math.toRadians(p.lat))
        val ax = (a.lon - p.lon) * mPerDegLon
        val ay = (a.lat - p.lat) * mPerDegLat
        val bx = (b.lon - p.lon) * mPerDegLon
        val by = (b.lat - p.lat) * mPerDegLat
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
        val cx = ax + t * dx
        val cy = ay + t * dy
        val dist = sqrt(cx * cx + cy * cy)
        val bearing = bearingDeg(a.lat, a.lon, b.lat, b.lon)
        return dist to bearing
    }

    /** Distance from point to segment A-B and the fraction t (0..1) along A-B of the closest point. */
    fun projectOnSegment(p: LatLon, a: LatLon, b: LatLon): Pair<Double, Double> {
        val mPerDegLat = 111_320.0
        val mPerDegLon = 111_320.0 * cos(Math.toRadians(p.lat))
        val ax = (a.lon - p.lon) * mPerDegLon
        val ay = (a.lat - p.lat) * mPerDegLat
        val bx = (b.lon - p.lon) * mPerDegLon
        val by = (b.lat - p.lat) * mPerDegLat
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
        val cx = ax + t * dx
        val cy = ay + t * dy
        return sqrt(cx * cx + cy * cy) to t
    }

    fun metresToYards(m: Double): Double = m * 1.0936133

    /** British sat-nav style distance: yards up to a quarter mile, then miles. */
    fun spokenDistance(m: Double): String {
        val miles = m / 1609.344
        return when {
            miles < 0.25 -> "${((metresToYards(m) / 50).roundToInt() * 50).coerceAtLeast(50)} yards"
            miles < 0.4 -> "a quarter of a mile"
            miles < 0.65 -> "half a mile"
            miles < 0.9 -> "three quarters of a mile"
            miles < 1.5 -> "1 mile"
            else -> "${miles.roundToInt()} miles"
        }
    }

    /** Short on-screen distance, e.g. "300 yd" or "2.4 mi". */
    fun shortDistance(m: Double): String {
        val miles = m / 1609.344
        return when {
            miles < 0.25 -> "${((metresToYards(m) / 10).roundToInt() * 10)} yd"
            miles < 10 -> String.format(java.util.Locale.UK, "%.1f mi", miles)
            else -> "${miles.roundToInt()} mi"
        }
    }
}
