package com.gobshite.satnav.comedy

import com.gobshite.satnav.voice.Personality
import kotlin.random.Random

/**
 * Picks a contextual line for a situation, respecting filter level and darkness, avoiding
 * recent repeats, and mixing personality-specific lines with generic ones.
 */
class ComedyEngine(private val random: Random = Random.Default) {
    private val recent = ArrayDeque<String>()

    fun line(situation: Situation, personality: Personality, level: ComedyLevel, darkness: Int): String? =
        lineParts(situation, personality, level, darkness)?.joinToString(" ")

    /** Every line this personality could say at these settings (for pre-rendering). */
    fun allLines(personality: Personality, level: ComedyLevel, darkness: Int): List<String> {
        val ok = { it: ComedyLine -> it.level.rank <= level.rank && it.dark <= darkness }
        if (personality == Personality.MOUTHY) return (MouthyLines.openers + MouthyLines.lines.values.flatten().filter(ok).map { it.text }).distinct()
        val generic = (ComedyLibrary.lines.values.flatten() + ComedyExtra.lines.values.flatten()).filter(ok).map { it.text }
        val own = personality.lines.values.flatten()
            .filter { level.rank >= ComedyLevel.SWEARY.rank || !it.contains("bloody", ignoreCase = true) } +
            ComedyExtra.byCharacter[personality].orEmpty().values.flatten().filter(ok).map { it.text }
        return (personality.openers + own + generic).distinct()
    }

    /** A line as [opener, joke] or [joke]. */
    fun lineParts(
        situation: Situation,
        personality: Personality,
        level: ComedyLevel,
        darkness: Int,
    ): List<String>? {
        val ok = { it: ComedyLine -> it.level.rank <= level.rank && it.dark <= darkness }
        val fresh = { list: List<String> -> list.filterNot { it in recent }.ifEmpty { list } }
        if (personality == Personality.MOUTHY) {
            // Ruder and darker lines get picked more often: that's the point of him.
            val pool = MouthyLines.lines[situation].orEmpty().filter(ok).filterNot { it.text in recent }
                .ifEmpty { MouthyLines.lines[situation].orEmpty().filter(ok) }
            if (pool.isEmpty()) return null
            val weights = pool.map { 1.0 + it.level.rank * 0.6 + it.dark * 0.5 }
            var r = random.nextDouble() * weights.sum()
            val pickLine = (pool.withIndex().firstOrNull { (i, _) -> r -= weights[i]; r <= 0 }?.value ?: pool.last()).text
            recent.addLast(pickLine); if (recent.size > 60) recent.removeFirst()
            return listOf(pickLine)
        }
        val generic = (ComedyLibrary.lines[situation].orEmpty() + ComedyExtra.lines[situation].orEmpty())
            .filter(ok).map { it.text }
        // Personality lines are written clean/cheeky, except a few with "bloody"/"numpty".
        val own = personality.lines[situation].orEmpty()
            .filter { level.rank >= ComedyLevel.SWEARY.rank || !it.contains("bloody", ignoreCase = true) } +
            ComedyExtra.byCharacter[personality]?.get(situation).orEmpty().filter(ok).map { it.text }

        val pick: List<String>? = when {
            own.isNotEmpty() && (generic.isEmpty() || random.nextFloat() < 0.6f) -> listOf(fresh(own).random(random))
            generic.isNotEmpty() -> {
                val base = fresh(generic).random(random)
                if (random.nextFloat() < 0.5f) listOf(personality.openers.random(random), base) else listOf(base)
            }
            else -> null
        }
        pick?.last()?.let {
            recent.addLast(it)
            if (recent.size > 60) recent.removeFirst()
        }
        return pick
    }

    fun chatterDue(nowMs: Long, lastComedyMs: Long, frequency: JokeFrequency): Boolean {
        if (frequency == JokeFrequency.OFF) return false
        if (nowMs - lastComedyMs < frequency.minGapMs) return false
        return random.nextFloat() < 0.7f
    }
}
