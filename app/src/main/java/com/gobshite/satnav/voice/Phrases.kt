package com.gobshite.satnav.voice

/**
 * Everything the app says that can be known in advance, split into short pieces so the
 * natural voice can prepare them ahead of time and play them instantly while driving.
 */
object Phrases {
    fun distance(spoken: String) = "In $spoken,"
    fun limit(mph: Int) = "Speed limit $mph."
    fun doing(mph: Int) = "You're doing $mph."
    fun cameraIn(yards: Int) = "Speed camera in $yards yards."
    fun limitShort(mph: Int) = "Limit $mph."
    const val RECALCULATING = "Recalculating."
    const val ZONE_START = "Average speed check starts."
    const val ZONE_END = "End of average speed check."
    const val ZONE_OVER = "Your average speed is too high."
    const val POLICE = "Police reported ahead."
    const val VAN = "Mobile speed camera reported ahead."
    const val THANKS = "Thanks, reported."

    private val limits = listOf(10, 20, 30, 40, 50, 60, 70)

    val fixed: List<String> by lazy {
        val distances = (1..8).map { "${it * 50} yards" } +
            listOf("a quarter of a mile", "half a mile", "three quarters of a mile", "1 mile", "2 miles")
        distances.map(::distance) +
            limits.map(::limit) + limits.map(::limitShort) +
            (1..11).map { cameraIn(it * 50) } +
            listOf(RECALCULATING, ZONE_START, ZONE_END, ZONE_OVER, POLICE, VAN, THANKS) +
            com.gobshite.satnav.reports.ReportKind.entries.map { it.spoken } +
            (15..99).map(::doing)
    }
}
