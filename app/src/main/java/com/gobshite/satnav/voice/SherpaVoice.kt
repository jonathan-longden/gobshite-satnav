package com.gobshite.satnav.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * One on-device neural voice engine (sherpa-onnx), running either a Piper/VITS model
 * (fast, regional accents) or Kokoro (natural, slower). The app can run two at once.
 *
 * It can also pre-render fixed lines (jokes) to small audio files in the background, so
 * slow voices still play those lines instantly.
 */
class SherpaVoice(
    private val context: Context,
    private val downloads: VoiceDownloads,
    private val label: String,
) : VoiceProvider {
    override val id = "sherpa-$label"

    private val _status = MutableStateFlow(VoiceStatus(false, "No voice loaded"))
    override val status: StateFlow<VoiceStatus> = _status.asStateFlow()
    override val voices: StateFlow<List<VoiceOption>> = MutableStateFlow(emptyList())
    override var onFinished: ((String) -> Unit)? = null

    /** The slow natural voice must never starve the screen, so it works at background priority. */
    private val background = label == "natural"
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread {
            if (background) android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }
    }
    private val prerenderWorker = Executors.newSingleThreadExecutor { r ->
        Thread { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_LOWEST); r.run() }
    }
    private val engineLock = ReentrantLock(true)
    private val generation = AtomicInteger()
    private val prerenderGen = AtomicInteger()
    private val active = AtomicInteger()

    @Volatile private var tts: OfflineTts? = null
    @Volatile private var loadedId: String? = null
    @Volatile private var currentKey: String? = null
    @Volatile private var track: AudioTrack? = null
    @Volatile private var speed = 1.0f
    @Volatile private var speakerId = 0
    @Volatile private var speakerMap: Map<String, Int> = emptyMap()

    val loadedKey: String? get() = currentKey

    init {
        // Unload if our model gets deleted.
        val previous = downloads.onDeleted
        downloads.onDeleted = { info -> previous?.invoke(info); if (loadedId == info.id) unload() }
    }

    fun isInstalled(key: String) = downloads.isInstalled(key)

    /** Loads (or switches speaker on) a downloaded voice, on the worker thread. */
    fun load(key: String) {
        val info = PiperCatalogue.byKey(key) ?: return
        val speaker = PiperCatalogue.speakerOf(key)
        if (loadedId == info.id && tts != null) {
            speakerId = resolveSpeaker(info, speaker)
            currentKey = key
            _status.value = VoiceStatus(true, describe(info, speaker), currentVoice = key)
            return
        }
        _status.value = VoiceStatus(false, "Loading ${info.title}…")
        currentKey = key
        worker.execute {
            try {
                engineLock.withLock {
                    tts?.release()
                    tts = null
                    val dir = downloads.dir(info)
                    val modelFile = dir.walkTopDown().firstOrNull { it.isFile && it.name.endsWith(".onnx") }
                        ?: throw IllegalStateException("Voice files missing — delete and download again.")
                    val modelDir = modelFile.parentFile!!
                    if (info.type == ModelType.KOKORO) MouthyVoice.ensure(File(modelDir, "voices.bin"))
                    val espeak = File(modelDir, "espeak-ng-data").takeIf { it.isDirectory }?.absolutePath ?: ""
                    val modelConfig = when (info.type) {
                        ModelType.VITS -> OfflineTtsModelConfig(
                            vits = OfflineTtsVitsModelConfig(
                                model = modelFile.absolutePath,
                                tokens = File(modelDir, "tokens.txt").absolutePath,
                                dataDir = espeak,
                            ),
                            numThreads = 2, debug = false, provider = "cpu",
                        )
                        ModelType.KOKORO -> OfflineTtsModelConfig(
                            kokoro = OfflineTtsKokoroModelConfig(
                                model = modelFile.absolutePath,
                                voices = File(modelDir, "voices.bin").absolutePath,
                                tokens = File(modelDir, "tokens.txt").absolutePath,
                                dataDir = espeak,
                                // British word list + espeak's British English ("en") for anything missing.
                                lexicon = File(modelDir, "lexicon-gb-en.txt").takeIf { it.exists() }?.absolutePath ?: "",
                                dictDir = File(modelDir, "dict").takeIf { it.isDirectory }?.absolutePath ?: "",
                                lang = "en",
                            ),
                            numThreads = 2, debug = false, provider = "cpu",
                        )
                    }
                    tts = OfflineTts(config = OfflineTtsConfig(model = modelConfig, maxNumSentences = 1))
                    speakerMap = when (info.type) {
                        ModelType.KOKORO -> PiperCatalogue.kokoroSpeakers
                        ModelType.VITS -> runCatching {
                            val json = org.json.JSONObject(File(modelFile.absolutePath + ".json").readText())
                            val m = json.optJSONObject("speaker_id_map")
                            m?.keys()?.asSequence()?.associateWith { m.getInt(it) }.orEmpty()
                        }.getOrDefault(emptyMap())
                    }
                    speakerId = resolveSpeaker(info, speaker)
                    loadedId = info.id
                }
                _status.value = VoiceStatus(true, describe(info, speaker), currentVoice = key)
            } catch (e: Throwable) {
                loadedId = null
                _status.value = VoiceStatus(false, "Couldn't load ${info.title}", "${e.javaClass.simpleName}: ${e.message}")
            }
        }
    }

    private fun resolveSpeaker(info: PiperVoiceInfo, speaker: String?): Int =
        speaker?.let { speakerMap[it] } ?: if (info.type == ModelType.KOKORO) 51 else 0

    private fun describe(info: PiperVoiceInfo, speaker: String?): String = when {
        info.type == ModelType.KOKORO && speaker != null ->
            "Natural voice · " + when (speaker) {
                "mouthy_a" -> "Mouthy (Gruff)"; "mouthy_b" -> "Mouthy (Smooth)"; "mouthy_c" -> "Mouthy (Rough)"
                else -> speaker.substringAfter('_').replaceFirstChar { it.uppercase() }
            }
        else -> info.title
    }

    fun unload() {
        generation.incrementAndGet()
        prerenderGen.incrementAndGet()
        worker.execute { engineLock.withLock { tts?.release(); tts = null; loadedId = null } }
        _status.value = VoiceStatus(false, "No voice loaded")
    }

    override fun selectVoice(name: String?) { name?.let { load(it) } }
    override fun setDelivery(pitch: Float, rate: Float) { speed = rate }

    private fun generate(text: String, sid: Int, rate: Float): Pair<FloatArray, Int>? = engineLock.withLock {
        val engine = tts ?: return null
        val audio = engine.generate(text, sid, rate)
        audio.samples to audio.sampleRate
    }

    override fun speak(text: String, utteranceId: String, interrupt: Boolean) {
        if (interrupt) stopPlayback()
        val gen = generation.get()
        val rate = speed
        val sid = speakerId
        active.incrementAndGet()
        worker.execute {
            try {
                if (gen != generation.get()) return@execute
                val (samples, sr) = generate(text, sid, rate) ?: return@execute
                if (gen != generation.get()) return@execute
                if (samples.isEmpty()) throw IllegalStateException("Voice produced no audio")
                play(toPcm(samples), sr, gen)
            } catch (e: Throwable) {
                _status.value = _status.value.copy(ready = false, error = "Voice error — ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                active.decrementAndGet()
                onFinished?.invoke(utteranceId)
            }
        }
    }

    // ---------- Pre-rendered clips ----------

    private fun clipFile(text: String): File? {
        val key = currentKey ?: return null
        val digest = MessageDigest.getInstance("SHA-1").digest("kv1|$key|$text".toByteArray())
        val name = digest.joinToString("") { "%02x".format(it) }
        return File(context.cacheDir, "clips/$name.pcm")
    }

    fun hasClip(text: String): Boolean = clipFile(text)?.exists() == true

    /** Renders any missing clips in the background, lowest priority. Cancelled if called again. */
    fun prerender(texts: List<String>, settleMs: Int = 20_000) {
        val myGen = prerenderGen.incrementAndGet()
        prerenderWorker.execute {
            // Let the person finish fiddling with settings before starting heavy work.
            var settle = 0
            while (settle < settleMs && myGen == prerenderGen.get()) { Thread.sleep(250); settle += 250 }
            if (myGen != prerenderGen.get()) return@execute
            // Wait (up to a minute) for the voice to finish loading.
            var waited = 0
            while (!_status.value.ready && waited < 60_000 && myGen == prerenderGen.get()) { Thread.sleep(250); waited += 250 }
            if (!_status.value.ready) return@execute
            for (t in texts.distinct()) {
                if (myGen != prerenderGen.get()) return@execute
                val f = clipFile(t) ?: return@execute
                if (f.exists()) continue
                try {
                    // Don't hog the engine while it's speaking live.
                    while (active.get() > 0 && myGen == prerenderGen.get()) Thread.sleep(200)
                    val (samples, sr) = generate(t, speakerId, 1.0f) ?: return@execute
                    if (samples.isEmpty()) continue
                    f.parentFile?.mkdirs()
                    val tmp = File(f.path + ".tmp")
                    DataOutputStream(tmp.outputStream().buffered()).use { out ->
                        out.writeInt(sr)
                        toPcm(samples).forEach { out.writeShort(it.toInt()) }
                    }
                    tmp.renameTo(f)
                    Thread.sleep(400) // breathing space for the rest of the phone
                } catch (_: Throwable) {
                }
            }
        }
    }

    /** Plays already-rendered clips back to back (instant). Returns false if any clip is missing. */
    fun playClips(texts: List<String>, utteranceId: String, interrupt: Boolean): Boolean {
        val files = texts.map { clipFile(it) ?: return false }
        if (files.any { !it.exists() }) return false
        if (interrupt) stopPlayback()
        val gen = generation.get()
        active.incrementAndGet()
        worker.execute {
            try {
                for (f in files) {
                    if (gen != generation.get()) break
                    DataInputStream(f.inputStream().buffered()).use { inp ->
                        val sr = inp.readInt()
                        val n = ((f.length() - 4) / 2).toInt()
                        val pcm = ShortArray(n) { inp.readShort() }
                        play(pcm, sr, gen)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                active.decrementAndGet()
                onFinished?.invoke(utteranceId)
            }
        }
        return true
    }

    // ---------- Audio output ----------

    private fun toPcm(samples: FloatArray) = ShortArray(samples.size) { i -> (samples[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }

    private fun play(pcm: ShortArray, sampleRate: Int, gen: Int) {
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
            .setBufferSizeInBytes(maxOf(minBuf, sampleRate))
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
            val end = System.currentTimeMillis() + 600
            while (System.currentTimeMillis() < end && gen == generation.get() && t.playbackHeadPosition < pcm.size) Thread.sleep(20)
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
        prerenderGen.incrementAndGet()
        worker.execute { engineLock.withLock { tts?.release(); tts = null } }
        worker.shutdown()
        prerenderWorker.shutdown()
    }
}
