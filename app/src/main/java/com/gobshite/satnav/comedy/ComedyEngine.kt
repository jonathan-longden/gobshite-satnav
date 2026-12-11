package com.gobshite.satnav.comedy

import com.gobshite.satnav.voice.Personality
import kotlin.random.Random

/**
 * Picks a contextual line for a situation, respecting filter level and darkness, avoiding
 * recent repeats, and mixing personality-specific lines with generic ones.
 */
class ComedyEngine(private val random: Random = Random.Default) {
    private val recent = ArrayDeque<String>()

    fun line(
        situation: Situation,
        personality: Personality,
        level: ComedyLevel,
        darkness: Int,
    ): String? {
        val generic = ComedyLibrary.lines[situation].orEmpty()
            .filter { it.level.rank <= level.rank && it.dark <= darkness }
            .map { it.text }
        // Personality lines are written clean/cheeky, except a few with "bloody"/"numpty".
        val own = personality.lines[situation].orEmpty()
            .filter { level.rank >= ComedyLevel.SWEARY.rank || !it.contains("bloody", ignoreCase = true) }

        val fresh = { list: List<String> -> list.filterNot { it in recent }.ifEmpty { list } }
        val pick: String? = when {
            own.isNotEmpty() && (generic.isEmpty() || random.nextFloat() < 0.6f) -> fresh(own).random(random)
            generic.isNotEmpty() -> {
                val base = fresh(generic).random(random)
                if (random.nextFloat() < 0.5f) "${personality.openers.random(random)} $base" else base
            }
            else -> null
        }
        pick?.let {
            recent.addLast(it)
            if (recent.size > 25) recent.removeFirst()
        }
        return pick
    }

    fun chatterDue(nowMs: Long, lastComedyMs: Long, frequency: JokeFrequency): Boolean {
        if (frequency == JokeFrequency.OFF) return false
        if (nowMs - lastComedyMs < frequency.minGapMs) return false
        return random.nextFloat() < 0.35f
    }
}
