package com.gobshite.satnav.roaddata

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class RoadDataStatus { IDLE, LOADING, READY, ERROR }

/**
 * Keeps OSM road data for the area around the driver and matches the driver to a road.
 */
class RoadDataRepository(private val client: OverpassClient = OverpassClient()) {

    /** Most recent areas, newest first. Kept so we don't re-download where we've just been. */
    private val areas = ArrayDeque<RoadArea>()

    private val _area = MutableStateFlow<RoadArea?>(null)
    /** Merged view of all cached areas. */
    val area: StateFlow<RoadArea?> = _area.asStateFlow()

    private val _status = MutableStateFlow(RoadDataStatus.IDLE)
    val status: StateFlow<RoadDataStatus> = _status.asStateFlow()

    private val mutex = Mutex()
    private var lastAttemptMs = 0L
    private var lastFailed = false

    /**
     * Fetch a new (small) area if we're not comfortably inside one we already have.
     * The area is centred ~400 m ahead of the driver so data arrives before we need it.
     */
    suspend fun ensureArea(lat: Double, lon: Double, headingDeg: Double? = null, speedMs: Double = 0.0) {
        if (mutex.isLocked) return
        mutex.withLock {
            val covered = areas.any { it.bbox.contains(lat, lon) && !it.bbox.nearEdge(lat, lon, marginDeg = 0.0015) }
            if (covered) return
            val now = System.currentTimeMillis()
            val minGap = if (lastFailed) 30_000L else 5_000L
            if (now - lastAttemptMs < minGap) return
            lastAttemptMs = now
            _status.value = RoadDataStatus.LOADING

            var cLat = lat
            var cLon = lon
            if (headingDeg != null && speedMs > 4.0) {
                val ahead = 400.0
                val rad = Math.toRadians(headingDeg)
                cLat += (ahead * kotlin.math.cos(rad)) / 111_320.0
                cLon += (ahead * kotlin.math.sin(rad)) / (111_320.0 * kotlin.math.cos(Math.toRadians(lat)))
            }
            try {
                // ~1.3 km x 1.2 km — small enough for the public server to answer quickly.
                val fetched = client.fetch(BBox.around(cLat, cLon, halfLat = 0.006, halfLon = 0.009))
                areas.addFirst(fetched)
                while (areas.size > 6) areas.removeLast()
                publish()
                _status.value = RoadDataStatus.READY
                lastFailed = false
            } catch (e: Exception) {
                lastFailed = true
                _status.value = RoadDataStatus.ERROR
            }
        }
    }

    private fun publish() {
        val roads = LinkedHashMap<Long, OsmRoad>()
        val cams = LinkedHashMap<Long, SpeedCamera>()
        val zones = LinkedHashMap<Long, AverageSpeedZone>()
        areas.forEach { a ->
            a.roads.forEach { roads.putIfAbsent(it.id, it) }; a.cameras.forEach { cams.putIfAbsent(it.id, it) }
            a.zones.forEach { zones.putIfAbsent(it.id, it) }
        }
        val newest = areas.first()
        _area.value = RoadArea(newest.bbox, roads.values.toList(), cams.values.toList(), newest.fetchedAtMs, zones.values.toList())
    }

    /**
     * Find the road the driver is most likely on. Returns null (= unknown) when nothing is
     * close enough or GPS is too poor to be sure.
     */
    fun matchRoad(
        lat: Double,
        lon: Double,
        headingDeg: Double?,
        speedMs: Double,
        accuracyM: Double,
        previousRoadId: Long?,
    ): RoadMatch? {
        val area = _area.value ?: return null
        if (accuracyM > 40.0) return null
        val p = LatLon(lat, lon)
        val maxDist = 20.0 + accuracyM.coerceAtMost(20.0)
        val useHeading = headingDeg != null && speedMs > 3.0

        var best: OsmRoad? = null
        var bestScore = Double.MAX_VALUE
        var bestDist = 0.0
        var prevScore = Double.MAX_VALUE
        var prevDist = 0.0
        var prevRoad: OsmRoad? = null

        for (road in area.roads) {
            var roadBest = Double.MAX_VALUE
            var roadDist = 0.0
            for (i in 0 until road.points.size - 1) {
                val (d, segBearing) = Geo.pointToSegment(p, road.points[i], road.points[i + 1])
                if (d > maxDist) continue
                var score = d
                if (useHeading) {
                    // Roads are two-way unless proven otherwise, so compare modulo 180.
                    val diff = Geo.angleDiff(headingDeg!!, segBearing)
                    val axial = if (diff > 90) 180 - diff else diff
                    score += axial / 90.0 * 18.0
                }
                if (score < roadBest) {
                    roadBest = score
                    roadDist = d
                }
            }
            if (roadBest < bestScore) {
                bestScore = roadBest
                best = road
                bestDist = roadDist
            }
            if (road.id == previousRoadId) {
                prevScore = roadBest
                prevDist = roadDist
                prevRoad = road
            }
        }
        // Hysteresis: stick with the previous road unless the new one is clearly better.
        if (prevRoad != null && prevScore != Double.MAX_VALUE && prevScore - bestScore < 6.0) {
            return RoadMatch(prevRoad, prevDist)
        }
        return best?.let { RoadMatch(it, bestDist) }
    }

    /** Nearest camera roughly in front of the driver, within [rangeM]. */
    fun cameraAhead(lat: Double, lon: Double, headingDeg: Double?, rangeM: Double = 800.0): CameraAhead? {
        val area = _area.value ?: return null
        if (headingDeg == null) return null
        var best: CameraAhead? = null
        for (cam in area.cameras) {
            val d = Geo.distanceM(lat, lon, cam.lat, cam.lon)
            if (d > rangeM || d < 15) continue
            val bearingToCam = Geo.bearingDeg(lat, lon, cam.lat, cam.lon)
            if (Geo.angleDiff(headingDeg, bearingToCam) > 35) continue
            // OSM "direction" tags on cameras are used inconsistently, so we don't filter on
            // them: better a warning for a camera on the other carriageway than a missed one.
            if (best == null || d < best.distanceM) best = CameraAhead(cam, d)
        }
        return best
    }
}
