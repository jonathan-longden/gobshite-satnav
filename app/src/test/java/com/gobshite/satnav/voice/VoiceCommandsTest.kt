package com.gobshite.satnav.voice

import com.gobshite.satnav.reports.ReportKind
import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceCommandsTest {
    private fun p(s: String) = VoiceCommands.parse(s)

    @Test fun reports() {
        assertEquals(VoiceCommand.Report(ReportKind.POLICE), p("Report police at my location"))
        assertEquals(VoiceCommand.Report(ReportKind.POTHOLE), p("pothole at my location"))
        assertEquals(VoiceCommand.Report(ReportKind.POTHOLE), p("Mouthy, there's a massive pothole here"))
        assertEquals(VoiceCommand.Report(ReportKind.MOBILE_CAMERA), p("report a speed van"))
        assertEquals(VoiceCommand.Report(ReportKind.ACCIDENT), p("report an accident ahead"))
        assertEquals(VoiceCommand.Report(ReportKind.ICE), p("black ice here"))
        assertEquals(VoiceCommand.Report(ReportKind.ANIMAL), p("there's a deer on the road"))
        assertEquals(VoiceCommand.Report(ReportKind.POLICE), p("coppers"))
    }

    @Test fun destinations() {
        assertEquals(VoiceCommand.GoTo("skegness"), p("Take me to Skegness"))
        assertEquals(VoiceCommand.GoTo("the ice rink"), p("navigate to the ice rink"))
        assertEquals(VoiceCommand.GoTo("the dog and duck"), p("Oi Mouthy take me to the dog and duck please"))
        assertEquals(VoiceCommand.GoTo("ng5 6ab"), p("go to NG5 6AB"))
        assertEquals(VoiceCommand.GoTo("tesco in arnold"), p("I want to go to Tesco in Arnold"))
    }

    @Test fun others() {
        assertEquals(VoiceCommand.Start, p("go"))
        assertEquals(VoiceCommand.Start, p("yeah go on"))
        assertEquals(VoiceCommand.Cancel, p("cancel the route"))
        assertEquals(VoiceCommand.ShutUp, p("shut up mouthy"))
        assertEquals(VoiceCommand.Joke, p("tell me a joke"))
        assertEquals(VoiceCommand.WhereAmI, p("where am I"))
        assertEquals(VoiceCommand.HowLong, p("how long left"))
        assertEquals(VoiceCommand.Unknown, p("purple monkey dishwasher"))
    }
}
