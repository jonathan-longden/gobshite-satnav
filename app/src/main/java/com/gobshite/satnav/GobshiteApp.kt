package com.gobshite.satnav

import android.app.Application
import com.gobshite.satnav.comedy.ComedyEngine
import com.gobshite.satnav.location.LocationRepository
import com.gobshite.satnav.roaddata.RoadDataRepository
import com.gobshite.satnav.settings.SettingsRepository
import com.gobshite.satnav.voice.AndroidTtsProvider
import com.gobshite.satnav.voice.Announcer
import com.gobshite.satnav.voice.VoiceProvider
import org.maplibre.android.MapLibre

/** Simple manual dependency container. */
class GobshiteApp : Application() {
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var locationRepository: LocationRepository
        private set
    lateinit var roadDataRepository: RoadDataRepository
        private set
    lateinit var voice: VoiceProvider
        private set
    lateinit var announcer: Announcer
        private set
    val comedy = ComedyEngine()

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        settingsRepository = SettingsRepository(this)
        locationRepository = LocationRepository(this)
        roadDataRepository = RoadDataRepository()
        voice = AndroidTtsProvider(this)
        announcer = Announcer(voice)
    }
}
