package com.gobshite.satnav.roaddata

data class OsmRoad(
    val id: Long,
    val highway: String,
    val name: String?,
    val ref: String?,
    val limit: SpeedLimit,
    val points: List<LatLon>,
) {
    val displayName: String
        get() = listOfNotNull(ref, name).joinToString(" · ").ifBlank { highway.replace('_', ' ') }
}

/** Speed camera from OpenStreetMap community data (highway=speed_camera). */
data class SpeedCamera(
    val id: Long,
    val lat: Double,
    val lon: Double,
    val maxspeedMph: Int?,
    val directionDeg: Double?,
)

data class BBox(val south: Double, val west: Double, val north: Double, val east: Double) {
    fun contains(lat: Double, lon: Double) = lat in south..north && lon in west..east

    /** True when the point is inside but within [marginDeg] of an edge. */
    fun nearEdge(lat: Double, lon: Double, marginDeg: Double): Boolean =
        lat - south < marginDeg || north - lat < marginDeg ||
            lon - west < marginDeg * 1.6 || east - lon < marginDeg * 1.6

    fun overpass(): String = "$south,$west,$north,$east"

    companion object {
        /** Roughly 1.3 km each way at UK latitudes. */
        fun around(lat: Double, lon: Double, halfLat: Double = 0.012, halfLon: Double = 0.02) =
            BBox(lat - halfLat, lon - halfLon, lat + halfLat, lon + halfLon)
    }
}

/** Average speed check from OpenStreetMap (type=enforcement, enforcement=average_speed). */
data class AverageSpeedZone(
    val id: Long,
    val starts: List<LatLon>,
    val ends: List<LatLon>,
    val limitMph: Int?,
)

data class RoadArea(
    val bbox: BBox,
    val roads: List<OsmRoad>,
    val cameras: List<SpeedCamera>,
    val fetchedAtMs: Long,
    val zones: List<AverageSpeedZone> = emptyList(),
)

data class RoadMatch(val road: OsmRoad, val distanceM: Double)

data class CameraAhead(val camera: SpeedCamera, val distanceM: Double)
