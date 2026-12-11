package com.gobshite.satnav.voice

import kotlinx.coroutines.flow.StateFlow

data class VoiceStatus(
    val ready: Boolean,
    /** Human-readable description of the actual voice in use. */
    val voiceDescription: String,
    val error: String? = null,
    /** Name of the voice currently in use, if known. */
    val currentVoice: String? = null,
)

/** One selectable voice on the device. */
data class VoiceOption(
    val name: String,
    val label: String,
    val natural: Boolean,
    val needsInternet: Boolean,
)

/**
 * Anything that can speak. Android's built-in TTS today; recorded voice packs or a cloud
 * neural voice provider can be added later without touching the rest of the app.
 */
interface VoiceProvider {
    val id: String
    val status: StateFlow<VoiceStatus>
    val voices: StateFlow<List<VoiceOption>>

    /** Called with the utterance id when an utterance finishes or is stopped. */
    var onFinished: ((String) -> Unit)?

    /** null = pick the most natural UK voice automatically. */
    fun selectVoice(name: String?)
    fun setDelivery(pitch: Float, rate: Float)
    fun speak(text: String, utteranceId: String, interrupt: Boolean)

    /** Speak a line made of parts (e.g. opener + joke). Jokes may use pre-rendered clips. */
    fun speakParts(parts: List<String>, utteranceId: String, interrupt: Boolean, isJoke: Boolean) =
        speak(parts.joinToString(" "), utteranceId, interrupt)
    fun stop()
    fun isSpeaking(): Boolean
    fun shutdown()
}
