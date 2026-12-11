package com.gobshite.satnav.routing

import com.gobshite.satnav.roaddata.LatLon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class RoutingException(message: String) : IOException(message)

/**
 * Car routing via a Valhalla server.
 *
 * DEFAULT is the FOSSGIS public demo server: max 1 request/second, no availability
 * guarantee, for testing only. Production must point [endpoint] at our own Valhalla.
 */
class ValhallaClient(
    private val endpoint: String = DEFAULT_ENDPOINT,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
) {
    private val throttle = Mutex()
    private var lastRequestMs = 0L
    private var useLanguage = true

    suspend fun route(
        from: LatLon,
        headingDeg: Double?,
        to: LatLon,
        avoidMotorways: Boolean,
        avoidTolls: Boolean,
        alternates: Int,
    ): List<Route> = withContext(Dispatchers.IO) {
        throttle.withLock {
            val wait = 1_100L - (System.currentTimeMillis() - lastRequestMs)
            if (wait > 0) delay(wait)
            lastRequestMs = System.currentTimeMillis()
            try {
                request(from, headingDeg, to, avoidMotorways, avoidTolls, alternates)
            } catch (e: RoutingException) {
                // Some servers don't ship the en-GB narrative; retry once with the default language.
                if (useLanguage && e.message?.contains("language", ignoreCase = true) == true) {
                    useLanguage = false
                    delay(1_100L)
                    lastRequestMs = System.currentTimeMillis()
                    request(from, headingDeg, to, avoidMotorways, avoidTolls, alternates)
                } else throw e
            }
        }
    }

    private fun request(
        from: LatLon, headingDeg: Double?, to: LatLon,
        avoidMotorways: Boolean, avoidTolls: Boolean, alternates: Int,
    ): List<Route> {
        val start = JSONObject().put("lat", from.lat).put("lon", from.lon)
        if (headingDeg != null) start.put("heading", headingDeg.toInt()).put("heading_tolerance", 60)
        val body = JSONObject()
            .put("locations", JSONArray().put(start).put(JSONObject().put("lat", to.lat).put("lon", to.lon)))
            .put("costing", "auto")
            .put(
                "costing_options", JSONObject().put(
                    "auto", JSONObject()
                        .put("use_highways", if (avoidMotorways) 0.0 else 1.0)
                        .put("use_tolls", if (avoidTolls) 0.0 else 0.5)
                )
            )
            .put("units", "miles")
            .put("alternates", alternates)
            .put(
                "directions_options",
                JSONObject().put("units", "miles").apply { if (useLanguage) put("language", "en-GB") }
            )

        val req = Request.Builder()
            .url("$endpoint/route")
            .header("User-Agent", USER_AGENT)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = runCatching { JSONObject(text).optString("error") }.getOrNull().orEmpty()
                throw RoutingException(if (msg.isNotBlank()) msg else "Routing failed (HTTP ${resp.code})")
            }
            val json = JSONObject(text)
            val routes = ArrayList<Route>()
            json.optJSONObject("trip")?.let { routes += parseTrip(it) }
            json.optJSONArray("alternates")?.let { arr ->
                for (i in 0 until arr.length()) arr.getJSONObject(i).optJSONObject("trip")?.let { routes += parseTrip(it) }
            }
            if (routes.isEmpty()) throw RoutingException("No route found")
            return routes
        }
    }

    private fun parseTrip(trip: JSONObject): Route {
        val legs = trip.getJSONArray("legs")
        val leg = legs.getJSONObject(0)
        val points = Polyline6.decode(leg.getString("shape"))
        val mans = leg.getJSONArray("maneuvers")
        val maneuvers = ArrayList<Maneuver>(mans.length())
        for (i in 0 until mans.length()) {
            val m = mans.getJSONObject(i)
            val names = ArrayList<String>()
            m.optJSONArray("street_names")?.let { a -> for (j in 0 until a.length()) names += a.getString(j) }
            maneuvers += Maneuver(
                type = m.optInt("type"),
                instruction = m.optString("instruction"),
                alertInstruction = m.optString("verbal_transition_alert_instruction").ifBlank { null },
                preInstruction = m.optString("verbal_pre_transition_instruction").ifBlank { null },
                streetNames = names,
                lengthM = m.optDouble("length", 0.0) * 1609.344,
                timeS = m.optDouble("time", 0.0),
                beginIndex = m.optInt("begin_shape_index"),
            )
        }
        val summary = trip.getJSONObject("summary")
        return Route(
            points = points,
            maneuvers = maneuvers,
            distanceM = summary.optDouble("length", 0.0) * 1609.344,
            durationS = summary.optDouble("time", 0.0),
            hasToll = summary.optBoolean("has_toll", false),
            hasMotorway = summary.optBoolean("has_highway", false),
        )
    }

    companion object {
        const val DEFAULT_ENDPOINT = "https://valhalla1.openstreetmap.de"
        const val USER_AGENT = "GobshiteSatNav/0.4 (Android; development build)"
    }
}
