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

/** The phone's own text-to-speech engine, using the best available UK English voice. */
class AndroidTtsProvider(context: Context) : VoiceProvider {
    override val id = "android-tts"

    private val _status = MutableStateFlow(VoiceStatus(false, "Starting voice…"))
    override val status: StateFlow<VoiceStatus> = _status.asStateFlow()

    override var onFinished: ((String) -> Unit)? = null

    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { result ->
            if (result != TextToSpeech.SUCCESS) {
                _status.value = VoiceStatus(false, "No text-to-speech engine", "Install Google Speech Services from the Play Store.")
                return@TextToSpeech
            }
            val engine = tts ?: return@TextToSpeech
            val langResult = engine.setLanguage(Locale.UK)
            val ukVoice: Voice? = try {
                engine.voices
                    ?.filter { it.locale.language == "en" && it.locale.country == "GB" }
                    ?.sortedWith(
                        compareBy<Voice> { it.isNetworkConnectionRequired } // prefer offline
                            .thenByDescending { it.quality }
                    )
                    ?.firstOrNull()
            } catch (e: Exception) {
                null
            }
            ukVoice?.let { engine.setVoice(it) }
            val missing = langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED
            _status.value = if (missing && ukVoice == null) {
                VoiceStatus(true, "Default voice (UK English not installed)", "Download English (UK) in your phone's text-to-speech settings.")
            } else {
                val offline = ukVoice?.isNetworkConnectionRequired == false
                VoiceStatus(true, "UK English voice${ukVoice?.name?.let { " ($it)" } ?: ""}${if (offline) ", offline" else ""}")
            }
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { utteranceId?.let { onFinished?.invoke(it) } }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { utteranceId?.let { onFinished?.invoke(it) } }
                override fun onStop(utteranceId: String?, interrupted: Boolean) { utteranceId?.let { onFinished?.invoke(it) } }
            })
        }
    }

    override fun setDelivery(pitch: Float, rate: Float) {
        tts?.setPitch(pitch)
        tts?.setSpeechRate(rate)
    }

    override fun speak(text: String, utteranceId: String, interrupt: Boolean) {
        if (!_status.value.ready) return
        val params = Bundle()
        tts?.speak(text, if (interrupt) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, params, utteranceId)
    }

    override fun stop() { tts?.stop() }

    override fun isSpeaking(): Boolean = tts?.isSpeaking == true

    override fun shutdown() {
        tts?.shutdown()
        tts = null
    }
}
