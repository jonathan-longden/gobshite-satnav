package com.gobshite.satnav.roaddata

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Fetches roads (with speed-limit tags) and speed cameras for an area from the
 * OpenStreetMap Overpass API.
 *
 * NOTE: public Overpass instances are fair-use services. This is fine for development
 * and a small number of users; before a public Play launch this endpoint must point
 * at our own Overpass server or be replaced by on-device data (see docs/STATUS.md).
 */
class OverpassClient(
    private val endpoint: String = DEFAULT_ENDPOINT,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build(),
) {
    suspend fun fetch(bbox: BBox): RoadArea = withContext(Dispatchers.IO) {
        val b = bbox.overpass()
        val query = """
            [out:json][timeout:30];
            (
              way["highway"~"^(motorway|motorway_link|trunk|trunk_link|primary|primary_link|secondary|secondary_link|tertiary|tertiary_link|unclassified|residential|living_street)${'$'}"]($b);
              node["highway"="speed_camera"]($b);
              relation["type"="enforcement"]["enforcement"="average_speed"]($b);
            );
            out body geom;
        """.trimIndent()

        val request = Request.Builder()
            .url(endpoint)
            .header("User-Agent", USER_AGENT)
            .post(FormBody.Builder().add("data", query).build())
            .build()

        http.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Overpass HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw IOException("Empty Overpass response")
            parse(bbox, body)
        }
    }

    private fun parse(bbox: BBox, json: String): RoadArea {
        val elements = JSONObject(json).optJSONArray("elements")
        val roads = ArrayList<OsmRoad>()
        val cameras = ArrayList<SpeedCamera>()
        val zones = ArrayList<AverageSpeedZone>()
        if (elements != null) {
            for (i in 0 until elements.length()) {
                val el = elements.getJSONObject(i)
                val tagsObj = el.optJSONObject("tags") ?: continue
                val tags = HashMap<String, String>()
                tagsObj.keys().forEach { k -> tags[k] = tagsObj.optString(k) }

                when (el.optString("type")) {
                    "way" -> {
                        val geom = el.optJSONArray("geometry") ?: continue
                        val pts = ArrayList<LatLon>(geom.length())
                        for (j in 0 until geom.length()) {
                            val g = geom.getJSONObject(j)
                            pts += LatLon(g.getDouble("lat"), g.getDouble("lon"))
                        }
                        if (pts.size < 2) continue
                        roads += OsmRoad(
                            id = el.getLong("id"),
                            highway = tags["highway"] ?: "road",
                            name = tags["name"],
                            ref = tags["ref"],
                            limit = SpeedLimitParser.parse(tags),
                            points = pts,
                        )
                    }
                    "relation" -> {
                        val members = el.optJSONArray("members") ?: continue
                        val starts = ArrayList<LatLon>(); val ends = ArrayList<LatLon>()
                        for (j in 0 until members.length()) {
                            val m = members.getJSONObject(j)
                            val role = m.optString("role")
                            fun pts(): List<LatLon> = when {
                                m.has("lat") -> listOf(LatLon(m.getDouble("lat"), m.getDouble("lon")))
                                m.has("geometry") -> m.getJSONArray("geometry").let { g ->
                                    (0 until g.length()).mapNotNull { k -> g.optJSONObject(k)?.let { LatLon(it.getDouble("lat"), it.getDouble("lon")) } }
                                }
                                else -> emptyList()
                            }
                            when (role) { "from" -> starts += pts(); "to" -> ends += pts() }
                        }
                        if (starts.isEmpty() || ends.isEmpty()) continue
                        val lim = SpeedLimitParser.parse(mapOf("maxspeed" to (tags["maxspeed"] ?: "")))
                        zones += AverageSpeedZone(el.getLong("id"), starts, ends, (lim as? SpeedLimit.Verified)?.mph)
                    }
                    "node" -> {
                        val camLimit = SpeedLimitParser.parse(mapOf("maxspeed" to (tags["maxspeed"] ?: "")))
                        cameras += SpeedCamera(
                            id = el.getLong("id"),
                            lat = el.getDouble("lat"),
                            lon = el.getDouble("lon"),
                            maxspeedMph = (camLimit as? SpeedLimit.Verified)?.mph,
                            directionDeg = tags["direction"]?.toDoubleOrNull(),
                        )
                    }
                }
            }
        }
        return RoadArea(bbox, roads, cameras, System.currentTimeMillis(), zones)
    }

    companion object {
        const val DEFAULT_ENDPOINT = "https://overpass-api.de/api/interpreter"
        const val USER_AGENT = "MouthyMaps/0.8 (Android; development build)"
    }
}
