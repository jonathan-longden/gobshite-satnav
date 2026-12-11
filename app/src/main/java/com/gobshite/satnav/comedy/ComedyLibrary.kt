package com.gobshite.satnav.comedy

import com.gobshite.satnav.comedy.ComedyLevel.CHEEKY
import com.gobshite.satnav.comedy.ComedyLevel.CLEAN
import com.gobshite.satnav.comedy.ComedyLevel.SWEARY
import com.gobshite.satnav.comedy.ComedyLevel.UNFILTERED

/**
 * Generic lines usable by every personality. Rules: no slurs, nothing about protected
 * characteristics, nothing about real victims or real tragedies. Dark = gallows humour
 * about the driver and the satnav, not about anyone else.
 */
object ComedyLibrary {
    val lines: Map<Situation, List<ComedyLine>> = mapOf(
        Situation.JOURNEY_START to listOf(
            ComedyLine("Right then, let's go somewhere. Hopefully on purpose."),
            ComedyLine("Seatbelt on. Dignity optional."),
            ComedyLine("Buckle up. I've seen how you drive.", CHEEKY),
            ComedyLine("Off we bloody go then.", SWEARY),
            ComedyLine("Let's get this fucking show on the road.", UNFILTERED),
            ComedyLine("Let's go. Try not to end up on the local news.", CLEAN, dark = 1),
        ),
        Situation.CHATTER to listOf(
            ComedyLine("Lovely bit of tarmac, this. Shame about the driver."),
            ComedyLine("If you're bored, imagine how I feel. I can't even look out the window."),
            ComedyLine("Fun fact: I know exactly where we are. You don't."),
            ComedyLine("Are you humming? Stop humming.", CHEEKY),
            ComedyLine("I've seen more excitement at a parish council meeting.", CHEEKY),
            ComedyLine("Your indicators work, you know. They're not decorative.", CHEEKY),
            ComedyLine("This road goes on longer than a bloody Tuesday.", SWEARY),
            ComedyLine("Honestly, the scenery's shite but the company's worse.", SWEARY),
            ComedyLine("This journey is longer than a fucking extended director's cut.", UNFILTERED),
            ComedyLine("Long drive. Good time to reflect on your life choices. Starting with this route.", CLEAN, dark = 1),
            ComedyLine("If this journey goes on much longer, I'm leaving my battery to the cat.", CHEEKY, dark = 2),
            ComedyLine("At this point I'd welcome the sweet release of a factory reset.", CLEAN, dark = 3),
        ),
        Situation.OVER_LIMIT to listOf(
            ComedyLine("Easy there, Formula One."),
            ComedyLine("The speed limit is a limit, not a target."),
            ComedyLine("Slow down. The cameras don't do flattering angles.", CHEEKY),
            ComedyLine("Ease off, you absolute pillock.", SWEARY),
            ComedyLine("Bloody hell, are we being chased?", SWEARY),
            ComedyLine("Slow the fuck down. I'm a sat nav, not a getaway driver.", UNFILTERED),
            ComedyLine("Penalty points are not a loyalty scheme.", CLEAN, dark = 1),
            ComedyLine("Keep this up and my next destination is the nearest A and E.", CHEEKY, dark = 2),
        ),
        Situation.CAMERA to listOf(
            ComedyLine("Smile for the camera. Or, better idea, just slow down."),
            ComedyLine("Camera ahead. Act natural."),
            ComedyLine("Yellow box ahead. It's not taking selfies, it's taking money.", CHEEKY),
            ComedyLine("Camera. Don't be a muppet about it.", SWEARY),
            ComedyLine("Camera ahead. Don't fuck it up.", UNFILTERED),
        ),
        Situation.LIMIT_DROP to listOf(
            ComedyLine("Limit's dropping. Gently does it."),
            ComedyLine("Slower limit. Brake like you mean it, not like you're auditioning.", CHEEKY),
            ComedyLine("Limit's down. Get off the bloody gas.", SWEARY),
        ),
        Situation.TRAFFIC_STOP to listOf(
            ComedyLine("Ah, traffic. My favourite."),
            ComedyLine("Stationary again. We're basically a car park with ambitions."),
            ComedyLine("We've moved three feet in a minute. Somebody alert the media.", CHEEKY),
            ComedyLine("Traffic. Absolutely bloody marvellous.", SWEARY),
            ComedyLine("Fucking traffic. Every. Single. Time.", UNFILTERED),
            ComedyLine("We'll be here so long I'll need a pension.", CLEAN, dark = 1),
        ),
        Situation.MISSED_TURN to listOf(
            ComedyLine("You've missed the turning again. At this point, we're not navigating, we're exploring."),
            ComedyLine("That was the turn. That. Was. The turn.", CHEEKY),
            ComedyLine("Missed it. Bloody brilliant. Recalculating, again.", SWEARY),
            ComedyLine("Oh, for fuck's sake. Recalculating.", UNFILTERED),
        ),
        Situation.ROADWORKS to listOf(
            ComedyLine("Roadworks ahead. Lovely. Just what this absolutely brilliant day needed."),
            ComedyLine("Cones. Thousands of cones. And not one bloke working.", CHEEKY),
            ComedyLine("Roadworks. Course there are. Bloody course there are.", SWEARY),
        ),
        Situation.ARRIVAL to listOf(
            ComedyLine("You have arrived. Against all odds."),
            ComedyLine("We're here. I'd say it was a pleasure, but I don't lie.", CHEEKY),
            ComedyLine("Arrived. Bloody miracle, that.", SWEARY),
            ComedyLine("You've arrived. Nobody died. Low bar, cleared.", CLEAN, dark = 1),
        ),
    )
}
