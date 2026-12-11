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

    private val _area = MutableStateFlow<RoadArea?>(null)
    val area: StateFlow<RoadArea?> = _area.asStateFlow()

    private val _status = MutableStateFlow(RoadDataStatus.IDLE)
    val status: StateFlow<RoadDataStatus> = _status.asStateFlow()

    private val mutex = Mutex()
    private var lastAttemptMs = 0L
    private var lastFailed = false

    /** Fetch a new area if we're outside or near the edge of the current one. Throttled. */
    suspend fun ensureArea(lat: Double, lon: Double) {
        if (mutex.isLocked) return
        mutex.withLock {
            val current = _area.value
            val needed = current == null || !current.bbox.contains(lat, lon) ||
                current.bbox.nearEdge(lat, lon, marginDeg = 0.004)
            if (!needed) return
            val now = System.currentTimeMillis()
            val minGap = if (lastFailed) 60_000L else 15_000L
            if (now - lastAttemptMs < minGap) return
            lastAttemptMs = now
            _status.value = RoadDataStatus.LOADING
            try {
                _area.value = client.fetch(BBox.around(lat, lon))
                _status.value = RoadDataStatus.READY
                lastFailed = false
            } catch (e: Exception) {
                lastFailed = true
                _status.value = RoadDataStatus.ERROR
            }
        }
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
