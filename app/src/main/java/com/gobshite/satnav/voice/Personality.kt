package com.gobshite.satnav.voice

import com.gobshite.satnav.comedy.Situation

/**
 * A voice personality. Honest by design: every personality is a SCRIPT STYLE (wording,
 * slang, attitude) spoken by whatever UK English voice the phone has. None of them is an
 * authentic regional accent unless a real accent voice pack is plugged in later.
 *
 * pitch/rate give each one a slightly different delivery on the same voice.
 */
enum class Personality(
    val displayName: String,
    /** VCTK speaker id used from the regional voices pack. */
    val speaker: String,
    /** Who that speaker is, shown in the UI. */
    val speakerDescription: String,
    /** Kokoro British voice used in Natural/Mixed styles. */
    val naturalVoice: String,
    val tagline: String,
    val pitch: Float,
    val rate: Float,
    val openers: List<String>,
    val lines: Map<Situation, List<String>>,
) {
    GRUMPY_NORTHERN(
        "Grumpy Northern bloke", "p287", "a man from York", "bm_george", "Has seen it all. Liked none of it.", 0.95f, 0.97f,
        listOf("Right.", "Typical.", "Don't start."),
        mapOf(
            Situation.CHATTER to listOf(
                "Forty years I've been doing this. Nobody ever says thank you.",
                "In my day we had maps. Paper ones. And we liked it.",
                "I'm not saying you're a bad driver. I'm just not saying you're a good one.",
            ),
            Situation.OVER_LIMIT to listOf("Slow down. I'm not paying your fine."),
            Situation.TRAFFIC_STOP to listOf("Traffic. Course there is. Course there bloody is."),
        ),
    ),
    YORKSHIRE(
        "Yorkshire", "p270", "a man from Yorkshire", "bm_lewis", "Says what it thinks. Thinks you're daft.", 0.98f, 0.97f,
        listOf("Ey up.", "Now then.", "By 'eck."),
        mapOf(
            Situation.CHATTER to listOf(
                "You're driving like petrol's free. It's not. I checked.",
                "Put the kettle on when we get there, I'm parched.",
                "I've seen faster queues at a brass band tea interval.",
            ),
            Situation.OVER_LIMIT to listOf("Steady on, you're not on a rally stage."),
        ),
    ),
    SCOTTISH(
        "Scottish", "p285", "a man from Edinburgh", "bm_george", "Weather-hardened. Patience thin.", 0.98f, 1.0f,
        listOf("Och.", "Right, pal.", "Aye, well."),
        mapOf(
            Situation.CHATTER to listOf(
                "It's no' raining. Give it ten minutes.",
                "I've seen glaciers wi' more urgency than this traffic.",
            ),
            Situation.OVER_LIMIT to listOf("Ease aff the pedal, ya numpty."),
        ),
    ),
    GEORDIE(
        "Geordie", "p286", "a man from Newcastle", "bm_lewis", "Cheerful. Loud. Probably no coat.", 1.02f, 1.02f,
        listOf("Howay man.", "Why aye.", "Haddaway."),
        mapOf(
            Situation.CHATTER to listOf(
                "I've had pints quicker than this journey, like.",
                "It's only a bit nippy. Windows down, man.",
            ),
            Situation.OVER_LIMIT to listOf("Calm doon, man, the road's not gannin' anywhere."),
        ),
    ),
    SCOUSE(
        "Scouse", "p278", "a man from Cheshire (no Liverpool speaker in the recordings)", "bm_lewis", "Quick wit, quicker opinions.", 1.02f, 1.05f,
        listOf("Calm down, calm down.", "Ey, la.", "Sound."),
        mapOf(
            Situation.CHATTER to listOf(
                "This traffic's proper boss. I'm being sarcastic, la.",
                "Nice motor. Shame about who's driving it.",
            ),
            Situation.OVER_LIMIT to listOf("Ease off, la, it's not a race."),
        ),
    ),
    COCKNEY(
        "Cockney", "p243", "a man from London", "bm_george", "Market-stall patter, satnav prices.", 1.0f, 1.05f,
        listOf("Blimey.", "Oi oi.", "Leave it out."),
        mapOf(
            Situation.CHATTER to listOf(
                "Have a butcher's at this traffic. Diabolical.",
                "I wouldn't drive like that, but then I ain't got arms, have I.",
            ),
            Situation.OVER_LIMIT to listOf("Slow down, guv, this ain't Brands Hatch."),
        ),
    ),
    BRUMMIE(
        "Brummie", "p256", "a man from Birmingham", "bm_lewis", "Laid back. Lost on Spaghetti Junction.", 0.98f, 0.97f,
        listOf("Alright, bab.", "Tara-a-bit.", "Ow am ya."),
        mapOf(
            Situation.CHATTER to listOf(
                "This roundabout's got more exits than I've got excuses, bab.",
                "Fancy a cob when we get there? I fancy a cob.",
            ),
            Situation.OVER_LIMIT to listOf("Ease up, bab, you'll have us in a hedge."),
        ),
    ),
    NOTTINGHAM_CHAV(
        "Nottingham chav", "p259", "a man from Nottingham", "bm_lewis", "Tracksuit, attitude, allergic to indicators.", 1.02f, 1.05f,
        listOf("Ay up me duck.", "Yer what?", "Bruv.", "Oi oi."),
        mapOf(
            Situation.CHATTER to listOf(
                "This traffic's well peak, me duck.",
                "Is that a Greggs? Pull over, I'm starvin'.",
                "Proper mardy driving that, innit.",
                "Bare roundabouts round 'ere, fam. Every single one of 'em.",
                "Turn the bass up. Not for me, for the street.",
            ),
            Situation.OVER_LIMIT to listOf(
                "Slow down bruv, you ain't in Fast and Furious.",
                "Easy, me duck. Points on your licence ain't a flex.",
            ),
            Situation.CAMERA to listOf("Camera, me duck. Don't be a donut."),
            Situation.TRAFFIC_STOP to listOf("We've been sat 'ere longer than the queue at Goose Fair."),
            Situation.MISSED_TURN to listOf("Bruv. That was the turn. Yer what? Yeah. That one."),
            Situation.ARRIVAL to listOf("We're 'ere, me duck. Mint."),
        ),
    ),
    WELSH(
        "Welsh", "p232", "a man from Southern England (no Welsh speaker in the recordings)", "bm_george", "Sing-song, with a sting.", 1.02f, 1.0f,
        listOf("Duw duw.", "Tidy.", "Now then, butt."),
        mapOf(
            Situation.CHATTER to listOf(
                "We'll be there now in a minute. Which means never, obviously.",
                "Lovely hills round here. Shame you're not looking at them.",
            ),
            Situation.OVER_LIMIT to listOf("Slow down, butt, the hills aren't going anywhere."),
        ),
    ),
    ESSEX(
        "Essex", "p274", "a man from Essex", "bm_lewis", "Glam, dramatic, judging your trainers.", 1.05f, 1.05f,
        listOf("Shut up!", "Oh my god.", "Babe."),
        mapOf(
            Situation.CHATTER to listOf(
                "This motor deserves a better driver. Just saying, babe.",
                "Is that a pothole or my career? Both, probably.",
            ),
            Situation.OVER_LIMIT to listOf("Babe. Speed limit. Literally."),
        ),
    ),
    MANCHESTER(
        "Manchester", "p236", "a woman from Manchester (only women from Manchester in the recordings)", "bf_emma", "Swaggering. Damp.", 1.0f, 1.02f,
        listOf("Our kid.", "Mint.", "Sound as a pound."),
        mapOf(
            Situation.CHATTER to listOf(
                "It's raining. In Manchester. Who knew.",
                "Mad for it. The traffic, I mean. It's mad for it.",
            ),
            Situation.OVER_LIMIT to listOf("Calm it, our kid, you're not late for the match."),
        ),
    ),
    WEST_COUNTRY(
        "West Country", "p239", "a woman from South-West England", "bf_isabella", "Unhurried. Deeply unbothered.", 0.98f, 0.94f,
        listOf("Alright, my lover.", "Proper job.", "Ooh, arr."),
        mapOf(
            Situation.CHATTER to listOf(
                "We'll get there dreckly. Probably.",
                "Stuck behind a tractor? That's not traffic, that's culture.",
            ),
            Situation.OVER_LIMIT to listOf("Steady on, my lover, you'll frighten the cows."),
        ),
    ),
    POSH_ENGLISH(
        "Posh English", "p226", "a man from Surrey", "bm_george", "Disappointed in you, frightfully.", 1.0f, 0.96f,
        listOf("I say.", "Good heavens.", "Oh, splendid."),
        mapOf(
            Situation.CHATTER to listOf(
                "One does find the A-roads frightfully common.",
                "Mummy would be appalled at this lane discipline.",
            ),
            Situation.OVER_LIMIT to listOf("Do decelerate, darling. Penalty points are terribly vulgar."),
        ),
    );

    /** Plain statement of what the user actually hears. Shown in the UI. */
    val honestyNote: String
        get() = "Voice recorded from $speakerDescription. Speech is computer-generated from those recordings, so the accent comes through partly, not perfectly."
}
