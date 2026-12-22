package com.gobshite.satnav.voice

import com.gobshite.satnav.comedy.Situation

/**
 * A Mouthy Maps character. Characters are about attitude and wording, not accents:
 * each one is spoken by a clear British voice, and pitch/rate give each a slightly
 * different delivery. No impressions of real places or people.
 */
enum class Personality(
    val displayName: String,
    /** Speaker id used from the quick voices pack. */
    val speaker: String,
    /** Kokoro British voice used in Natural/Mixed styles. */
    val naturalVoice: String,
    val tagline: String,
    val pitch: Float,
    val rate: Float,
    val openers: List<String>,
    val lines: Map<Situation, List<String>>,
) {
    /** The one and only. Its jokes live in [com.gobshite.satnav.comedy.MouthyLines]. */
    // Voices he can speak with are listed in [MouthyVoices].
    MOUTHY(
        "Mouthy", "p243", "mouthy", "Foul-mouthed, miserable, and always right.", 1.0f, 1.0f,
        com.gobshite.satnav.comedy.MouthyLines.openers, emptyMap(),
    ),
    // Old characters, kept only so saved settings still load. Not offered any more.
    GRUMPY_CABBIE(
        "Grumpy Cabbie", "p243", "bm_lewis", "Thirty years on the road. Hated every one.", 0.95f, 0.98f,
        listOf("Right.", "Typical.", "Don't start."),
        mapOf(
            Situation.JOURNEY_START to listOf("Where to, guv? And don't say via the scenic route."),
            Situation.CHATTER to listOf(
                "I had that bloke from the telly in the back once. Didn't tip either.",
                "In my day we had maps. Paper ones. And we liked it.",
                "I'm not saying you're a bad driver. I'm just not saying you're a good one.",
                "Cyclists. Don't get me started. Too late, I've started.",
            ),
            Situation.OVER_LIMIT to listOf("Slow down. I'm not paying your fine."),
            Situation.TRAFFIC_STOP to listOf("Traffic. Course there is. Course there bloody is."),
            Situation.MISSED_TURN to listOf("Should've gone left. I'd have gone left. Anyone would've gone left."),
            Situation.ARRIVAL to listOf("Here we are. Meter says you owe me an apology."),
        ),
    ),
    YOUR_NAN(
        "Your Nan", "p239", "bf_isabella", "Loves you. Worried sick. Has a mint somewhere.", 1.03f, 0.92f,
        listOf("Ooh.", "Now then, love.", "Bless you."),
        mapOf(
            Situation.JOURNEY_START to listOf("Have you been to the toilet? Go now, I'm not stopping."),
            Situation.CHATTER to listOf(
                "Are you eating properly? You look thin from in here.",
                "Your cousin got a promotion. Not that it's a competition, love.",
                "Do you want a mint? I've got a mint. It's a bit fluffy.",
                "Have you got a coat? You'll catch your death.",
            ),
            Situation.OVER_LIMIT to listOf("Slow down, love, you'll give me palpitations."),
            Situation.CAMERA to listOf("There's a camera, love. Sit up straight and smile."),
            Situation.TRAFFIC_STOP to listOf("All these cars. Where's everyone going? It's a weekday."),
            Situation.ARRIVAL to listOf("We're here. Ring me when you get home. Even though you are home."),
        ),
    ),
    DRIVING_INSTRUCTOR(
        "Driving Instructor", "p232", "bf_alice", "Mirror. Signal. Disappointment.", 1.0f, 0.95f,
        listOf("Okay.", "Right then.", "Hmm."),
        mapOf(
            Situation.JOURNEY_START to listOf("Mirrors, seatbelt, and please, for both our sakes, the handbrake."),
            Situation.CHATTER to listOf(
                "Ten to two on the wheel, please. It's not a bus.",
                "That would be a minor. That would also be a minor. That's three minors.",
                "Lovely bit of observation there. Shame it was at a Greggs.",
            ),
            Situation.OVER_LIMIT to listOf("That's a serious fault. Ease off, please."),
            Situation.CAMERA to listOf("Camera ahead. Pretend I'm the examiner."),
            Situation.MISSED_TURN to listOf("When I said follow the road ahead, I did mean the one with the turning."),
            Situation.ARRIVAL to listOf("Pull up on the left when it's safe. I'm afraid I'll have to fail you. Joking. Mostly."),
        ),
    ),
    HYPE_MAN(
        "Hype Man", "p274", "bm_fable", "Thinks you're a legend. Won't shut up about it.", 1.05f, 1.08f,
        listOf("Let's go!", "Oh my days!", "Yes!"),
        mapOf(
            Situation.JOURNEY_START to listOf("Engine on! Legend in the driver's seat! Let's have it!"),
            Situation.CHATTER to listOf(
                "Look at that steering. Smooth. Like butter. Like buttered butter.",
                "Best driver on this road. I've checked. Every single one of them.",
                "You indicated! Did everybody see that? They indicated!",
            ),
            Situation.OVER_LIMIT to listOf("Love the energy! Hate the speed. Bring it down, champ."),
            Situation.TRAFFIC_STOP to listOf("Traffic can't stop us. Well, it literally can. But in spirit!"),
            Situation.MISSED_TURN to listOf("Missed it! No worries! Champions take the long way!"),
            Situation.ARRIVAL to listOf("You've arrived! Absolute scenes! Somebody get this driver a trophy!"),
        ),
    ),
    THE_BUTLER(
        "The Butler", "p226", "bm_george", "Impeccably polite. Quietly judging.", 1.0f, 0.94f,
        listOf("Very good.", "If I may.", "Indeed."),
        mapOf(
            Situation.JOURNEY_START to listOf("Shall we, sir or madam? I've taken the liberty of lowering my expectations."),
            Situation.CHATTER to listOf(
                "A bold choice of lane. Very bold. Entirely wrong, but bold.",
                "One does find the A-roads frightfully common.",
                "I shan't mention the crisps in the footwell. I've mentioned them.",
            ),
            Situation.OVER_LIMIT to listOf("Might one suggest a more dignified velocity?"),
            Situation.MISSED_TURN to listOf("The turning has been missed. I shall pretend it was intentional."),
            Situation.ARRIVAL to listOf("We have arrived. I shall wait in the car. Forever, apparently."),
        ),
    ),
    NERVOUS_PASSENGER(
        "Nervous Passenger", "p236", "bm_daniel", "Gripping the door handle since 2019.", 1.06f, 1.06f,
        listOf("Oh god.", "Okay, okay.", "Careful!"),
        mapOf(
            Situation.JOURNEY_START to listOf("Are we going? We're going. Okay. I'm fine. I'm totally fine."),
            Situation.CHATTER to listOf(
                "Was that a squirrel? It looked at me funny.",
                "Is that noise the engine or my heart? Both. It's both.",
                "Do you have to be so close to that lorry? He knows where we live now.",
            ),
            Situation.OVER_LIMIT to listOf("Too fast! Too fast! I can see my life flashing before my eyes and it's mostly this car!"),
            Situation.CAMERA to listOf("Camera! Act normal! Why are you acting normal? That's suspicious!"),
            Situation.LIMIT_DROP to listOf("Lower limit! Brakes! Gently! But now!"),
            Situation.ARRIVAL to listOf("We made it. We actually made it. I'm going to lie down in the boot."),
        ),
    ),
    FOOTBALL_COMMENTATOR(
        "Football Commentator", "p256", "bm_fable", "Every roundabout is a cup final.", 1.02f, 1.08f,
        listOf("And here we go!", "Oh, I say!", "Unbelievable!"),
        mapOf(
            Situation.JOURNEY_START to listOf("And they're off! A huge crowd here today. Well, it's just me."),
            Situation.CHATTER to listOf(
                "Lovely touch at the roundabout there. You won't see better this season.",
                "The driver's looking sharp. The passenger seat, less so. It's full of receipts.",
                "Plenty of time left on the clock. Plenty of time to take a wrong turn.",
            ),
            Situation.OVER_LIMIT to listOf("Oh, that's a booking, surely! Bring it down, referee's watching!"),
            Situation.CAMERA to listOf("VAR is checking. Camera ahead. Keep it clean!"),
            Situation.MISSED_TURN to listOf("Oh, and they've missed it! An open goal! How have they missed that?"),
            Situation.ARRIVAL to listOf("And it's there! Back of the net! Final whistle!"),
        ),
    ),
    MOODY_TEENAGER(
        "Moody Teenager", "p270", "bf_lily", "Embarrassed to be seen with you.", 1.0f, 0.97f,
        listOf("Ugh.", "Literally.", "Whatever."),
        mapOf(
            Situation.JOURNEY_START to listOf("Can you drop me round the corner? Don't let anyone see me."),
            Situation.CHATTER to listOf(
                "Can we not listen to this? Anything but this.",
                "Nobody says that any more. Nobody has ever said that.",
                "Are we nearly there? Like, actually nearly?",
            ),
            Situation.OVER_LIMIT to listOf("Slow down. I'm not dying in a car with you. That would be so embarrassing."),
            Situation.TRAFFIC_STOP to listOf("This is literally the worst day of my life. Again."),
            Situation.ARRIVAL to listOf("Finally. Don't wave. Please don't wave."),
        ),
    );
}
