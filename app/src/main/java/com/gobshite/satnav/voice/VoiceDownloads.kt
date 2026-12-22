package com.gobshite.satnav.voice

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.TimeUnit

enum class ModelType { VITS, KOKORO }

/** A downloadable on-device voice model (run with sherpa-onnx). */
data class PiperVoiceInfo(
    val id: String,
    val title: String,
    val description: String,
    val archive: String,
    val sizeMb: Int,
    val licence: String,
    val type: ModelType = ModelType.VITS,
) {
    val url get() = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$archive.tar.bz2"
    val settingKey get() = "piper:$id"
}

object PiperCatalogue {
    const val PACK_ID = "vctk"
    const val NATURAL_ID = "kokoro"

    /** Kokoro v1.0 speaker ids for its British voices. */
    val kokoroSpeakers = mapOf(
        "bf_alice" to 20, "bf_emma" to 21, "bf_isabella" to 22, "bf_lily" to 23,
        "bm_daniel" to 24, "bm_fable" to 25, "bm_george" to 26, "bm_lewis" to 27,
        // Mouthy's own voices: blends written into unused slots by [MouthyVoice].
        "mouthy_a" to 51, "mouthy_b" to 52, "mouthy_c" to 53,
    )

    val voices = listOf(
        PiperVoiceInfo(
            PACK_ID, "Quick voices pack",
            "A different real British voice for each character. Fast enough for directions.",
            "vits-piper-en_GB-vctk-medium", 80,
            "Piper VCTK voice, CSTR VCTK Corpus (University of Edinburgh), CC BY 4.0",
        ),
        PiperVoiceInfo(
            NATURAL_ID, "Natural British voices",
            "Much more natural, with proper British pronunciation: eight voices, one per character. Slower to speak, so directions come a little earlier.",
            "kokoro-int8-multi-lang-v1_0", 127,
            "Kokoro-82M by hexgrad, Apache 2.0",
            ModelType.KOKORO,
        ),
        PiperVoiceInfo(
            "northern_english_male", "Northern English · male",
            "Recorded from a real speaker from the North of England.",
            "vits-piper-en_GB-northern_english_male-medium", 67,
            "Piper voice, OpenSLR 83 dataset, CC BY-SA 4.0",
        ),
        PiperVoiceInfo(
            "alba", "Scottish · female",
            "Recorded from a real Scottish speaker.",
            "vits-piper-en_GB-alba-medium", 67,
            "Piper voice, University of Edinburgh dataset, CC BY 4.0",
        ),
        PiperVoiceInfo(
            "southern_english_female", "Southern English · female",
            "Recorded from a real speaker from the South of England.",
            "vits-piper-en_GB-southern_english_female-low", 67,
            "Piper voice, OpenSLR 83 dataset, CC BY-SA 4.0",
        ),
    )

    /** Keys look like "piper:alba", "piper:vctk#p270" or "piper:kokoro#bm_george". */
    fun byKey(key: String): PiperVoiceInfo? = voices.firstOrNull { it.settingKey == key.substringBefore('#') }
    fun speakerOf(key: String): String? = key.substringAfter('#', "").ifBlank { null }
    fun packKey(speaker: String) = "piper:$PACK_ID#$speaker"
    fun naturalKey(speaker: String) = "piper:$NATURAL_ID#$speaker"
    fun info(id: String) = voices.first { it.id == id }
}

data class PiperVoiceUi(
    val info: PiperVoiceInfo,
    val installed: Boolean,
    /** 0..1 while downloading, null otherwise. */
    val progress: Float?,
    val error: String?,
)

/** Downloads, unpacks and deletes voice models. Shared by all engines. */
class VoiceDownloads(private val context: Context, private val scope: CoroutineScope) {
    // Must come first: the catalogue below uses it while being built.
    private val installedCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val _catalogue = MutableStateFlow(PiperCatalogue.voices.map { PiperVoiceUi(it, isInstalled(it), null, null) })
    val catalogue: StateFlow<List<PiperVoiceUi>> = _catalogue.asStateFlow()

    /** Called when a model is deleted, so engines can unload it. */
    var onDeleted: ((PiperVoiceInfo) -> Unit)? = null

    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    fun dir(info: PiperVoiceInfo) = File(context.filesDir, "voices/${info.id}")
    /** Installed only if the files on the phone are the version this app expects (old fp16 downloads don't count). */
    fun isInstalled(info: PiperVoiceInfo): Boolean = installedCache.getOrPut(info.id) {
        File(dir(info), "ok").let { it.exists() && it.readText().trim() == info.archive }
    }
    fun isInstalled(key: String): Boolean = PiperCatalogue.byKey(key)?.let { isInstalled(it) } == true

    private fun updateUi(id: String, transform: (PiperVoiceUi) -> PiperVoiceUi) {
        _catalogue.update { list -> list.map { if (it.info.id == id) transform(it) else it } }
    }

    fun download(info: PiperVoiceInfo) {
        if (_catalogue.value.firstOrNull { it.info.id == info.id }?.progress != null) return
        updateUi(info.id) { it.copy(progress = 0f, error = null) }
        installedCache.remove(info.id)
        Thread {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            val tmp = File(context.cacheDir, "${info.id}.tar.bz2")
            val dest = dir(info)
            try {
                val req = Request.Builder().url(info.url).header("User-Agent", "MouthyMaps/0.9").build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("Download failed (HTTP ${resp.code})")
                    val body = resp.body ?: throw IllegalStateException("Empty download")
                    val total = body.contentLength().takeIf { it > 0 } ?: (info.sizeMb * 1_000_000L)
                    body.byteStream().use { input ->
                        tmp.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            var lastReport = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (done - lastReport > 512 * 1024) {
                                    lastReport = done
                                    updateUi(info.id) { it.copy(progress = (done.toFloat() / total).coerceIn(0f, 0.95f)) }
                                }
                            }
                        }
                    }
                }
                dest.deleteRecursively()
                dest.mkdirs()
                val root = dest.canonicalPath + File.separator
                TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(FileInputStream(tmp)))).use { tar ->
                    while (true) {
                        val entry = tar.nextEntry ?: break
                        val out = File(dest, entry.name)
                        if (!out.canonicalPath.startsWith(root)) continue // never write outside our folder
                        if (entry.isDirectory) { out.mkdirs(); continue }
                        out.parentFile?.mkdirs()
                        out.outputStream().use { tar.copyTo(it) }
                    }
                }
                File(dest, "ok").writeText(info.archive)
                installedCache.remove(info.id)
                updateUi(info.id) { it.copy(installed = true, progress = null) }
            } catch (e: Exception) {
                dest.deleteRecursively()
                updateUi(info.id) { it.copy(progress = null, error = e.message ?: "Download failed") }
            } finally {
                tmp.delete()
            }
        }.apply { name = "voice-download" }.start()
    }

    fun delete(info: PiperVoiceInfo) {
        onDeleted?.invoke(info)
        dir(info).deleteRecursively()
        installedCache.remove(info.id)
        updateUi(info.id) { it.copy(installed = false) }
    }
}
