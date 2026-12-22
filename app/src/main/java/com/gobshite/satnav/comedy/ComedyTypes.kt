package com.gobshite.satnav.comedy

enum class Situation {
    JOURNEY_START, CHATTER, OVER_LIMIT, CAMERA, LIMIT_DROP, TRAFFIC_STOP,
    // Used from Stage 4/5 when routing and roadworks data arrive.
    MISSED_TURN, ROADWORKS, ARRIVAL,
}

enum class ComedyLevel(val label: String, val rank: Int, val description: String) {
    CLEAN("Clean", 0, "Sarcastic but no swearing"),
    CHEEKY("Cheeky", 1, "Insults, innuendo, no swearing"),
    SWEARY("Sweary", 2, "Bloody, bollocks, the classics"),
    UNFILTERED("Unfiltered", 3, "Full British vocabulary. Adults only."),
}

enum class JokeFrequency(val label: String, val minGapMs: Long) {
    OFF("Off", Long.MAX_VALUE),
    RARE("Rare", 8 * 60_000L),
    NORMAL("Normal", 4 * 60_000L),
    OFTEN("Often", 90_000L),
    NONSTOP("Non-stop gob", 45_000L),
}

/** [dark] 0 = none, 3 = bleak. A line is only used if dark <= the user's darkness setting. */
data class ComedyLine(val text: String, val level: ComedyLevel = ComedyLevel.CLEAN, val dark: Int = 0)
