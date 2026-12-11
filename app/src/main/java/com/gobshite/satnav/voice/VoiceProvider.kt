package com.gobshite.satnav.voice

import kotlinx.coroutines.flow.StateFlow

data class VoiceStatus(
    val ready: Boolean,
    /** Human-readable description of the actual voice in use, e.g. "Google en-GB voice (offline)". */
    val voiceDescription: String,
    val error: String? = null,
)

/**
 * Anything that can speak. Android's built-in TTS today; recorded voice packs or a cloud
 * neural voice provider can be added later without touching the rest of the app.
 */
interface VoiceProvider {
    val id: String
    val status: StateFlow<VoiceStatus>

    /** Called with the utterance id when an utterance finishes or is stopped. */
    var onFinished: ((String) -> Unit)?

    fun setDelivery(pitch: Float, rate: Float)
    fun speak(text: String, utteranceId: String, interrupt: Boolean)
    fun stop()
    fun isSpeaking(): Boolean
    fun shutdown()
}
