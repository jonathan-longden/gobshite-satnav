package io.github.jonathanlongden.limitwatch

import android.content.Context
import io.github.jonathanlongden.limitwatch.core.Cell
import io.github.jonathanlongden.limitwatch.core.Grid
import io.github.jonathanlongden.limitwatch.core.PackReader
import io.github.jonathanlongden.limitwatch.core.RoadIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * UK speed-limit data, cut into ~55 km squares. Squares are downloaded once, kept on the
 * phone and refreshed monthly, so driving uses no mobile data and works without signal.
 */
class PackStore(context: Context) {
    data class Status(
        val cellsOnPhone: Int = 0,
        val cellsTotal: Int = 0,
        val bytesOnPhone: Long = 0,
        val bytesTotal: Long = 0,
        val built: String = "",
        val downloading: Boolean = false,
        val message: String? = null,
    )

    private val dir = File(context.filesDir, "packs").apply { mkdirs() }
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val lock = Mutex()
    private var index: JSONObject? = null

    val roads = RoadIndex()
    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    private fun file(key: String) = File(dir, "g_$key.bin")
    private val indexFile = File(dir, "index2.json")

    private fun loadIndex(): JSONObject? {
        index?.let { return it }
        if (indexFile.exists()) index = runCatching { JSONObject(indexFile.readText()) }.getOrNull()
        return index
    }

    private fun refreshStatus(downloading: Boolean = false, message: String? = null) {
        val idx = loadIndex()
        val cells = idx?.optJSONObject("cells")
        var total = 0L
        cells?.keys()?.forEach { total += cells.optLong(it) }
        val onPhone = dir.listFiles { f -> f.name.startsWith("g_") }.orEmpty()
        _status.value = Status(
            cellsOnPhone = onPhone.size,
            cellsTotal = cells?.length() ?: 0,
            bytesOnPhone = onPhone.sumOf { it.length() },
            bytesTotal = total,
            built = idx?.optString("built").orEmpty(),
            downloading = downloading,
            message = message,
        )
    }

    init { refreshStatus() }

    /** Fetch the list of squares; refreshes it when it is over a month old. */
    private suspend fun ensureIndex(force: Boolean = false): JSONObject? = withContext(Dispatchers.IO) {
        val stale = !indexFile.exists() || System.currentTimeMillis() - indexFile.lastModified() > 30L * 86_400_000
        if (stale || force) {
            runCatching {
                http.newCall(Request.Builder().url("$BASE/index2.json").build()).execute().use { r ->
                    if (r.isSuccessful) {
                        val text = r.body!!.string()
                        val fresh = JSONObject(text)
                        val oldBuilt = loadIndex()?.optString("built")
                        indexFile.writeText(text)
                        index = fresh
                        // New monthly data: old squares get replaced as you next pass through them.
                        if (oldBuilt != null && oldBuilt != fresh.optString("built")) {
                            dir.listFiles { f -> f.name.startsWith("g_") }?.forEach { it.setLastModified(0) }
                        }
                    }
                }
            }
        }
        loadIndex()
    }

    /** Make sure the squares around this point are downloaded and loaded into memory. */
    suspend fun ensureAround(lat: Double, lon: Double) = lock.withLock {
        val keys = Grid.cellsNear(lat, lon)
        if (keys.all { it in roads.loadedCells }) return@withLock
        val idx = ensureIndex()
        val available = idx?.optJSONObject("cells")
        for (key in keys) {
            if (key in roads.loadedCells) continue
            if (available != null && !available.has(key)) continue // sea, or outside Great Britain
            val f = file(key)
            val needs = !f.exists() || (f.lastModified() == 0L)
            if (needs) download(key)
            if (f.exists()) runCatching { load(key) }.onFailure { f.delete() }
        }
        refreshStatus()
    }

    private suspend fun download(key: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url("$BASE/g_$key.bin").build()).execute().use { r ->
                if (!r.isSuccessful) return@use false
                val tmp = File(dir, "g_$key.part")
                tmp.outputStream().use { out -> r.body!!.byteStream().copyTo(out) }
                PackReader.readGzip(tmp.readBytes(), key) // check it decodes before keeping it
                tmp.renameTo(file(key))
            }
        }.getOrDefault(false)
    }

    private suspend fun load(key: String) = withContext(Dispatchers.Default) {
        val cell: Cell = PackReader.readGzip(file(key).readBytes(), key)
        roads.add(cell)
    }

    /** Download every square in Great Britain (for driving where signal is poor). */
    suspend fun downloadAll(onProgress: (Int, Int) -> Unit) = lock.withLock {
        val idx = ensureIndex(force = true) ?: run { refreshStatus(message = "No connection. Try again with signal."); return@withLock }
        val cells = idx.optJSONObject("cells") ?: return@withLock
        val keys = cells.keys().asSequence().toList()
        var done = 0
        refreshStatus(downloading = true)
        for (k in keys) {
            val f = file(k)
            if (!f.exists() || f.lastModified() == 0L) {
                if (!download(k)) { refreshStatus(message = "Download stopped. Try again with signal."); return@withLock }
            }
            done++
            onProgress(done, keys.size)
        }
        refreshStatus(message = "All of Great Britain is on your phone.")
    }

    suspend fun clear() = lock.withLock {
        dir.listFiles { f -> f.name.startsWith("g_") }?.forEach { it.delete() }
        refreshStatus(message = "Downloaded data removed.")
    }

    companion object {
        const val BASE = "https://github.com/jonathan-longden/gobshite-satnav/releases/download/limitwatch-data"
    }
}
