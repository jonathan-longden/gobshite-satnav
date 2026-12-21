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
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class ReportKind(val key: String, val label: String) {
    POLICE("police", "Police"),
    MOBILE_CAMERA("mobile_camera", "Speed van"),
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
                    runCatching { Instant.parse(o.getString("created_at").replace(" ", "T").let { if (it.endsWith("Z") || it.contains('+')) it else it + "Z" }).toEpochMilli() }.getOrDefault(System.currentTimeMillis()),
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
