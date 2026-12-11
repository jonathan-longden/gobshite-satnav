package com.gobshite.satnav.voice

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * Sends speech to whichever engine the user picked: a downloaded British neural voice
 * ("piper:<id>") or the phone's own text-to-speech.
 */
class VoiceRouter(
    private val phone: AndroidTtsProvider,
    val piper: PiperVoiceProvider,
    scope: CoroutineScope,
) : VoiceProvider {
    override val id = "router"

    private val usePiper = MutableStateFlow(false)
    private val _status = MutableStateFlow(phone.status.value)
    override val status: StateFlow<VoiceStatus> = _status
    override val voices: StateFlow<List<VoiceOption>> = phone.voices

    override var onFinished: ((String) -> Unit)? = null
        set(value) {
            field = value
            phone.onFinished = value
            piper.onFinished = value
        }

    init {
        combine(phone.status, piper.status, usePiper) { p, n, useN ->
            when {
                !useN -> p
                n.ready -> n
                // Regional voice not working: keep talking with the phone voice, and say why.
                else -> p.copy(error = n.error ?: n.voiceDescription, voiceDescription = "Phone voice (regional voice not ready)")
            }
        }
            .onEach { _status.value = it }
            .launchIn(scope)
    }

    private val current: VoiceProvider get() = if (usePiper.value && piper.status.value.ready) piper else phone

    override fun selectVoice(name: String?) {
        if (name != null && name.startsWith("piper:") && piper.isInstalled(name)) {
            if (!usePiper.value) phone.stop()
            usePiper.value = true
            piper.load(name)
        } else {
            if (usePiper.value) piper.stop()
            usePiper.value = false
            phone.selectVoice(name?.takeUnless { it.startsWith("piper:") })
        }
    }

    override fun setDelivery(pitch: Float, rate: Float) = current.setDelivery(pitch, rate)
    override fun speak(text: String, utteranceId: String, interrupt: Boolean) = current.speak(text, utteranceId, interrupt)
    override fun stop() = current.stop()
    override fun isSpeaking(): Boolean = current.isSpeaking()
    override fun shutdown() { phone.shutdown(); piper.shutdown() }
}
