package com.gobshite.satnav.roaddata

/**
 * A road speed limit and how much we trust it. We never invent a number:
 * if the map data doesn't say, it's Unknown.
 */
sealed interface SpeedLimit {
    /** The road is explicitly tagged with a limit in mph. */
    data class Verified(val mph: Int) : SpeedLimit

    /** Derived from a UK national-limit tag or road class (car limits). */
    data class Implied(val mph: Int, val reason: String) : SpeedLimit

    data object Unknown : SpeedLimit

    val mphOrNull: Int?
        get() = when (this) {
            is Verified -> mph
            is Implied -> mph
            Unknown -> null
        }
}

object SpeedLimitParser {
    private val mphRegex = Regex("""^\s*(\d{1,3})\s*mph\s*$""", RegexOption.IGNORE_CASE)

    /** UK national-limit codes, cars only. Vans/towing/HGVs have lower limits. */
    private val nationalLimits = mapOf(
        "gb:nsl_single" to (60 to "National limit, single carriageway"),
        "gb:nsl_dual" to (70 to "National limit, dual carriageway"),
        "gb:motorway" to (70 to "Motorway national limit"),
        "gb:nsl_restricted" to (30 to "Restricted road (street lights)"),
        "uk:nsl_single" to (60 to "National limit, single carriageway"),
        "uk:nsl_dual" to (70 to "National limit, dual carriageway"),
        "uk:motorway" to (70 to "Motorway national limit"),
    )

    fun parse(tags: Map<String, String>): SpeedLimit {
        val raw = tags["maxspeed"]?.trim()
        if (raw != null) {
            mphRegex.matchEntire(raw)?.let { m ->
                val v = m.groupValues[1].toInt()
                if (v in 5..90) return SpeedLimit.Verified(v)
            }
            nationalLimits[raw.lowercase()]?.let { (mph, why) -> return SpeedLimit.Implied(mph, why) }
            // Plain numbers in OSM mean km/h; in the UK that is almost always a tagging
            // mistake, so we refuse to guess.
            return SpeedLimit.Unknown
        }
        val type = tags["maxspeed:type"]?.trim()?.lowercase() ?: tags["source:maxspeed"]?.trim()?.lowercase()
        if (type != null) {
            nationalLimits[type]?.let { (mph, why) -> return SpeedLimit.Implied(mph, why) }
        }
        if (tags["highway"] == "motorway") {
            return SpeedLimit.Implied(70, "Motorway national limit")
        }
        return SpeedLimit.Unknown
    }
}
