package com.gobshite.satnav.search

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.gobshite.satnav.roaddata.LatLon
import com.gobshite.satnav.roaddata.Geo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlin.math.floor

data class OfflineSearchStatus(val installed: Boolean, val progress: Float? = null, val message: String = "")

/**
 * Offline UK search: streets, towns, villages, places and postcodes in one SQLite file
 * (built monthly by the "Offline search data" GitHub workflow from OpenStreetMap and
 * OS Code-Point Open). About 110 MB to download, used whenever there's no signal.
 */
class OfflineSearch(private val context: Context) {
    private val file get() = File(context.filesDir, "search/uk-search.db")
    private var db: SQLiteDatabase? = null
    private val lock = Any()

    private val _status = MutableStateFlow(OfflineSearchStatus(file.exists(), message = if (file.exists()) "Ready" else "Not downloaded"))
    val status: StateFlow<OfflineSearchStatus> = _status.asStateFlow()

    val installed get() = file.exists()

    private fun open(): SQLiteDatabase? = synchronized(lock) {
        db ?: if (file.exists()) runCatching {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
        }.getOrNull().also { db = it } else null
    }

    private val postcodeRegex = Regex("""^([A-Z]{1,2}[0-9][A-Z0-9]?)\s*([0-9][A-Z]{2})$""", RegexOption.IGNORE_CASE)

    fun search(query: String, near: LatLon?): List<Place> {
        val d = open() ?: return emptyList()
        val q = query.trim()
        postcodeRegex.matchEntire(q)?.let { m ->
            val pc = (m.groupValues[1] + m.groupValues[2]).uppercase()
            d.rawQuery("SELECT lat, lon FROM pc WHERE pc = ?", arrayOf(pc)).use { c ->
                if (c.moveToFirst()) {
                    val nice = m.groupValues[1].uppercase() + " " + m.groupValues[2].uppercase()
                    val area = nameOf(c.getDouble(0), c.getDouble(1))?.let { listOf(it.name, it.address).filter(String::isNotBlank).joinToString(", ") }.orEmpty()
                    return listOf(Place(nice, area, c.getDouble(0), c.getDouble(1)))
                }
            }
        }
        val words = q.lowercase().split(Regex("[^\\p{L}\\p{N}']+")).filter { it.isNotBlank() }.take(6)
        if (words.isEmpty()) return emptyList()
        val match = words.joinToString(" ") { it.replace("'", "") + "*" }
        val found = ArrayList<Pair<Place, Double>>()
        runCatching {
            d.rawQuery(
                "SELECT p.name, p.area, p.kind, p.lat, p.lon FROM f JOIN p ON p.id = f.docid WHERE f MATCH ? LIMIT 400",
                arrayOf(match),
            ).use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(0); val area = c.getString(1).orEmpty(); val kind = c.getInt(2)
                    val lat = c.getDouble(3); val lon = c.getDouble(4)
                    // Closer is better; exact name matches and towns float up.
                    val km = near?.let { Geo.distanceM(it.lat, it.lon, lat, lon) / 1000.0 } ?: 100.0
                    val exact = if (name.equals(q, true) || "$name $area".lowercase().startsWith(q.lowercase())) 0.3 else 1.0
                    val kindW = when (kind) { 0 -> 0.15; 1 -> 0.4; 2 -> 1.0; else -> 0.8 }
                    found += Place(name, area, lat, lon) to (km + 2) * exact * kindW
                }
            }
        }
        return found.sortedBy { it.second }.map { it.first }
            .fold(ArrayList<Place>()) { acc, p -> if (acc.none { it.name == p.name && it.address == p.address }) acc += p; acc }
            .take(12)
    }

    /** Nearest street (or place) to a spot, for naming a dropped pin. */
    fun nameOf(lat: Double, lon: Double): Place? {
        val d = open() ?: return null
        val cy = floor(lat * 100).toInt(); val cx = floor(lon * 100).toInt() + 50000
        val cells = (-1..1).flatMap { dy -> (-1..1).map { dx -> ((cy + dy).toLong() * 100000 + cx + dx).toString() } }
        var best: Place? = null; var bestM = 600.0
        d.rawQuery(
            "SELECT name, area, lat, lon, kind FROM p WHERE kind IN (2,3) AND cell IN (${cells.joinToString(",") { "?" }})",
            cells.toTypedArray(),
        ).use { c ->
            while (c.moveToNext()) {
                val m = Geo.distanceM(lat, lon, c.getDouble(2), c.getDouble(3)) * (if (c.getInt(4) == 3) 1.6 else 1.0)
                if (m < bestM) { bestM = m; best = Place(c.getString(0), c.getString(1).orEmpty(), lat, lon) }
            }
        }
        return best
    }

    /** Downloads (or refreshes) the database. Blocking: call from a background thread. */
    fun download(http: OkHttpClient) {
        if (_status.value.progress != null) return
        _status.value = OfflineSearchStatus(installed, 0f, "Downloading offline search…")
        val tmp = File(context.cacheDir, "uk-search.db.gz")
        val part = File(context.filesDir, "search/uk-search.db.part")
        try {
            val client = http.newBuilder().readTimeout(60, TimeUnit.SECONDS).build()
            val req = Request.Builder().url(URL).header("User-Agent", SearchClient.USER_AGENT).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                val body = resp.body ?: throw IllegalStateException("empty")
                val total = body.contentLength().coerceAtLeast(1)
                var done = 0L
                body.byteStream().use { input -> tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        _status.value = OfflineSearchStatus(installed, (done.toFloat() / total * 0.8f).coerceAtMost(0.8f), "Downloading offline search…")
                    }
                } }
            }
            part.parentFile?.mkdirs()
            GZIPInputStream(tmp.inputStream().buffered()).use { i -> part.outputStream().use { o -> i.copyTo(o, 64 * 1024) } }
            synchronized(lock) { db?.close(); db = null; file.delete(); part.renameTo(file) }
            _status.value = OfflineSearchStatus(true, null, "Ready")
        } catch (e: Exception) {
            part.delete()
            _status.value = OfflineSearchStatus(installed, null, if (installed) "Ready (update failed)" else "Download failed — try again on Wi-Fi")
        } finally {
            tmp.delete()
        }
    }

    fun delete() = synchronized(lock) {
        db?.close(); db = null; file.delete()
        _status.value = OfflineSearchStatus(false, null, "Not downloaded")
    }

    companion object {
        const val URL = "https://github.com/jonathan-longden/gobshite-satnav/releases/download/search-data/uk-search.db.gz"
    }
}
