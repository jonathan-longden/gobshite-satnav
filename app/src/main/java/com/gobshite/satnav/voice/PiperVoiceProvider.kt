package com.gobshite.satnav.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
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
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Downloadable neural voices trained on real British speakers (Piper / VITS models, run
 * on the phone with sherpa-onnx). Free, offline once downloaded, commercial use allowed
 * with attribution (licences below).
 */
data class PiperVoiceInfo(
    val id: String,
    val title: String,
    val description: String,
    val archive: String,
    val sizeMb: Int,
    val licence: String,
) {
    val url get() = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$archive.tar.bz2"
    val settingKey get() = "piper:$id"
}

object PiperCatalogue {
    const val PACK_ID = "vctk"

    val voices = listOf(
        PiperVoiceInfo(
            PACK_ID, "Regional voices pack",
            "Voices of real people from around Britain — Yorkshire, Newcastle, Birmingham, London, Essex, Scotland and more. One download covers every personality.",
            "vits-piper-en_GB-vctk-medium-fp16", 42,
            "Piper VCTK voice, CSTR VCTK Corpus (University of Edinburgh), CC BY 4.0",
        ),
        PiperVoiceInfo(
            "northern_english_male", "Northern English · male",
            "Recorded from a real speaker from the North of England.",
            "vits-piper-en_GB-northern_english_male-medium-fp16", 36,
            "Piper voice, OpenSLR 83 dataset, CC BY-SA 4.0",
        ),
        PiperVoiceInfo(
            "alba", "Scottish · female",
            "Recorded from a real Scottish speaker.",
            "vits-piper-en_GB-alba-medium-fp16", 36,
            "Piper voice, University of Edinburgh dataset, CC BY 4.0",
        ),
        PiperVoiceInfo(
            "southern_english_female", "Southern English · female",
            "Recorded from a real speaker from the South of England.",
            "vits-piper-en_GB-southern_english_female-low-fp16", 36,
            "Piper voice, OpenSLR 83 dataset, CC BY-SA 4.0",
        ),
    )

    /** Keys look like "piper:alba" or, for the multi-speaker pack, "piper:vctk#p270". */
    fun byKey(key: String): PiperVoiceInfo? = voices.firstOrNull { it.settingKey == key.substringBefore('#') }

    fun speakerOf(key: String): String? = key.substringAfter('#', "").ifBlank { null }

    fun packKey(speaker: String) = "piper:$PACK_ID#$speaker"
}

data class PiperVoiceUi(
    val info: PiperVoiceInfo,
    val installed: Boolean,
    /** 0..1 while downloading, null otherwise. */
    val progress: Float?,
    val error: String?,
)

class PiperVoiceProvider(private val context: Context, private val scope: CoroutineScope) : VoiceProvider {
    override val id = "piper"

    private val _status = MutableStateFlow(VoiceStatus(false, "No British voice loaded"))
    override val status: StateFlow<VoiceStatus> = _status.asStateFlow()
    override val voices: StateFlow<List<VoiceOption>> = MutableStateFlow(emptyList())
    override var onFinished: ((String) -> Unit)? = null

    private val _catalogue = MutableStateFlow(PiperCatalogue.voices.map { PiperVoiceUi(it, isInstalled(it), null, null) })
    val catalogue: StateFlow<List<PiperVoiceUi>> = _catalogue.asStateFlow()

    private val worker = Executors.newSingleThreadExecutor()
    private val generation = AtomicInteger()
    private val active = AtomicInteger()
    @Volatile private var tts: OfflineTts? = null
    @Volatile private var loadedId: String? = null
    @Volatile private var track: AudioTrack? = null
    @Volatile private var speed = 1.0f
    @Volatile private var speakerId = 0
    @Volatile private var speakerMap: Map<String, Int> = emptyMap()
    @Volatile var lastError: String? = null
        private set

    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    private fun voiceDir(info: PiperVoiceInfo) = File(context.filesDir, "voices/${info.id}")
    private fun isInstalled(info: PiperVoiceInfo): Boolean = File(voiceDir(info), "ok").exists()

    private fun updateUi(id: String, transform: (PiperVoiceUi) -> PiperVoiceUi) {
        _catalogue.update { list -> list.map { if (it.info.id == id) transform(it) else it } }
    }

    fun download(info: PiperVoiceInfo) {
        if (_catalogue.value.firstOrNull { it.info.id == info.id }?.progress != null) return
        updateUi(info.id) { it.copy(progress = 0f, error = null) }
        scope.launch(Dispatchers.IO) {
            val tmp = File(context.cacheDir, "${info.id}.tar.bz2")
            val dest = voiceDir(info)
            try {
                val req = Request.Builder().url(info.url).header("User-Agent", "GobshiteSatNav/0.5").build()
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
                                    val p = (done.toFloat() / total).coerceIn(0f, 0.95f)
                                    updateUi(info.id) { it.copy(progress = p) }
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
                File(dest, "ok").writeText("1")
                updateUi(info.id) { it.copy(installed = true, progress = null) }
            } catch (e: Exception) {
                dest.deleteRecursively()
                updateUi(info.id) { it.copy(progress = null, error = e.message ?: "Download failed") }
            } finally {
                tmp.delete()
            }
        }
    }

    fun delete(info: PiperVoiceInfo) {
        if (loadedId == info.id) unload()
        voiceDir(info).deleteRecursively()
        updateUi(info.id) { it.copy(installed = false) }
    }

    fun isInstalled(key: String): Boolean = PiperCatalogue.byKey(key)?.let { isInstalled(it) } == true

    /** Loads a downloaded voice on the worker thread. */
    fun load(key: String) {
        val info = PiperCatalogue.byKey(key) ?: return
        val speaker = PiperCatalogue.speakerOf(key)
        if (loadedId == info.id && tts != null) {
            speakerId = speaker?.let { speakerMap[it] } ?: 0
            _status.value = VoiceStatus(true, info.title, currentVoice = key)
            return
        }
        _status.value = VoiceStatus(false, "Loading ${info.title}…")
        worker.execute {
            try {
                tts?.release()
                tts = null
                val modelDir = voiceDir(info).walkTopDown().firstOrNull { it.isFile && it.name.endsWith(".onnx") }?.parentFile
                    ?: throw IllegalStateException("Voice files missing — delete and download again.")
                val model = modelDir.listFiles()!!.first { it.name.endsWith(".onnx") }
                val config = OfflineTtsConfig(
                    model = OfflineTtsModelConfig(
                        vits = OfflineTtsVitsModelConfig(
                            model = model.absolutePath,
                            tokens = File(modelDir, "tokens.txt").absolutePath,
                            dataDir = File(modelDir, "espeak-ng-data").absolutePath,
                        ),
                        numThreads = 2,
                        debug = false,
                        provider = "cpu",
                    ),
                    maxNumSentences = 1,
                )
                tts = OfflineTts(config = config)
                // Multi-speaker models list their speakers (e.g. "p270") in the .onnx.json file.
                speakerMap = runCatching {
                    val json = org.json.JSONObject(File(model.absolutePath + ".json").readText())
                    val m = json.optJSONObject("speaker_id_map")
                    m?.keys()?.asSequence()?.associateWith { m.getInt(it) }.orEmpty()
                }.getOrDefault(emptyMap())
                speakerId = speaker?.let { speakerMap[it] } ?: 0
                loadedId = info.id
                _status.value = VoiceStatus(true, info.title, currentVoice = key)
            } catch (e: Throwable) {
                loadedId = null
                _status.value = VoiceStatus(false, "Couldn't load ${info.title}", e.message)
            }
        }
    }

    fun unload() {
        generation.incrementAndGet()
        worker.execute {
            tts?.release()
            tts = null
            loadedId = null
        }
        _status.value = VoiceStatus(false, "No British voice loaded")
    }

    override fun selectVoice(name: String?) { name?.let { load(it) } }

    override fun setDelivery(pitch: Float, rate: Float) { speed = rate }

    override fun speak(text: String, utteranceId: String, interrupt: Boolean) {
        if (interrupt) stopPlayback()
        val gen = generation.get()
        val rate = speed
        val sid = speakerId
        active.incrementAndGet()
        worker.execute {
            try {
                val engine = tts
                if (engine == null || gen != generation.get()) return@execute
                val audio = engine.generate(text, sid, rate)
                if (gen != generation.get()) return@execute
                if (audio.samples.isEmpty()) throw IllegalStateException("Voice produced no audio")
                play(audio.samples, audio.sampleRate, gen)
            } catch (e: Throwable) {
                lastError = "${e.javaClass.simpleName}: ${e.message}"
                // Mark not-ready so speech falls back to the phone voice, and show why.
                _status.value = _status.value.copy(ready = false, error = "Regional voice error — $lastError")
            } finally {
                active.decrementAndGet()
                onFinished?.invoke(utteranceId)
            }
        }
    }

    private fun play(samples: FloatArray, sampleRate: Int, gen: Int) {
        // Convert to 16-bit PCM: supported on every Android device (float output isn't always).
        val pcm = ShortArray(samples.size) { i -> (samples[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(minBuf, sampleRate)) // ~0.5 s buffer
            .build()
        if (t.state != AudioTrack.STATE_INITIALIZED) {
            t.release()
            throw IllegalStateException("Couldn't open the speaker")
        }
        track = t
        try {
            t.play()
            var offset = 0
            val chunk = sampleRate / 10
            while (offset < pcm.size && gen == generation.get()) {
                val n = t.write(pcm, offset, minOf(chunk, pcm.size - offset))
                if (n < 0) throw IllegalStateException("Audio write failed ($n)")
                offset += n
            }
            // Let the last buffer play out.
            val end = System.currentTimeMillis() + 600
            while (System.currentTimeMillis() < end && gen == generation.get() &&
                t.playbackHeadPosition < pcm.size) Thread.sleep(20)
        } finally {
            runCatching { t.stop() }
            t.release()
            if (track === t) track = null
        }
    }

    private fun stopPlayback() {
        generation.incrementAndGet()
        runCatching { track?.pause(); track?.flush() }
    }

    override fun stop() = stopPlayback()

    override fun isSpeaking(): Boolean = active.get() > 0

    override fun shutdown() {
        stopPlayback()
        worker.execute { tts?.release(); tts = null }
        worker.shutdown()
    }
}
