package com.gobshite.satnav.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class MicState { OFF, WAITING_FOR_WAKE, LISTENING, THINKING }

/**
 * Talk to Mouthy.
 *  - Wake word: say "Mouthy" (or "Oi Mouthy" / "Hey Mouthy"). Spotted on the phone by a tiny
 *    offline model (sherpa-onnx keyword spotter, ~5 MB, bundled), only while the app is open.
 *  - Then the command is heard by the phone's own speech recogniser (offline where the phone
 *    supports it), which is good at place names.
 *  - Or tap the mic button and skip the wake word.
 */
class VoiceControl(private val context: Context, private val isSpeaking: () -> Boolean, private val stopSpeech: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(MicState.OFF)
    val state: StateFlow<MicState> = _state.asStateFlow()

    /** Called with whatever the driver said. */
    var onCommand: ((String) -> Unit)? = null
    /** Called when nothing useful was heard. */
    var onNothing: (() -> Unit)? = null
    /** Called with a spoken explanation when listening can't work. */
    var onProblem: ((String) -> Unit)? = null

    @Volatile private var wakeWanted = false
    @Volatile private var thread: Thread? = null
    private var recognizer: SpeechRecognizer? = null
    private val tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 70) }.getOrNull()

    fun hasMicPermission() =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    // ---------- Wake word ----------

    fun startWakeWord() {
        if (!hasMicPermission()) return
        wakeWanted = true
        if (thread?.isAlive == true) return
        val th = Thread({ wakeLoop() }, "mouthy-wake").apply { priority = Thread.MIN_PRIORITY }
        thread = th
        th.start()
    }

    fun stopWakeWord() {
        wakeWanted = false
        thread?.interrupt()
        thread = null
        if (_state.value == MicState.WAITING_FOR_WAKE) _state.value = MicState.OFF
    }

    @SuppressLint("MissingPermission")
    private fun wakeLoop() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
        val kws = runCatching {
            KeywordSpotter(
                context.assets,
                KeywordSpotterConfig(
                    featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
                    modelConfig = OnlineModelConfig(
                        transducer = OnlineTransducerModelConfig(
                            encoder = "kws/encoder.int8.onnx",
                            decoder = "kws/decoder.int8.onnx",
                            joiner = "kws/joiner.int8.onnx",
                        ),
                        tokens = "kws/tokens.txt",
                        numThreads = 1,
                        provider = "cpu",
                    ),
                    maxActivePaths = 4,
                    keywordsFile = "kws/keywords.txt",
                    keywordsScore = 2.0f,
                    keywordsThreshold = 0.08f,
                    numTrailingBlanks = 1,
                ),
            )
        }.onFailure { Log.w("MM-VOICE", "wake word model failed", it) }.getOrNull() ?: run {
            _state.value = MicState.OFF; return
        }
        val rate = 16000
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = runCatching {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate))
        }.getOrNull()
        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
            Log.w("MM-VOICE", "couldn't open the microphone"); kws.release(); _state.value = MicState.OFF; return
        }
        var stream = kws.createStream("")
        val buf = ShortArray(1600) // 0.1 s
        val floats = FloatArray(buf.size)
        try {
            rec.startRecording()
            Log.i("MM-VOICE", "wake word listening")
            if (thread === Thread.currentThread()) _state.value = MicState.WAITING_FOR_WAKE
            while (wakeWanted && !Thread.currentThread().isInterrupted && thread === Thread.currentThread()) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                // Always listening (Mouthy never says his own name, so he can't wake himself up).
                if (_state.value == MicState.LISTENING || _state.value == MicState.THINKING) continue
                for (i in 0 until n) floats[i] = buf[i] / 32768f
                stream.acceptWaveform(if (n == floats.size) floats else floats.copyOf(n), rate)
                while (kws.isReady(stream)) {
                    kws.decode(stream)
                    if (kws.getResult(stream).keyword.isNotBlank()) {
                        Log.i("MM-VOICE", "wake word heard")
                        kws.reset(stream)
                        stream.release(); stream = kws.createStream("")
                        main.post { listenForCommand() }
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { rec.stop() }; rec.release()
            stream.release(); kws.release()
        }
    }

    // ---------- The command itself ----------

    /** Listen for one command now (wake word heard, or the mic button tapped). Main thread. */
    fun listenForCommand(prompt: Boolean = true) {
        if (!hasMicPermission()) { onProblem?.invoke("I can't hear you. Let me use the microphone in your phone's settings."); return }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onProblem?.invoke("Your phone hasn't got a speech recogniser. Install or update the Google app."); return
        }
        stopSpeech()
        // The phone's recogniser only hears anything if we let go of the microphone first.
        val resumeWake = wakeWanted
        releaseMicForCommand()
        if (resumeWake) wakeWanted = true
        if (prompt) tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
        _state.value = MicState.LISTENING
        attempt(0)
    }

    /** 0: offline British English; 1: online British English; 2: the phone's own default. */
    private fun attempt(level: Int) {
        recognizer?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                Log.i("MM-VOICE", "heard: $text")
                done()
                if (text.isBlank()) onNothing?.invoke() else onCommand?.invoke(text)
            }
            override fun onError(error: Int) {
                Log.i("MM-VOICE", "recogniser error $error (try $level)")
                // Language/offline pack missing: quietly try the next way of listening.
                if (level < 2 && error in setOf(12, 13, SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_CLIENT)) {
                    recognizer?.destroy(); recognizer = null
                    main.postDelayed({ attempt(level + 1) }, 150)
                    return
                }
                done()
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> onNothing?.invoke()
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> onProblem?.invoke("Your phone's speech recogniser hasn't got permission to use the microphone. Check the Google app's permissions.")
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, 13 /* no offline language */ ->
                        onProblem?.invoke("I need signal to understand you, or download offline English speech in your phone's settings.")
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_AUDIO -> onProblem?.invoke("The microphone's busy. Try again in a second.")
                    else -> onProblem?.invoke("Speech went wrong, error $error. Try the Talk button again.")
                }
            }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { _state.value = MicState.THINKING }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        if (level < 2) intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-GB")
        if (level == 0) intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        runCatching { r.startListening(intent) }.onFailure { done(); onNothing?.invoke() }
    }

    private fun releaseMicForCommand() {
        val th = thread
        wakeWanted = false
        th?.interrupt()
        runCatching { th?.join(1500) }
        thread = null
    }

    private fun done() {
        recognizer?.destroy(); recognizer = null
        _state.value = MicState.OFF
        // Give the mic back to the "Mouthy" listener.
        if (wakeWanted) main.postDelayed({ if (wakeWanted && _state.value == MicState.OFF) { wakeWanted = false; startWakeWord() } }, 400)
    }
}
