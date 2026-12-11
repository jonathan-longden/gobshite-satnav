package com.gobshite.satnav.search

import com.gobshite.satnav.roaddata.LatLon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Destination search.
 *  - Full UK postcodes → postcodes.io (GB data: Open Government / OS OpenData licence;
 *    NI "BT" postcodes need a commercial licence before Play launch).
 *  - Everything else → Photon public server (OpenStreetMap data, fair-use, testing only).
 * Searches run only when the user presses Search — never on every keystroke.
 */
class SearchClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build(),
) {
    private val postcodeRegex = Regex("""^[A-Z]{1,2}[0-9][A-Z0-9]?\s*[0-9][A-Z]{2}$""", RegexOption.IGNORE_CASE)

    suspend fun search(query: String, near: LatLon?): List<Place> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 2) return@withContext emptyList()
        if (postcodeRegex.matches(q)) {
            postcode(q)?.let { return@withContext listOf(it) }
        }
        photon(q, near)
    }

    private fun get(url: String): JSONObject? {
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        http.newCall(req).execute().use { resp ->
            if (resp.code == 404) return null
            if (!resp.isSuccessful) throw IOException("Search failed (HTTP ${resp.code})")
            return JSONObject(resp.body?.string().orEmpty())
        }
    }

    private fun postcode(pc: String): Place? {
        val json = get("https://api.postcodes.io/postcodes/" + URLEncoder.encode(pc.uppercase(), "UTF-8").replace("+", "%20"))
            ?: return null
        val r = json.optJSONObject("result") ?: return null
        if (r.isNull("latitude") || r.isNull("longitude")) return null
        val area = listOf(r.optString("admin_ward"), r.optString("admin_district")).filter { it.isNotBlank() && it != "null" }
        return Place(r.optString("postcode"), area.joinToString(", "), r.getDouble("latitude"), r.getDouble("longitude"))
    }

    private fun photon(q: String, near: LatLon?): List<Place> {
        val url = "https://photon.komoot.io/api/".toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("limit", "10")
            .addQueryParameter("lang", "en")
            // Great Britain + Northern Ireland bounding box.
            .addQueryParameter("bbox", "-8.7,49.8,1.8,60.9")
            .apply {
                if (near != null) {
                    addQueryParameter("lat", near.lat.toString())
                    addQueryParameter("lon", near.lon.toString())
                }
            }
            .build()
        val json = get(url.toString()) ?: return emptyList()
        val features = json.optJSONArray("features") ?: return emptyList()
        val out = ArrayList<Place>()
        for (i in 0 until features.length()) {
            val f = features.getJSONObject(i)
            val coords = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            val p = f.optJSONObject("properties") ?: continue
            fun s(k: String) = p.optString(k).takeIf { it.isNotBlank() && it != "null" }
            val street = listOfNotNull(s("housenumber"), s("street")).joinToString(" ").ifBlank { null }
            val name = s("name") ?: street ?: continue
            val address = listOfNotNull(street.takeIf { it != name }, s("city") ?: s("county"), s("postcode"))
                .joinToString(", ")
            out += Place(name, address, coords.getDouble(1), coords.getDouble(0))
        }
        // Drop near-duplicates.
        return out.fold(ArrayList()) { acc, p -> if (acc.none { it.sameAs(p) && it.name == p.name }) acc += p; acc }
    }

    companion object {
        const val USER_AGENT = "GobshiteSatNav/0.4 (Android; development build)"
    }
}
