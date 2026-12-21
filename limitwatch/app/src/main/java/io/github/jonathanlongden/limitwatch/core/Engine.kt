package io.github.jonathanlongden.limitwatch.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sqrt

private const val E6 = 1e-6
private const val M_PER_DEG_LAT = 111_320.0

/** Small-area flat-earth maths; plenty accurate over a couple of kilometres. */
object Geo {
    fun mPerDegLon(latDeg: Double) = M_PER_DEG_LAT * cos(Math.toRadians(latDeg))

    fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dx = (lon2 - lon1) * mPerDegLon(lat1)
        val dy = (lat2 - lat1) * M_PER_DEG_LAT
        return (Math.toDegrees(atan2(dx, dy)) + 360.0) % 360.0
    }

    fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dx = (lon2 - lon1) * mPerDegLon(lat1)
        val dy = (lat2 - lat1) * M_PER_DEG_LAT
        return hypot(dx, dy)
    }

    /** Smallest angle between two bearings, 0..180. */
    fun angleDiff(a: Double, b: Double): Double { val d = abs(a - b) % 360.0; return if (d > 180) 360 - d else d }
}

private fun Road.la(i: Int) = lat[i] * E6
private fun Road.lo(i: Int) = lon[i] * E6
private fun Road.segLength(i: Int) = Geo.distance(la(i), lo(i), la(i + 1), lo(i + 1))
private fun Road.segBearing(i: Int, forward: Boolean) =
    if (forward) Geo.bearing(la(i), lo(i), la(i + 1), lo(i + 1)) else Geo.bearing(la(i + 1), lo(i + 1), la(i), lo(i))

/** Every road and camera currently loaded, bucketed for quick nearby searches. */
class RoadIndex {
    private val bucketLat = 0.002   // ≈ 220 m
    private val bucketLon = 0.003   // ≈ 200 m in the UK
    private val segs = HashMap<Long, MutableList<Long>>()     // bucket -> (roadSlot << 20 | segment)
    private val camBuckets = HashMap<Long, MutableList<Camera>>()
    private val roads = ArrayList<Road>()
    private val seen = HashSet<Long>()
    private val cells = HashSet<String>()

    val loadedCells: Set<String> get() = cells
    val roadCount get() = roads.size

    private fun bucket(lat: Double, lon: Double): Long {
        val a = floor(lat / bucketLat).toLong(); val b = floor(lon / bucketLon).toLong()
        return (a shl 32) xor (b and 0xFFFFFFFFL)
    }

    @Synchronized fun add(cell: Cell) {
        if (!cells.add(cell.key)) return
        for (road in cell.roads) {
            if (!seen.add(road.id)) continue
            val slot = roads.size.toLong()
            roads += road
            for (i in 0 until road.size - 1) {
                // Register the segment in every bucket its end points (and midpoint) touch.
                val keys = linkedSetOf(
                    bucket(road.la(i), road.lo(i)), bucket(road.la(i + 1), road.lo(i + 1)),
                    bucket((road.la(i) + road.la(i + 1)) / 2, (road.lo(i) + road.lo(i + 1)) / 2),
                )
                // Long segments (motorways) can skip buckets: add points every ~100 m.
                val len = road.segLength(i)
                if (len > 150) {
                    val steps = (len / 100).toInt()
                    for (s in 1 until steps) {
                        val t = s.toDouble() / steps
                        keys += bucket(road.la(i) + (road.la(i + 1) - road.la(i)) * t, road.lo(i) + (road.lo(i + 1) - road.lo(i)) * t)
                    }
                }
                for (k in keys) segs.getOrPut(k) { ArrayList() } += (slot shl 20) or i.toLong()
            }
        }
        for (c in cell.cameras) camBuckets.getOrPut(bucket(c.lat * E6, c.lon * E6)) { ArrayList() } += c
    }

    @Synchronized fun segmentsNear(lat: Double, lon: Double): List<Pair<Road, Int>> {
        val out = ArrayList<Pair<Road, Int>>()
        val seenSeg = HashSet<Long>()
        for (da in -1..1) for (db in -1..1) {
            val k = bucket(lat + da * bucketLat, lon + db * bucketLon)
            segs[k]?.forEach { v -> if (seenSeg.add(v)) out += roads[(v ushr 20).toInt()] to (v and 0xFFFFF).toInt() }
        }
        return out
    }

    @Synchronized fun camerasNear(lat: Double, lon: Double): List<Camera> {
        val out = ArrayList<Camera>()
        for (da in -1..1) for (db in -1..1) camBuckets[bucket(lat + da * bucketLat, lon + db * bucketLon)]?.let { out += it }
        return out
    }
}

/** Where we think the car is: a road, a segment on it, and which way along it we're going. */
data class Match(
    val road: Road,
    val segment: Int,
    /** 0..1 along the segment from point [segment] to [segment]+1. */
    val t: Double,
    val forward: Boolean,
    val distanceM: Double,
) {
    val limit get() = road.limit(forward)
    val implied get() = road.implied(forward)
}

data class Ahead(
    /** The next different, known limit ahead, or null if none found within the look-ahead. */
    val nextLimit: Int?,
    val nextLimitImplied: Boolean,
    val nextLimitDistanceM: Double?,
    val nextRoadLabel: String?,
    /** First fixed camera on the road ahead. */
    val cameraDistanceM: Double?,
    val cameraLimit: Int?,
    /** How far ahead we could follow the road (stops at junctions where we can't tell your way). */
    val followedM: Double,
)

class Matcher(private val index: RoadIndex) {
    private var last: Match? = null
    private var pending: Match? = null

    fun reset() { last = null; pending = null }

    /**
     * Match a GPS fix to the most likely road.
     * [bearing] is the GPS course over ground (null when unknown/stationary).
     */
    fun match(lat: Double, lon: Double, bearing: Double?, accuracyM: Double): Match? {
        val radius = (accuracyM * 1.5).coerceIn(20.0, 45.0)
        var best: Match? = null; var bestScore = Double.MAX_VALUE
        var keepScore = Double.MAX_VALUE; var keep: Match? = null
        val prev = last
        for ((road, i) in index.segmentsNear(lat, lon)) {
            val (d, t) = projection(road, i, lat, lon)
            if (d > radius) continue
            for (forward in booleanArrayOf(true, false)) {
                if (!road.allows(forward)) continue
                var score = d
                if (bearing != null) score += Geo.angleDiff(bearing, road.segBearing(i, forward)) / 90.0 * 20.0
                else {
                    // No heading (stopped): stay with the direction we had, else one entry per road.
                    val pf = prev?.takeIf { it.road.id == road.id }?.forward
                    if (pf != null) { if (forward != pf) continue } else if (!forward && road.allows(true)) continue
                }
                if (road.roadClass == "service") score += 8
                if (prev != null && prev.road.id == road.id && prev.forward == forward) score -= 6
                val m = Match(road, i, t, forward, d)
                if (score < bestScore) { bestScore = score; best = m }
                if (prev != null && prev.road.id == road.id && prev.forward == forward && score < keepScore) { keepScore = score; keep = m }
            }
        }
        // Hysteresis: only switch roads when the new one wins on two fixes in a row.
        val chosen = when {
            best == null -> null
            keep != null && best.road.id != keep.road.id && keepScore <= bestScore + 10 -> {
                if (pending?.road?.id == best.road.id) best.also { pending = null } else { pending = best; keep }
            }
            else -> { pending = null; best }
        }
        last = chosen
        return chosen
    }

    private fun projection(road: Road, i: Int, lat: Double, lon: Double): Pair<Double, Double> {
        val k = Geo.mPerDegLon(lat)
        val ax = road.lo(i) * k; val ay = road.la(i) * M_PER_DEG_LAT
        val bx = road.lo(i + 1) * k; val by = road.la(i + 1) * M_PER_DEG_LAT
        val px = lon * k; val py = lat * M_PER_DEG_LAT
        val dx = bx - ax; val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0)
        return hypot(px - (ax + t * dx), py - (ay + t * dy)) to t
    }
}

/** Follows the road ahead of a [Match] to find the next limit change and cameras. */
class LookAhead(private val index: RoadIndex) {

    fun ahead(m: Match, maxM: Double = 1600.0): Ahead {
        val current = m.limit
        var road = m.road; var forward = m.forward
        // Distance from the car to the end of its current segment.
        var dist = m.road.segLength(m.segment) * (if (forward) 1 - m.t else m.t)
        var seg = m.segment
        var camDist: Double? = null; var camLimit: Int? = null
        val visited = hashSetOf(road.id)
        var curLimit = current

        // Cameras on the rest of the current segment.
        checkCameras(road, seg, forward, startT = m.t, baseDist = -m.road.segLength(seg) * (if (forward) m.t else 1 - m.t))?.let { (d, l) ->
            if (d >= 0) { camDist = d; camLimit = l }
        }

        while (dist < maxM) {
            // Walk the remaining segments of this road.
            var next = if (forward) seg + 1 else seg - 1
            while (if (forward) next < road.size - 1 else next >= 0) {
                if (camDist == null) checkCameras(road, next, forward, null, dist)?.let { (d, l) -> camDist = d; camLimit = l }
                dist += road.segLength(next)
                if (dist >= maxM) return Ahead(null, false, null, null, camDist, camLimit, maxM)
                next = if (forward) next + 1 else next - 1
            }
            // At the end of the road: pick the obvious continuation, if there is one.
            val endIdx = if (forward) road.size - 1 else 0
            val eLat = road.la(endIdx); val eLon = road.lo(endIdx)
            val inBearing = road.segBearing(if (forward) road.size - 2 else 0, forward)
            val cont = continuation(road, eLat, eLon, inBearing, visited) ?: return Ahead(null, false, null, null, camDist, camLimit, dist)
            val (nRoad, k, nForward) = cont
            visited += nRoad.id
            val lim = nRoad.limit(nForward)
            if (lim != 0 && lim != curLimit) {
                return Ahead(lim, nRoad.implied(nForward), dist, nRoad.label.ifEmpty { null }, camDist, camLimit, dist)
            }
            if (lim != 0) curLimit = lim
            road = nRoad; forward = nForward
            // Start walking from the joining point k.
            seg = if (forward) k - 1 else k   // so that "next" begins at k (forward) or k-1 (backward)
            if (visited.size > 60) break
        }
        return Ahead(null, false, null, null, camDist, camLimit, dist.coerceAtMost(maxM))
    }

    private data class Cont(val road: Road, val vertex: Int, val forward: Boolean)

    private fun continuation(from: Road, lat: Double, lon: Double, inBearing: Double, visited: Set<Long>): Cont? {
        var best: Cont? = null; var bestScore = Double.MAX_VALUE
        for ((road, i) in index.segmentsNear(lat, lon)) {
            if (road.id in visited) continue
            for (k in intArrayOf(i, i + 1)) {
                if (Geo.distance(road.la(k), road.lo(k), lat, lon) > 3.0) continue
                for (fwd in booleanArrayOf(true, false)) {
                    if (fwd && k >= road.size - 1) continue
                    if (!fwd && k <= 0) continue
                    if (!road.allows(fwd)) continue
                    val out = road.segBearing(if (fwd) k else k - 1, fwd)
                    val turn = Geo.angleDiff(inBearing, out)
                    val sameRoad = (from.ref.isNotEmpty() && road.ref == from.ref) || (from.name.isNotEmpty() && road.name == from.name)
                    val allowed = if (sameRoad) turn < 70 else turn < 35
                    if (!allowed) continue
                    val score = turn - (if (sameRoad) 40 else 0) + (if (road.roadClass.endsWith("_link") && !from.roadClass.endsWith("_link")) 25 else 0)
                    if (score < bestScore) { bestScore = score; best = Cont(road, k, fwd) }
                }
            }
        }
        // If two very different roads both look plausible, we can't know which way you'll go.
        return best
    }

    /** First camera within 25 m of this segment, as (distance from car, limit). */
    private fun checkCameras(road: Road, i: Int, forward: Boolean, startT: Double?, baseDist: Double): Pair<Double, Int>? {
        val mLat = (road.la(i) + road.la(i + 1)) / 2; val mLon = (road.lo(i) + road.lo(i + 1)) / 2
        val cams = index.camerasNear(mLat, mLon)
        if (cams.isEmpty()) return null
        val segLen = road.segLength(i)
        val bearing = road.segBearing(i, forward)
        val sLat = if (forward) road.la(i) else road.la(i + 1); val sLon = if (forward) road.lo(i) else road.lo(i + 1)
        var best: Pair<Double, Int>? = null
        for (c in cams) {
            val cLat = c.lat * E6; val cLon = c.lon * E6
            val along = Geo.distance(sLat, sLon, cLat, cLon) * kotlin.math.cos(Math.toRadians(Geo.angleDiff(bearing, Geo.bearing(sLat, sLon, cLat, cLon))))
            if (along < 0 || along > segLen) continue
            val off = sqrt((Geo.distance(sLat, sLon, cLat, cLon).let { it * it } - along * along).coerceAtLeast(0.0))
            if (off > 25) continue
            if (c.direction >= 0 && Geo.angleDiff(c.direction.toDouble(), bearing) > 60 && Geo.angleDiff(c.direction.toDouble(), (bearing + 180) % 360) > 60) continue
            val d = baseDist + along
            if (startT != null && d < 0) continue
            if (best == null || d < best.first) best = d to c.limit
        }
        return best
    }
}

/** UK-style distance words: yards under ~half a mile, then miles. */
object Words {
    fun distance(m: Double): String {
        val yards = m * 1.09361
        return when {
            yards < 50 -> "now"
            yards < 880 -> "${(Math.round(yards / 50.0) * 50).toInt()} yards"
            m < 1200 -> "half a mile"
            else -> "%.1f miles".format(m / 1609.344)
        }
    }

    fun shortDistance(m: Double): String {
        val yards = m * 1.09361
        return when {
            yards < 880 -> "${(Math.round(yards / 10.0) * 10).toInt()} yd"
            else -> "%.1f mi".format(m / 1609.344)
        }
    }
}
