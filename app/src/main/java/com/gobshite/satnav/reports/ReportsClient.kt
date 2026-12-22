package com.gobshite.satnav.reports

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * What drivers can report. [spoken] is said to drivers heading towards it; [warnM] is how
 * far ahead they hear about it; [colour] is the banner/button colour (ARGB).
 */
enum class ReportKind(val key: String, val label: String, val icon: String, val spoken: String, val warnM: Double, val colour: Long) {
    POLICE("police", "Police", "🚓", "Police reported ahead.", 1_000.0, 0xFF00E5FF),
    MOBILE_CAMERA("mobile_camera", "Speed van", "📷", "Mobile speed camera reported ahead.", 1_000.0, 0xFFFFB300),
    ACCIDENT("accident", "Accident", "💥", "Accident reported ahead. Take care.", 1_500.0, 0xFFFF3B3B),
    TRAFFIC("traffic", "Traffic jam", "🚗", "Traffic jam reported ahead.", 2_000.0, 0xFFFF8A00),
    ROADWORKS("roadworks", "Roadworks", "🚧", "Roadworks reported ahead.", 1_000.0, 0xFFFF8A00),
    FLOOD("flood", "Flooding", "🌊", "Flooding reported ahead. Don't drive through deep water.", 1_500.0, 0xFF3D8BFF),
    BREAKDOWN("breakdown", "Broken down car", "🛑", "Broken down vehicle reported ahead.", 1_000.0, 0xFFFFB300),
    DEBRIS("debris", "Object in road", "📦", "Object in the road reported ahead.", 800.0, 0xFFFFB300),
    POTHOLE("pothole", "Pothole", "🕳️", "Pothole reported ahead.", 400.0, 0xFFB07CFF),
    ICE("ice", "Ice", "🧊", "Ice reported ahead. Gently does it.", 1_000.0, 0xFF9BE7FF),
    ANIMAL("animal", "Animal on road", "🦌", "Animal on the road reported ahead.", 800.0, 0xFF7CFF6B),
}

data class RoadReport(val id: Long, val kind: ReportKind, val lat: Double, val lon: Double, val heading: Double?, val createdMs: Long)

/**
 * Police and mobile speed-camera sightings shared between Mouthy Maps drivers (Supabase).
 * Reports vanish after 90 minutes. No accounts: each phone has a random id, used only to
 * stop one phone flooding the map. The key below is the public, read-and-add-only key.
 */
class ReportsClient(context: Context) {
    private val prefs = context.getSharedPreferences("reports", Context.MODE_PRIVATE)
    private val device: String = prefs.getString("device", null) ?: UUID.randomUUID().toString().also {
        prefs.edit().putString("device", it).apply()
    }
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()

    suspend fun nearby(lat: Double, lon: Double, halfDeg: Double = 0.15): List<RoadReport> = withContext(Dispatchers.IO) {
        val url = "$BASE/rest/v1/reports?select=id,kind,lat,lon,heading,created_at" +
            "&lat=gte.${lat - halfDeg}&lat=lte.${lat + halfDeg}" +
            "&lon=gte.${lon - halfDeg * 1.6}&lon=lte.${lon + halfDeg * 1.6}&order=created_at.desc&limit=200"
        val req = Request.Builder().url(url).header("apikey", KEY).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Reports HTTP ${resp.code}")
            val arr = JSONArray(resp.body?.string() ?: "[]")
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                val kind = ReportKind.entries.firstOrNull { it.key == o.optString("kind") } ?: return@mapNotNull null
                RoadReport(
                    o.getLong("id"), kind, o.getDouble("lat"), o.getDouble("lon"),
                    if (o.isNull("heading")) null else o.getDouble("heading"),
                    runCatching { java.time.OffsetDateTime.parse(o.getString("created_at")).toInstant().toEpochMilli() }.getOrDefault(System.currentTimeMillis()),
                )
            }
        }
    }

    suspend fun report(kind: ReportKind, lat: Double, lon: Double, heading: Double?) = withContext(Dispatchers.IO) {
        val body = JSONObject().put("kind", kind.key).put("lat", lat).put("lon", lon).put("device", device)
        if (heading != null) body.put("heading", ((heading % 360) + 360) % 360)
        val req = Request.Builder().url("$BASE/rest/v1/reports")
            .header("apikey", KEY).header("Prefer", "return=minimal")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException(if (resp.code == 400 || resp.code == 409) "Too many reports — try again later" else "Couldn't send (HTTP ${resp.code})")
        }
    }

    companion object {
        const val BASE = "https://erwevsnakjsgufjstxbn.supabase.co"
        const val KEY = "sb_publishable_weR2iGMERAwVG2UqipnScQ_JoXsK7Df"
    }
}
