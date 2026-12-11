package com.gobshite.satnav.voice

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * The phone's own text-to-speech engine.
 *
 * Voice choice matters a lot: on Google's engine the "network" en-GB voices are the natural,
 * neural-sounding ones; the offline "local" voices sound noticeably robotic. We default to
 * the highest-quality UK voice, preferring natural (online) voices. If there's no signal,
 * Google's engine falls back to an offline voice by itself.
 */
class AndroidTtsProvider(context: Context) : VoiceProvider {
    override val id = "android-tts"

    private val _status = MutableStateFlow(VoiceStatus(false, "Starting voice…"))
    override val status: StateFlow<VoiceStatus> = _status.asStateFlow()

    private val _voices = MutableStateFlow<List<VoiceOption>>(emptyList())
    override val voices: StateFlow<List<VoiceOption>> = _voices.asStateFlow()

    override var onFinished: ((String) -> Unit)? = null

    private var tts: TextToSpeech? = null
    private var ukVoices: List<Voice> = emptyList()
    private var requested: String? = null
    private var engineName: String = ""
    @Volatile private var initialised = false

    init {
        tts = TextToSpeech(context.applicationContext) { result ->
            if (result != TextToSpeech.SUCCESS) {
                _status.value = VoiceStatus(false, "No text-to-speech engine", "Install \"Speech Recognition & Synthesis by Google\" from the Play Store.")
                return@TextToSpeech
            }
            val engine = tts ?: return@TextToSpeech
            engine.setLanguage(Locale.UK)
            engine.setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            engineName = runCatching { engine.defaultEngine }.getOrNull().orEmpty()
            ukVoices = runCatching {
                engine.voices.orEmpty()
                    .filter { it.locale.language == "en" && it.locale.country == "GB" }
                    .filter { !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
                    .sortedWith(
                        compareByDescending<Voice> { it.quality }
                            .thenByDescending { it.isNetworkConnectionRequired } // network voices sound more natural
                            .thenBy { it.name }
                    )
            }.getOrDefault(emptyList())
            _voices.value = ukVoices.mapIndexed { i, v -> v.toOption(i + 1) }
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { utteranceId?.let { onFinished?.invoke(it) } }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { utteranceId?.let { onFinished?.invoke(it) } }
                override fun onStop(utteranceId: String?, interrupted: Boolean) { utteranceId?.let { onFinished?.invoke(it) } }
            })
            initialised = true
            applyVoice()
        }
    }

    private fun Voice.toOption(n: Int): VoiceOption {
        val natural = quality >= Voice.QUALITY_HIGH || isNetworkConnectionRequired
        val kind = if (isNetworkConnectionRequired) "natural · needs internet" else if (natural) "natural · offline" else "basic · offline"
        return VoiceOption(name = name, label = "UK voice $n ($kind)", natural = natural, needsInternet = isNetworkConnectionRequired)
    }

    override fun selectVoice(name: String?) {
        requested = name
        applyVoice()
    }

    private fun applyVoice() {
        val engine = tts ?: return
        if (!initialised) return
        val chosen = requested?.let { n -> ukVoices.firstOrNull { it.name == n } } ?: ukVoices.firstOrNull()
        chosen?.let { engine.setVoice(it) }
        val option = chosen?.let { c -> _voices.value.firstOrNull { it.name == c.name } }
        val googleEngine = engineName.contains("google", ignoreCase = true)
        val hint = when {
            ukVoices.isEmpty() -> "No UK English voice installed. Open your phone's text-to-speech settings and download English (United Kingdom)."
            !googleEngine -> "For the most natural voice, set \"Speech Services by Google\" as your preferred text-to-speech engine."
            option != null && !option.natural -> "Only basic voices found. In text-to-speech settings, download English (UK) voice data for a more natural voice."
            else -> null
        }
        _status.value = VoiceStatus(
            ready = true,
            voiceDescription = option?.label ?: "Phone's default voice",
            error = hint,
            currentVoice = chosen?.name,
        )
    }

    override fun setDelivery(pitch: Float, rate: Float) {
        tts?.setPitch(pitch)
        tts?.setSpeechRate(rate)
    }

    override fun speak(text: String, utteranceId: String, interrupt: Boolean) {
        if (!_status.value.ready) return
        tts?.speak(text, if (interrupt) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, Bundle(), utteranceId)
    }

    override fun stop() { tts?.stop() }

    override fun isSpeaking(): Boolean = tts?.isSpeaking == true

    override fun shutdown() {
        tts?.shutdown()
        tts = null
    }
}
