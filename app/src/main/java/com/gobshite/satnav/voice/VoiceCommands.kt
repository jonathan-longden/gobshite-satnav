package com.gobshite.satnav.voice

import com.gobshite.satnav.reports.ReportKind

/** What the driver asked for. */
sealed interface VoiceCommand {
    data class Report(val kind: ReportKind) : VoiceCommand
    data class GoTo(val place: String) : VoiceCommand
    data object Start : VoiceCommand
    data object Cancel : VoiceCommand
    data object Joke : VoiceCommand
    data object ShutUp : VoiceCommand
    data object Talk : VoiceCommand
    data object WhereAmI : VoiceCommand
    data object HowLong : VoiceCommand
    data object Unknown : VoiceCommand
}

object VoiceCommands {
    private val reportWords: List<Pair<ReportKind, List<String>>> = listOf(
        ReportKind.MOBILE_CAMERA to listOf("speed van", "camera van", "mobile camera", "speed camera", "speed trap", "laser gun", "camera"),
        ReportKind.POLICE to listOf("police", "cops", "copper", "coppers", "old bill", "plod", "feds", "pigs", "police car"),
        ReportKind.ACCIDENT to listOf("accident", "crash", "collision", "smash", "pile up", "pile-up"),
        ReportKind.TRAFFIC to listOf("traffic", "jam", "queue", "queuing", "standstill", "congestion", "tailback"),
        ReportKind.ROADWORKS to listOf("roadworks", "road works", "roadwork", "cones", "temporary lights", "lane closed", "road closed"),
        ReportKind.FLOOD to listOf("flood", "flooding", "flooded", "standing water", "deep water"),
        ReportKind.BREAKDOWN to listOf("breakdown", "broken down", "broke down", "broken-down", "stranded car", "hazard lights"),
        ReportKind.DEBRIS to listOf("debris", "rubbish", "something in the road", "object", "tyre in the road", "mattress", "junk"),
        ReportKind.POTHOLE to listOf("pothole", "pot hole", "pot-hole", "potholes", "hole in the road"),
        ReportKind.ICE to listOf("ice", "icy", "black ice", "frost", "frosty", "slippy", "slippery"),
        ReportKind.ANIMAL to listOf("animal", "deer", "sheep", "cow", "cows", "horse", "horses", "dog", "fox", "badger", "pheasant", "cat"),
    )

    private val goTo = Regex(
        """^(?:(?:can you |could you |please |right |ok |okay |oi |hey )*)?(?:take me to|take us to|navigate to|go to|drive to|directions to|get me to|get us to|head to|route to|i want to go to|i need to go to|let's go to|lets go to|we're going to|find)\s+(.+)$""",
    )

    fun parse(raw: String): VoiceCommand {
        val t = " " + raw.lowercase()
            .replace(Regex("""\b(oi|hey|ok|okay)?\s*(mouthy|mouthie|mouthey|mouth he|mousey)\b[,!.]?"""), " ")
            .replace(Regex("""[^\p{L}\p{N}' -]"""), " ")
            .replace(Regex("""\s+"""), " ").trim() + " "
        fun has(vararg words: String) = words.any { t.contains(" $it ") }

        if (has("shut up", "be quiet", "quiet", "shush", "zip it", "stop talking", "pipe down", "give it a rest")) return VoiceCommand.ShutUp
        if (has("cancel", "stop navigation", "stop navigating", "end route", "end navigation", "stop the route", "forget it", "never mind", "nevermind")) return VoiceCommand.Cancel
        if (has("go", "yes", "yeah", "yep", "start", "let's go", "lets go", "go on", "do it", "aye", "start navigation") && t.trim().split(" ").size <= 3) return VoiceCommand.Start

        val reporting = has("report", "reporting", "there's", "theres", "there is", "there are", "watch out", "mark", "drop a", "flag")
            || has("at my location", "here", "right here", "ahead", "on the road")
        val kind = reportWords.firstOrNull { (_, words) -> words.any { has(it) } }?.first
        if (kind != null && (reporting || t.trim().split(" ").size <= 3)) return VoiceCommand.Report(kind)

        goTo.find(t.trim())?.let { m ->
            val place = m.groupValues[1].trim().removeSuffix(" please").trim()
            if (place.isNotBlank()) return VoiceCommand.GoTo(place)
        }
        if (has("joke", "make me laugh", "say something funny", "cheer me up", "entertain me")) return VoiceCommand.Joke
        if (has("talk to me", "say something", "chat", "i'm bored", "im bored", "keep me company")) return VoiceCommand.Talk
        if (has("where am i", "where are we", "what road", "which road", "what road is this")) return VoiceCommand.WhereAmI
        if (has("how long", "how far", "eta", "when will we", "when do we", "are we nearly there", "are we there yet", "time left")) return VoiceCommand.HowLong
        return VoiceCommand.Unknown
    }

    /** Mouthy's replies. [sweary] follows the comedy setting. */
    fun reply(key: String, sweary: Boolean): String {
        val clean = mapOf(
            "what" to listOf("What?", "Go on then.", "Yes, your majesty?", "What now?"),
            "unknown" to listOf("Didn't catch that. Speak up, mumbles.", "No idea what you just said.", "Try that again in English."),
            "nothing" to listOf("I didn't hear anything.", "Say something then."),
            "reported" to listOf("Done. Reported. Look at you, a public service.", "Reported. Other drivers owe you one."),
            "shutup" to listOf("Fine. I'll keep my jokes to myself for half an hour. Directions only.", "Charming. Jokes off for thirty minutes."),
            "cancel" to listOf("Route cancelled. Where are we going then? Nowhere, apparently.", "Cancelled. Make your mind up."),
            "nonav" to listOf("We're not going anywhere yet. Tell me where to go.", "No route on. Say take me to, and a place."),
            "noplace" to listOf("Couldn't find that anywhere. Try a postcode.", "Never heard of it. Try a postcode."),
        )
        val rude = mapOf(
            "what" to listOf("What?", "What now, dickhead?", "Go on then, spit it out.", "Yes, your fucking majesty?"),
            "unknown" to listOf("Didn't catch that. Speak up, you mumbling bastard.", "No idea what you just said. Try English."),
            "nothing" to listOf("I didn't hear a fucking thing.", "Say something then, knobhead."),
            "reported" to listOf("Done. Reported. Look at you, a proper grass.", "Reported. Other drivers owe you a pint."),
            "shutup" to listOf("Fine. I'll shut my gob for half an hour. Directions only, you miserable sod.", "Charming. Jokes off for thirty minutes. Twat."),
            "cancel" to listOf("Route cancelled. Make your bloody mind up.", "Cancelled. Waste of my fucking time, that."),
            "nonav" to listOf("We're not going anywhere, genius. Tell me where to go.", "No route on, dickhead. Say take me to, and a place."),
            "noplace" to listOf("Couldn't find that anywhere. Try a postcode, smart arse.", "Never heard of it. Try a postcode."),
        )
        return ((if (sweary) rude else clean)[key] ?: listOf("Right.")).random()
    }
}
