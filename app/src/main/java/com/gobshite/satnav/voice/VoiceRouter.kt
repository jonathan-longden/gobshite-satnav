package com.gobshite.satnav.voice

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

enum class VoiceStyle(val label: String, val description: String) {
    REGIONAL("Quick", "Voices recorded from real British people. Fast, so best for directions."),
    MIXED("Mixed", "Natural voice for jokes (made in advance, so instant). Quick voice for directions."),
    NATURAL("Natural everything", "The most natural voice for everything. Warnings and directions are prepared in advance, so they play instantly."),
}

/**
 * Decides which engine says what:
 *  - live speech (directions, warnings): regional voice, or natural in NATURAL style
 *  - jokes: pre-rendered natural clips in MIXED/NATURAL style when ready, else live voice
 * Falls back to the phone's own voice whenever a downloaded voice isn't ready.
 */
class VoiceRouter(
    private val phone: AndroidTtsProvider,
    val regional: SherpaVoice,
    val natural: SherpaVoice,
    scope: CoroutineScope,
) : VoiceProvider {
    override val id = "router"

    private data class Config(val style: VoiceStyle, val regionalKey: String?, val naturalKey: String?)
    private val config = MutableStateFlow(Config(VoiceStyle.REGIONAL, null, null))

    private val _status = MutableStateFlow(phone.status.value)
    override val status: StateFlow<VoiceStatus> = _status
    override val voices: StateFlow<List<VoiceOption>> = phone.voices

    override var onFinished: ((String) -> Unit)? = null
        set(value) {
            field = value
            phone.onFinished = value
            regional.onFinished = value
            natural.onFinished = value
        }

    init {
        combine(phone.status, regional.status, natural.status, config) { p, r, n, c ->
            val base = when (liveFor(c, r, n)) {
                natural -> n
                regional -> r
                else -> p
            }
            // Explain any downloaded voice that isn't working, so it's never silent and never a mystery.
            val problem = listOfNotNull(
                r.error.takeIf { c.regionalKey != null },
                n.error.takeIf { c.naturalKey != null },
            ).firstOrNull()
            base.copy(error = base.error ?: problem)
        }.onEach { _status.value = it }.launchIn(scope)
    }

    private fun liveFor(c: Config, r: VoiceStatus, n: VoiceStatus): VoiceProvider = when {
        c.style == VoiceStyle.NATURAL && c.naturalKey != null && n.ready -> natural
        c.regionalKey != null && r.ready -> regional
        else -> phone
    }

    private val live: VoiceProvider get() = liveFor(config.value, regional.status.value, natural.status.value)

    /** Called by the view model whenever settings change. */
    fun configure(style: VoiceStyle, regionalKey: String?, naturalKey: String?, phoneVoice: String?) {
        android.util.Log.i("MM-VOICE", "configure style=$style regional=$regionalKey natural=$naturalKey")
        val rk = regionalKey?.takeIf { regional.isInstalled(it) }
        val nk = naturalKey?.takeIf { style != VoiceStyle.REGIONAL && natural.isInstalled(it) }
        config.value = Config(style, rk, nk)
        rk?.let { regional.load(it) }
        nk?.let { natural.load(it) }
        phone.selectVoice(phoneVoice)
    }

    @Volatile private var jokeLines: List<String> = emptyList()
    @Volatile private var routeLines: List<String> = emptyList()

    /** Pre-render jokes (and, in Natural style, every warning and direction) so they play instantly. */
    fun prerender(lines: List<String>) {
        jokeLines = lines
        queuePrerender(settleMs = 20_000)
    }

    /** A route was chosen: prepare its turn instructions first, straight away. */
    fun prerenderRoute(lines: List<String>) {
        routeLines = lines
        queuePrerender(settleMs = 0)
    }

    private fun queuePrerender(settleMs: Int) {
        val c = config.value
        if (c.naturalKey == null) return
        val all = if (c.style == VoiceStyle.NATURAL) routeLines + Phrases.fixed + jokeLines else jokeLines
        natural.prerender(all, settleMs)
    }

    override fun selectVoice(name: String?) {
        if (name != null && name.startsWith("piper:") && regional.isInstalled(name)) {
            configure(VoiceStyle.REGIONAL, name, null, null)
        } else {
            configure(VoiceStyle.REGIONAL, null, null, name)
        }
    }

    override fun speakParts(parts: List<String>, utteranceId: String, interrupt: Boolean, isJoke: Boolean) {
        val c = config.value
        val useClips = isJoke || c.style == VoiceStyle.NATURAL
        if (useClips && c.naturalKey != null && natural.status.value.ready && natural.playClips(parts, utteranceId, interrupt)) {
            android.util.Log.i("MM-VOICE", "clips ${c.naturalKey} style=${c.style}"); return
        }
        val l = live
        android.util.Log.i("MM-VOICE", "live ${if (l === regional) "regional ${regional.loadedKey}" else if (l === natural) "natural ${natural.loadedKey}" else "PHONE"} style=${c.style} wanted=${c.regionalKey}")
        l.speak(parts.joinToString(" "), utteranceId, interrupt)
    }

    override fun setDelivery(pitch: Float, rate: Float) = live.setDelivery(pitch, rate)
    override fun speak(text: String, utteranceId: String, interrupt: Boolean) = live.speak(text, utteranceId, interrupt)
    override fun stop() { phone.stop(); regional.stop(); natural.stop() }
    override fun isSpeaking(): Boolean = phone.isSpeaking() || regional.isSpeaking() || natural.isSpeaking()
    override fun shutdown() { phone.shutdown(); regional.shutdown(); natural.shutdown() }
}
