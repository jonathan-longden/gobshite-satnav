package com.gobshite.satnav

import android.app.Application
import com.gobshite.satnav.comedy.ComedyEngine
import com.gobshite.satnav.location.LocationRepository
import com.gobshite.satnav.navigation.NavigationManager
import com.gobshite.satnav.routing.ValhallaClient
import com.gobshite.satnav.search.PlacesRepository
import com.gobshite.satnav.search.SearchClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import com.gobshite.satnav.roaddata.RoadDataRepository
import com.gobshite.satnav.settings.SettingsRepository
import com.gobshite.satnav.voice.AndroidTtsProvider
import com.gobshite.satnav.voice.Announcer
import com.gobshite.satnav.voice.SherpaVoice
import com.gobshite.satnav.voice.VoiceDownloads
import com.gobshite.satnav.voice.VoiceProvider
import com.gobshite.satnav.voice.VoiceRouter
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
    lateinit var downloads: VoiceDownloads
        private set
    lateinit var router: VoiceRouter
        private set
    lateinit var announcer: Announcer
        private set
    val comedy = ComedyEngine()
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val searchClient = SearchClient()
    val offlineSearch by lazy { com.gobshite.satnav.search.OfflineSearch(this) }
    val voiceControl by lazy { com.gobshite.satnav.voice.VoiceControl(this, { voice.isSpeaking() }, { voice.stop() }) }
    val reports by lazy { com.gobshite.satnav.reports.ReportsClient(this) }
    lateinit var places: PlacesRepository
        private set
    lateinit var navigation: NavigationManager
        private set

    override fun onCreate() {
        super.onCreate()
        StallWatchdog.start()
        MapLibre.getInstance(this)
        settingsRepository = SettingsRepository(this)
        locationRepository = LocationRepository(this)
        roadDataRepository = RoadDataRepository()
        downloads = VoiceDownloads(this, appScope)
        router = VoiceRouter(
            AndroidTtsProvider(this),
            SherpaVoice(this, downloads, "regional"),
            SherpaVoice(this, downloads, "natural"),
            appScope,
        )
        voice = router
        announcer = Announcer(voice)
        places = PlacesRepository(this)
        navigation = NavigationManager(this, appScope, ValhallaClient(), places, announcer)
    }
}
