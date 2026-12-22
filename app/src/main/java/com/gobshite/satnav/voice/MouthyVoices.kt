package com.gobshite.satnav.voice

/** Every voice Mouthy can have. Natural ones are blends; accents come from real recorded speakers. */
data class MouthyVoiceChoice(val id: String, val title: String, val sub: String, val natural: Boolean, val key: String)

object MouthyVoices {
    val all = listOf(
        MouthyVoiceChoice("mouthy_a", "Gruff", "Deep and fed up · most natural", true, PiperCatalogue.naturalKey("mouthy_a")),
        MouthyVoiceChoice("mouthy_b", "Smooth", "Bit posher, still bitter · most natural", true, PiperCatalogue.naturalKey("mouthy_b")),
        MouthyVoiceChoice("mouthy_c", "Rough", "Gravelly, been through it · most natural", true, PiperCatalogue.naturalKey("mouthy_c")),
        MouthyVoiceChoice("northern", "Northern bloke", "Real Northern English speaker", false, "piper:northern_english_male"),
        MouthyVoiceChoice("yorkshire", "Yorkshire lad", "Real speaker from Yorkshire", false, PiperCatalogue.packKey("p270")),
        MouthyVoiceChoice("york", "York lad", "Real speaker from York", false, PiperCatalogue.packKey("p287")),
        MouthyVoiceChoice("welsh", "Welsh", "Real speaker from Cardiff (the only Welsh voice going free: a woman)", false, PiperCatalogue.packKey("p253")),
        MouthyVoiceChoice("nottingham", "Nottingham lad", "Real speaker from Nottingham. Ay up me duck", false, PiperCatalogue.packKey("p259")),
    )
}
