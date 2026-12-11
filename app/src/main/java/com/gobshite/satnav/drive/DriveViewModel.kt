package com.gobshite.satnav.drive

import android.location.Location
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gobshite.satnav.GobshiteApp
import com.gobshite.satnav.comedy.Situation
import com.gobshite.satnav.location.speedMph
import com.gobshite.satnav.navigation.NavState
import com.gobshite.satnav.roaddata.LatLon
import com.gobshite.satnav.search.Place
import com.gobshite.satnav.roaddata.CameraAhead
import com.gobshite.satnav.roaddata.Geo
import com.gobshite.satnav.roaddata.RoadDataStatus
import com.gobshite.satnav.roaddata.SpeedCamera
import com.gobshite.satnav.roaddata.SpeedLimit
import com.gobshite.satnav.settings.AppSettings
import com.gobshite.satnav.settings.NightMode
import com.gobshite.satnav.voice.Priority
import com.gobshite.satnav.voice.VoiceStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.roundToInt

data class SearchUi(
    val loading: Boolean = false,
    val results: List<Place> = emptyList(),
    val error: String? = null,
    val searched: Boolean = false,
)

data class DriveUiState(
    val hasFix: Boolean = false,
    val location: Location? = null,
    val speedMph: Int? = null,
    val accuracyM: Int? = null,
    val limit: SpeedLimit = SpeedLimit.Unknown,
    val roadName: String? = null,
    val overLimit: Boolean = false,
    val camera: CameraAhead? = null,
    val cameras: List<SpeedCamera> = emptyList(),
    val roadDataStatus: RoadDataStatus = RoadDataStatus.IDLE,
    val night: Boolean = false,
)

class DriveViewModel(private val app: GobshiteApp) : ViewModel() {
    private val roads = app.roadDataRepository
    private val announcer = app.announcer
    private val comedy = app.comedy

    val settings: StateFlow<AppSettings> =
        app.settingsRepository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val voiceStatus: StateFlow<VoiceStatus> = app.voice.status
    val voices: StateFlow<List<com.gobshite.satnav.voice.VoiceOption>> = app.voice.voices
    val britishVoices: StateFlow<List<com.gobshite.satnav.voice.PiperVoiceUi>> = app.piper.catalogue

    private fun effectiveVoice(s: AppSettings): String? {
        val packKey = com.gobshite.satnav.voice.PiperCatalogue.packKey(s.personality.speaker)
        return if (s.matchVoice && app.piper.isInstalled(packKey)) packKey else s.voiceName.ifBlank { null }
    }

    /** Pick a personality and hear it straight away. */
    fun choosePersonality(p: com.gobshite.satnav.voice.Personality) {
        val updated = settings.value.copy(personality = p)
        announcer.personality = p
        app.voice.selectVoice(effectiveVoice(updated))
        updateSettings { it.copy(personality = p) }
        sampleWhenReady()
    }

    fun setMatchVoice(on: Boolean) {
        val updated = settings.value.copy(matchVoice = on)
        app.voice.selectVoice(effectiveVoice(updated))
        updateSettings { it.copy(matchVoice = on) }
        sampleWhenReady()
    }

    private fun sampleWhenReady() {
        viewModelScope.launch {
            kotlinx.coroutines.delay(300)
            kotlinx.coroutines.withTimeoutOrNull(8_000) { app.voice.status.first { it.ready } }
            testLine()
        }
    }

    /** Switch voice immediately (not after the settings write) and play a sample once it's ready. */
    fun chooseVoice(key: String) {
        app.voice.selectVoice(key.ifBlank { null })
        updateSettings { it.copy(voiceName = key, matchVoice = false) }
        viewModelScope.launch {
            kotlinx.coroutines.delay(300)
            kotlinx.coroutines.withTimeoutOrNull(8_000) { app.voice.status.first { it.ready } }
            testLine()
        }
    }

    fun downloadVoice(v: com.gobshite.satnav.voice.PiperVoiceInfo) = app.piper.download(v)

    fun deleteVoice(v: com.gobshite.satnav.voice.PiperVoiceInfo) {
        if (settings.value.voiceName == v.settingKey) chooseVoice("")
        app.piper.delete(v)
    }

    private val _state = MutableStateFlow(DriveUiState())
    val state: StateFlow<DriveUiState> = _state.asStateFlow()

    private var locationJob: Job? = null
    private var searchJob: Job? = null

    val nav: StateFlow<NavState> = app.navigation.state
    val favourites: StateFlow<List<Place>> =
        app.places.favourites.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val recents: StateFlow<List<Place>> =
        app.places.recents.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _search = MutableStateFlow(SearchUi())
    val search: StateFlow<SearchUi> = _search.asStateFlow()

    // Announcement bookkeeping
    private var previousRoadId: Long? = null
    private var announcedLimit: Int? = null
    private var candidateLimit: Int? = null
    private var candidateCount = 0
    private var lastOverWarningMs = 0L
    private var announcedCameraId: Long? = null
    private var lastComedyMs = 0L
    private var lastChatterCheckMs = 0L
    private var journeyGreeted = false
    private var stoppedSinceMs: Long? = null
    private var wasMovingFast = false
    private var trafficJoked = false

    init {
        app.navigation.onJoke = { situation -> joke(situation, settings.value, System.currentTimeMillis(), force = true) }
        viewModelScope.launch {
            settings.collect { s ->
                announcer.enabled = s.voiceEnabled
                announcer.personality = s.personality
                _state.update { it.copy(night = isNight(s.nightMode)) }
            }
        }
        // Pick the voice: the personality's regional speaker if the pack is installed, else the user's choice.
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(settings, app.piper.catalogue) { s, _ -> effectiveVoice(s) }
                .distinctUntilChanged()
                .collect { app.voice.selectVoice(it) }
        }
        // Grab the regional voices pack automatically on Wi-Fi (it's ~42 MB).
        viewModelScope.launch {
            val pack = com.gobshite.satnav.voice.PiperCatalogue.voices.first { it.id == com.gobshite.satnav.voice.PiperCatalogue.PACK_ID }
            val cm = app.getSystemService(android.net.ConnectivityManager::class.java)
            if (!app.piper.isInstalled(pack.settingKey) && cm != null && !cm.isActiveNetworkMetered && cm.activeNetwork != null) {
                app.piper.download(pack)
            }
        }
        viewModelScope.launch {
            roads.status.collect { st -> _state.update { it.copy(roadDataStatus = st) } }
        }
        viewModelScope.launch {
            roads.area.collect { area -> _state.update { it.copy(cameras = area?.cameras.orEmpty()) } }
        }
    }

    /** Call once location permission is granted. */
    fun start() {
        if (locationJob != null) return
        locationJob = viewModelScope.launch {
            // conflate(): if the phone is busy, skip stale fixes instead of queueing them.
            app.locationRepository.updates().conflate().collect { onLocation(it) }
        }
    }

    private suspend fun onLocation(loc: Location) {
        val s = settings.value
        val now = System.currentTimeMillis()
        app.navigation.onLocation(loc)
        viewModelScope.launch { roads.ensureArea(loc.latitude, loc.longitude, if (loc.hasBearing()) loc.bearing.toDouble() else null, if (loc.hasSpeed()) loc.speed.toDouble() else 0.0) }

        val heading = if (loc.hasBearing()) loc.bearing.toDouble() else null
        val speedMs = if (loc.hasSpeed()) loc.speed.toDouble() else 0.0
        val mph = loc.speedMph()
        val accuracy = if (loc.hasAccuracy()) loc.accuracy.toDouble() else 99.0

        // Heavy geometry work runs off the UI thread so taps stay responsive.
        val prevId = previousRoadId
        val match = withContext(Dispatchers.Default) {
            roads.matchRoad(loc.latitude, loc.longitude, heading, speedMs, accuracy, prevId)
        }
        previousRoadId = match?.road?.id
        val limit = match?.road?.limit ?: SpeedLimit.Unknown
        val limitMph = limit.mphOrNull
        val over = s.speedWarnings && limitMph != null && mph != null && mph > limitMph + s.toleranceMph
        val camera = if (s.cameraAlerts) withContext(Dispatchers.Default) { roads.cameraAhead(loc.latitude, loc.longitude, heading) } else null

        _state.update {
            it.copy(
                hasFix = true,
                location = loc,
                speedMph = mph?.roundToInt(),
                accuracyM = accuracy.roundToInt(),
                limit = limit,
                roadName = match?.road?.displayName,
                overLimit = over,
                camera = camera,
                night = isNight(s.nightMode),
            )
        }

        handleAnnouncements(s, now, mph, limitMph, over, camera)
    }

    private fun handleAnnouncements(
        s: AppSettings,
        now: Long,
        mph: Double?,
        limitMph: Int?,
        over: Boolean,
        camera: CameraAhead?,
    ) {
        // --- Safety: speed limit changes (needs 3 consistent fixes so we don't flap) ---
        if (limitMph != null && limitMph != announcedLimit) {
            if (limitMph == candidateLimit) candidateCount++ else { candidateLimit = limitMph; candidateCount = 1 }
            if (candidateCount >= 3) {
                val previous = announcedLimit
                announcedLimit = limitMph
                if (s.limitChangeAlerts && previous != null) {
                    announcer.say("Speed limit $limitMph.", Priority.SAFETY)
                    if (limitMph < previous) joke(Situation.LIMIT_DROP, s, now, force = true)
                }
            }
        }

        // --- Safety: over the limit ---
        if (over && now - lastOverWarningMs > 30_000L) {
            lastOverWarningMs = now
            announcer.say("Speed limit $limitMph. You're doing ${mph?.roundToInt()}.", Priority.SAFETY)
            joke(Situation.OVER_LIMIT, s, now, force = true)
        }

        // --- Safety: camera ahead ---
        if (camera != null && camera.distanceM < 550 && camera.camera.id != announcedCameraId) {
            announcedCameraId = camera.camera.id
            val yards = (Geo.metresToYards(camera.distanceM) / 50).roundToInt() * 50
            val limitText = camera.camera.maxspeedMph?.let { ", limit $it" } ?: ""
            announcer.say("Speed camera in $yards yards$limitText.", Priority.SAFETY)
            joke(Situation.CAMERA, s, now, force = true)
        }

        // Nothing comedic while a warning is live or a turn is coming up.
        if (over || (camera != null && camera.distanceM < 550)) return
        val turnSoon = (nav.value as? NavState.Navigating)?.progress?.let { it.distanceToNextM < 500 } == true
        if (turnSoon) return

        // --- Comedy: journey start, traffic, chatter ---
        if (!journeyGreeted && mph != null && mph > 5) {
            journeyGreeted = true
            joke(Situation.JOURNEY_START, s, now, force = true)
        }

        val speed = mph ?: 0.0
        if (speed > 20) { wasMovingFast = true; stoppedSinceMs = null; trafficJoked = false }
        if (speed < 3 && wasMovingFast) {
            val since = stoppedSinceMs ?: now.also { stoppedSinceMs = it }
            if (!trafficJoked && now - since > 90_000L) {
                trafficJoked = true
                joke(Situation.TRAFFIC_STOP, s, now, force = true)
            }
        }

        if (speed > 20 && now - lastChatterCheckMs > 30_000L) {
            lastChatterCheckMs = now
            if (comedy.chatterDue(now, lastComedyMs, s.jokeFrequency)) joke(Situation.CHATTER, s, now)
        }
    }

    private fun joke(situation: Situation, s: AppSettings, now: Long, force: Boolean = false) {
        if (s.jokeFrequency == com.gobshite.satnav.comedy.JokeFrequency.OFF) return
        // Reactive jokes ("force") still respect a short minimum gap so we don't nag.
        val gap = if (force) 45_000L else s.jokeFrequency.minGapMs
        if (now - lastComedyMs < gap) return
        val line = comedy.line(situation, s.personality, s.comedyLevel, s.darkness) ?: return
        if (announcer.say(line, Priority.COMEDY, followUp = force)) lastComedyMs = now
    }

    /** Used by the settings screens' "Test" buttons. Bypasses frequency limits. */
    fun testLine(situation: Situation = Situation.CHATTER) {
        val s = settings.value
        val line = comedy.line(situation, s.personality, s.comedyLevel, s.darkness) ?: return
        announcer.say(line, Priority.NAVIGATION)
    }

    // ---- Search & navigation ----

    fun runSearch(query: String) {
        if (query.isBlank()) return
        searchJob?.cancel()
        _search.value = SearchUi(loading = true)
        val near = _state.value.location?.let { LatLon(it.latitude, it.longitude) }
        searchJob = viewModelScope.launch {
            _search.value = try {
                val results = app.searchClient.search(query, near)
                SearchUi(results = results, searched = true, error = if (results.isEmpty()) "Nothing found. Try a postcode or a town name." else null)
            } catch (e: Exception) {
                SearchUi(searched = true, error = "Search failed — check your signal and try again.")
            }
        }
    }

    fun clearSearch() { _search.value = SearchUi() }

    fun previewRoute(place: Place) {
        val s = settings.value
        app.navigation.preview(place, s.avoidMotorways, s.avoidTolls)
    }

    fun setAvoid(motorways: Boolean, tolls: Boolean) {
        updateSettings { it.copy(avoidMotorways = motorways, avoidTolls = tolls) }
        (nav.value as? NavState.Previewing)?.let { app.navigation.preview(it.destination, motorways, tolls) }
    }

    fun selectRoute(i: Int) = app.navigation.selectRoute(i)
    fun startNavigation() = app.navigation.start()
    fun endNavigation() = app.navigation.cancel()

    fun toggleFavourite(place: Place) { viewModelScope.launch { app.places.toggleFavourite(place) } }
    fun removeRecent(place: Place) { viewModelScope.launch { app.places.removeRecent(place) } }

    override fun onCleared() {
        app.navigation.onJoke = null
        app.navigation.cancel()
        super.onCleared()
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { app.settingsRepository.update(transform(settings.value)) }
    }

    private fun isNight(mode: NightMode): Boolean = when (mode) {
        NightMode.DAY -> false
        NightMode.NIGHT -> true
        NightMode.AUTO -> Calendar.getInstance().get(Calendar.HOUR_OF_DAY).let { it >= 19 || it < 7 }
    }
}
