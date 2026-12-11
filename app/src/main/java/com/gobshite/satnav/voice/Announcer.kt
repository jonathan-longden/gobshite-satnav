package com.gobshite.satnav.voice

import java.util.concurrent.atomic.AtomicLong

enum class Priority { COMEDY, NAVIGATION, SAFETY }

/**
 * Single gate for everything spoken.
 *  - SAFETY interrupts anything except other SAFETY.
 *  - NAVIGATION interrupts COMEDY, queues behind SAFETY.
 *  - COMEDY never interrupts and is silently dropped if anything else is speaking/queued.
 */
class Announcer(private val provider: VoiceProvider) {
    private val counter = AtomicLong()
    private val pending = LinkedHashMap<String, Priority>()

    @Volatile var enabled: Boolean = true
    @Volatile var personality: Personality = Personality.GRUMPY_NORTHERN

    init {
        provider.onFinished = { id -> synchronized(pending) { pending.remove(id) } }
    }

    private fun highestPending(): Priority? = synchronized(pending) { pending.values.maxOrNull() }

    /** Returns true if the line was accepted for speaking. */
    fun say(text: String, priority: Priority, followUp: Boolean = false): Boolean =
        sayParts(listOf(text), priority, followUp, isJoke = false)

    fun sayParts(parts: List<String>, priority: Priority, followUp: Boolean = false, isJoke: Boolean = priority == Priority.COMEDY): Boolean {
        val text = parts.joinToString(" ")
        if (!enabled || text.isBlank()) return false
        if (!provider.status.value.ready) return false
        val current = highestPending()
        if (priority == Priority.COMEDY) {
            // A follow-up quip may queue directly behind the single warning it reacts to,
            // but never behind a backlog and never interrupting.
            val backlog = synchronized(pending) { pending.size }
            val allowed = if (followUp) backlog <= 1 else current == null && !provider.isSpeaking()
            if (!allowed) return false
        }

        val interrupt = current != null && current < priority
        val id = "u${counter.incrementAndGet()}"
        synchronized(pending) {
            if (interrupt) pending.clear()
            pending[id] = priority
        }
        // Safety and navigation use a neutral, clear delivery; comedy gets the personality's.
        if (priority == Priority.COMEDY) provider.setDelivery(personality.pitch, personality.rate)
        else provider.setDelivery(1.0f, 1.0f)
        provider.speakParts(parts, id, interrupt, isJoke)
        return true
    }

    fun stopAll() {
        synchronized(pending) { pending.clear() }
        provider.stop()
    }
}
