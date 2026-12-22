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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import com.gobshite.satnav.voice.PiperCatalogue
import com.gobshite.satnav.voice.VoiceStyle
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.async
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
    /** Set while inside an average speed check. */
    val zone: ZoneUi? = null,
    /** Police / speed van reported ahead by other drivers. */
    val reportAhead: ReportAheadUi? = null,
    /** Short message after the driver sends a report. */
    val reportMessage: String? = null,
)

data class ReportAheadUi(val kind: com.gobshite.satnav.reports.ReportKind, val distanceM: Double, val minutesAgo: Int)

data class ZoneUi(val limitMph: Int?, val averageMph: Int?, val over: Boolean)

class DriveViewModel(private val app: GobshiteApp) : ViewModel() {
    private val roads = app.roadDataRepository
    private val announcer = app.announcer
    private val comedy = app.comedy

    val settings: StateFlow<AppSettings> =
        app.settingsRepository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val voiceStatus: StateFlow<VoiceStatus> = app.voice.status
    val voices: StateFlow<List<com.gobshite.satnav.voice.VoiceOption>> = app.voice.voices
    val britishVoices: StateFlow<List<com.gobshite.satnav.voice.PiperVoiceUi>> = app.downloads.catalogue

    private data class VoicePlan(
        val style: VoiceStyle, val regionalKey: String?, val naturalKey: String?, val phoneVoice: String?,
        val personality: com.gobshite.satnav.voice.Personality,
        val level: com.gobshite.satnav.comedy.ComedyLevel, val darkness: Int,
        val installed: Set<String>,
    )

    private fun voicePlan(s: AppSettings): VoicePlan {
        val packKey = PiperCatalogue.packKey(s.personality.speaker)
        val regional = when {
            s.matchVoice && app.downloads.isInstalled(packKey) -> packKey
            s.voiceName.startsWith("piper:") -> s.voiceName
            else -> null
        }
        val installed = britishVoices.value.filter { it.installed }.map { it.info.id }.toSet()
        return VoicePlan(
            s.voiceStyle, regional, PiperCatalogue.naturalKey(if (s.personality == com.gobshite.satnav.voice.Personality.MOUTHY) "mouthy_" + "abc"[s.mouthyVoice.coerceIn(0, 2)] else s.personality.naturalVoice),
            s.voiceName.takeUnless { it.startsWith("piper:") }?.ifBlank { null },
            s.personality, s.comedyLevel, s.darkness, installed,
        )
    }

    private fun applyVoice(s: AppSettings) {
        val plan = voicePlan(s)
        app.router.configure(plan.style, plan.regionalKey, plan.naturalKey, plan.phoneVoice)
        val naturalReady = plan.style != VoiceStyle.REGIONAL && PiperCatalogue.NATURAL_ID in plan.installed
        app.navigation.extraLeadS = if (plan.style == VoiceStyle.NATURAL && naturalReady) 2.0 else 0.0
        // Make every joke this personality might say in advance, so the natural voice plays them instantly.
        if (naturalReady) app.router.prerender(comedy.allLines(s.personality, s.comedyLevel, s.darkness))
    }

    /** Pick a personality and hear it straight away. */
    fun choosePersonality(p: com.gobshite.satnav.voice.Personality) {
        val updated = settings.value.copy(personality = p)
        announcer.personality = p
        applyVoice(updated)
        updateSettings { it.copy(personality = p) }
        sampleWhenReady()
    }

    fun setMatchVoice(on: Boolean) {
        val updated = settings.value.copy(matchVoice = on)
        applyVoice(updated)
        updateSettings { it.copy(matchVoice = on) }
        sampleWhenReady()
    }

    fun setVoiceStyle(style: VoiceStyle) {
        val updated = settings.value.copy(voiceStyle = style)
        updateSettings { it.copy(voiceStyle = style) }
        val natural = PiperCatalogue.info(PiperCatalogue.NATURAL_ID)
        if (style != VoiceStyle.REGIONAL && !app.downloads.isInstalled(natural)) {
            app.downloads.download(natural) // user chose it; the button shows the size
        } else {
            applyVoice(updated)
            sampleWhenReady()
        }
    }

    private fun sampleWhenReady() {
        viewModelScope.launch {
            kotlinx.coroutines.delay(300)
            kotlinx.coroutines.withTimeoutOrNull(10_000) { app.voice.status.first { it.ready } }
            testLine()
        }
    }

    /** Pick Mouthy's voice from the one list: a natural blend or an accent. Downloads what it needs. */
    fun chooseMouthyVoice(c: com.gobshite.satnav.voice.MouthyVoiceChoice) {
        val info = PiperCatalogue.byKey(c.key) ?: return
        val updated = if (c.natural) settings.value.copy(
            mouthyVoice = "abc".indexOf(c.id.last()).coerceAtLeast(0), voiceName = "", matchVoice = false,
            voiceStyle = if (settings.value.voiceStyle == VoiceStyle.REGIONAL) VoiceStyle.NATURAL else settings.value.voiceStyle,
        ) else settings.value.copy(voiceName = c.key, matchVoice = false, voiceStyle = VoiceStyle.REGIONAL)
        updateSettings { updated }
        if (!app.downloads.isInstalled(info)) app.downloads.download(info) // it switches over by itself when done
        else { applyVoice(updated); sampleWhenReady() }
    }

    /** Pick one voice for everyone (from "Other voices"). */
    fun chooseVoice(key: String) {
        val updated = settings.value.copy(voiceName = key, matchVoice = false, voiceStyle = VoiceStyle.REGIONAL)
        applyVoice(updated)
        updateSettings { it.copy(voiceName = key, matchVoice = false, voiceStyle = VoiceStyle.REGIONAL) }
        sampleWhenReady()
    }

    fun downloadVoice(v: com.gobshite.satnav.voice.PiperVoiceInfo) = app.downloads.download(v)

    fun deleteVoice(v: com.gobshite.satnav.voice.PiperVoiceInfo) {
        if (settings.value.voiceName == v.settingKey) updateSettings { it.copy(voiceName = "") }
        app.downloads.delete(v)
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

    // ---- Police / speed van reports from other drivers ----
    private var reports: List<com.gobshite.satnav.reports.RoadReport> = emptyList()
    private var reportsFetchedMs = 0L
    private var reportsFetchedAt: Location? = null
    private val reportsAnnounced = HashSet<Long>()
    private var lastSentReportMs = 0L

    private fun refreshReports(loc: Location, now: Long) {
        val moved = reportsFetchedAt?.let { Geo.distanceM(it.latitude, it.longitude, loc.latitude, loc.longitude) } ?: Double.MAX_VALUE
        if (now - reportsFetchedMs < 60_000L && moved < 5_000) return
        reportsFetchedMs = now; reportsFetchedAt = loc
        viewModelScope.launch { runCatching { reports = app.reports.nearby(loc.latitude, loc.longitude) } }
    }

    private fun reportAhead(loc: Location, heading: Double?, now: Long): ReportAheadUi? {
        val best = reports.mapNotNull { r ->
            val d = Geo.distanceM(loc.latitude, loc.longitude, r.lat, r.lon)
            if (d > r.kind.warnM) return@mapNotNull null
            if (heading != null && d > 60) {
                val bearing = Geo.bearingDeg(loc.latitude, loc.longitude, r.lat, r.lon)
                if (kotlin.math.abs(Geo.angleDiff(heading, bearing)) > 45) return@mapNotNull null
                // Reported for traffic going the other way? Skip.
                if (r.heading != null && kotlin.math.abs(Geo.angleDiff(heading, r.heading)) > 100) return@mapNotNull null
            }
            r to d
        }.minByOrNull { it.second } ?: return null
        return ReportAheadUi(best.first.kind, best.second, ((now - best.first.createdMs) / 60_000L).toInt().coerceAtLeast(0))
            .also { if (best.first.id !in reportsAnnounced && settings.value.cameraAlerts) {
                reportsAnnounced += best.first.id
                announcer.say(best.first.kind.spoken, Priority.SAFETY)
                if (best.first.kind == com.gobshite.satnav.reports.ReportKind.ROADWORKS) joke(Situation.ROADWORKS, settings.value, now, force = true)
            } }
    }

    /** One tap from the driver (or passenger): share a sighting with everyone nearby. */
    fun sendReport(kind: com.gobshite.satnav.reports.ReportKind) {
        val loc = _state.value.location ?: run { flash("No GPS yet — can't report"); return }
        val now = System.currentTimeMillis()
        if (now - lastSentReportMs < 20_000L) { flash("Already reported — thanks"); return }
        lastSentReportMs = now
        viewModelScope.launch {
            try {
                app.reports.report(kind, loc.latitude, loc.longitude, if (loc.hasBearing()) loc.bearing.toDouble() else null)
                announcer.say(com.gobshite.satnav.voice.Phrases.THANKS, Priority.NAVIGATION)
                flash("${kind.label} reported. Cheers!")
                reportsFetchedMs = 0L
            } catch (e: Exception) {
                lastSentReportMs = 0L
                flash(e.message ?: "Couldn't send report")
            }
        }
    }

    private fun flash(msg: String) {
        _state.update { it.copy(reportMessage = msg) }
        viewModelScope.launch { kotlinx.coroutines.delay(4000); _state.update { if (it.reportMessage == msg) it.copy(reportMessage = null) else it } }
    }

    // ---- Average speed checks ----
    private var zone: com.gobshite.satnav.roaddata.AverageSpeedZone? = null
    private var zoneStartMs = 0L
    private var zoneDistM = 0.0
    private var zoneLast: Location? = null
    private var zoneWarnMs = 0L
    private val zonesDone = HashMap<Long, Long>()

    private fun near(loc: Location, pts: List<com.gobshite.satnav.roaddata.LatLon>, m: Double) =
        pts.any { Geo.distanceM(loc.latitude, loc.longitude, it.lat, it.lon) < m }

    /** Enter/track/leave average speed zones. Returns the UI state for the banner. */
    private fun trackZone(loc: Location, s: AppSettings, now: Long): ZoneUi? {
        val z = zone
        if (z == null) {
            val zones = roads.area.value?.zones.orEmpty()
            val entering = zones.firstOrNull { zn ->
                (zonesDone[zn.id]?.let { now - it > 10 * 60_000L } ?: true) && near(loc, zn.starts, 60.0)
            } ?: return null
            zone = entering; zoneStartMs = now; zoneDistM = 0.0; zoneLast = loc; zoneWarnMs = now
            if (s.cameraAlerts) {
                announcer.sayParts(listOfNotNull(com.gobshite.satnav.voice.Phrases.ZONE_START, entering.limitMph?.let { com.gobshite.satnav.voice.Phrases.limitShort(it) }), Priority.SAFETY)
            }
            return ZoneUi(entering.limitMph, null, false)
        }
        zoneLast?.let { zoneDistM += Geo.distanceM(it.latitude, it.longitude, loc.latitude, loc.longitude) }
        zoneLast = loc
        val elapsedS = (now - zoneStartMs) / 1000.0
        val avg = if (elapsedS > 20 && zoneDistM > 200) (zoneDistM / elapsedS * 2.23694) else null
        val lim = z.limitMph
        val over = avg != null && lim != null && avg > lim + s.toleranceMph
        val finished = near(loc, z.ends, 60.0) || zoneDistM > 40_000 || now - zoneStartMs > 45 * 60_000L
        if (finished) {
            zonesDone[z.id] = now; zone = null
            if (s.cameraAlerts) announcer.say(com.gobshite.satnav.voice.Phrases.ZONE_END, Priority.SAFETY)
            return null
        }
        if (over && now - zoneWarnMs > 45_000L && s.speedWarnings) {
            zoneWarnMs = now
            announcer.sayParts(listOf(com.gobshite.satnav.voice.Phrases.ZONE_OVER, com.gobshite.satnav.voice.Phrases.limitShort(lim!!)), Priority.SAFETY)
        }
        return ZoneUi(lim, avg?.roundToInt(), over)
    }
    private var lastComedyMs = 0L
    /** "Shut up, Mouthy": no jokes until this time. */
    private var jokesMutedUntil = 0L
    private var lastChatterCheckMs = 0L
    private var journeyGreeted = false
    private var stoppedSinceMs: Long? = null
    private var wasMovingFast = false
    private var trafficJoked = false

    init {
        app.voiceControl.onCommand = { text -> handleVoice(text) }
        app.voiceControl.onNothing = { if (awaitingGo) awaitingGo = false else mouthySays("nothing") }
        app.voiceControl.onProblem = { msg -> awaitingGo = false; flash(msg); announcer.say(msg, Priority.NAVIGATION) }
        app.navigation.onJoke = { situation -> joke(situation, settings.value, System.currentTimeMillis(), force = true) }
        viewModelScope.launch {
            settings.collect { s ->
                announcer.enabled = s.voiceEnabled
                announcer.personality = s.personality
                _state.update { it.copy(night = isNight(s.nightMode)) }
            }
        }
        // Re-plan voices whenever settings change or a voice finishes downloading.
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(settings, app.downloads.catalogue) { s, _ -> s to voicePlan(s) }
                .distinctUntilChanged { a, b -> a.second == b.second }
                .collect { (s, _) -> applyVoice(s) }
        }
        // Grab the voices automatically on Wi-Fi (quick pack ~80 MB, natural voices ~100 MB).
        viewModelScope.launch {
            val cm = app.getSystemService(android.net.ConnectivityManager::class.java)
            val wifi = cm != null && !cm.isActiveNetworkMetered && cm.activeNetwork != null
            val pack = PiperCatalogue.info(PiperCatalogue.PACK_ID)
            if (wifi && !app.downloads.isInstalled(pack)) app.downloads.download(pack)
            val natural = PiperCatalogue.info(PiperCatalogue.NATURAL_ID)
            kotlinx.coroutines.delay(1500)
            if (wifi && settings.value.voiceStyle != VoiceStyle.REGIONAL && !app.downloads.isInstalled(natural)) app.downloads.download(natural)
            // Offline search (~120 MB), quietly in the background.
            kotlinx.coroutines.delay(5000)
            if (wifi && !app.offlineSearch.installed) downloadOfflineSearch()
        }
        // As soon as a route is on screen, get its directions ready in the natural voice.
        viewModelScope.launch {
            app.navigation.state
                .map { st -> when (st) { is NavState.Navigating -> st.route; is NavState.Previewing -> st.routes.getOrNull(st.selected); else -> null } }
                .distinctUntilChanged()
                .collect { route -> if (route != null) app.router.prerenderRoute(app.navigation.routePhrases(route)) }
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
        // GPS is true speed; optionally bump it to match the car's dash, which reads high.
        val mph = loc.speedMph()?.let { it * (1 + settings.value.speedoBoost / 100.0) }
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

        val zoneUi = trackZone(loc, s, now)
        refreshReports(loc, now)
        val reportUi = reportAhead(loc, heading, now)
        _state.update {
            it.copy(
                zone = zoneUi,
                reportAhead = reportUi,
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
                    announcer.say(com.gobshite.satnav.voice.Phrases.limit(limitMph), Priority.SAFETY)
                    if (limitMph < previous) joke(Situation.LIMIT_DROP, s, now, force = true)
                }
            }
        }

        // --- Safety: over the limit ---
        if (over && now - lastOverWarningMs > 30_000L) {
            lastOverWarningMs = now
            announcer.sayParts(listOfNotNull(com.gobshite.satnav.voice.Phrases.limit(limitMph!!), mph?.roundToInt()?.let { com.gobshite.satnav.voice.Phrases.doing(it) }), Priority.SAFETY)
            joke(Situation.OVER_LIMIT, s, now, force = true)
        }

        // --- Safety: camera ahead ---
        if (camera != null && camera.distanceM < 550 && camera.camera.id != announcedCameraId) {
            announcedCameraId = camera.camera.id
            val yards = (Geo.metresToYards(camera.distanceM) / 50).roundToInt() * 50
            announcer.sayParts(listOfNotNull(com.gobshite.satnav.voice.Phrases.cameraIn(yards.coerceAtLeast(50)), camera.camera.maxspeedMph?.let { com.gobshite.satnav.voice.Phrases.limitShort(it) }), Priority.SAFETY)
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

        if (speed > 8 && now - lastChatterCheckMs > 20_000L) {
            lastChatterCheckMs = now
            if (comedy.chatterDue(now, lastComedyMs, s.jokeFrequency)) joke(Situation.CHATTER, s, now)
        }
    }

    private fun joke(situation: Situation, s: AppSettings, now: Long, force: Boolean = false) {
        if (s.jokeFrequency == com.gobshite.satnav.comedy.JokeFrequency.OFF) return
        // Reactive jokes ("force") still respect a short minimum gap so we don't nag.
        val gap = if (force) 45_000L else s.jokeFrequency.minGapMs
        if (now - lastComedyMs < gap) return
        if (now < jokesMutedUntil) return
        val parts = comedy.lineParts(situation, s.personality, s.comedyLevel, s.darkness) ?: return
        if (announcer.sayParts(parts, Priority.COMEDY, followUp = force)) lastComedyMs = now
    }

    /** Used by the settings screens' "Test" buttons. Bypasses frequency limits. */
    fun testLine(situation: Situation = Situation.CHATTER) {
        val s = settings.value
        val parts = comedy.lineParts(situation, s.personality, s.comedyLevel, s.darkness) ?: return
        announcer.sayParts(parts, Priority.NAVIGATION, isJoke = true)
    }

    // ---- Search & navigation ----

    fun runSearch(query: String) {
        if (query.isBlank()) return
        searchJob?.cancel()
        _search.value = SearchUi(loading = true)
        val near = _state.value.location?.let { LatLon(it.latitude, it.longitude) }
        searchJob = viewModelScope.launch {
            // Offline first (instant, works with no signal), then the online search adds
            // house numbers and anything newer. If online fails we still have offline.
            val offline = withContext(Dispatchers.IO) { runCatching { app.offlineSearch.search(query, near) }.getOrDefault(emptyList()) }
            if (offline.isNotEmpty()) _search.value = SearchUi(loading = true, results = offline, searched = true)
            _search.value = try {
                val online = viewModelScope.async(Dispatchers.IO) { app.searchClient.search(query, near) }
                    .let { job -> kotlinx.coroutines.withTimeoutOrNull(if (offline.isEmpty()) 20_000L else 6_000L) { job.await() } }
                    ?: if (offline.isNotEmpty()) emptyList() else throw java.io.IOException("timeout")
                val results = (online + offline.filter { o -> online.none { it.sameAs(o) || (it.name == o.name && it.address.contains(o.address.substringBefore(","))) } }).take(15)
                SearchUi(results = results, searched = true, error = if (results.isEmpty()) "Nothing found. Try a postcode or a town name." else null)
            } catch (e: Exception) {
                if (offline.isNotEmpty()) SearchUi(results = offline, searched = true)
                else SearchUi(searched = true, error = if (app.offlineSearch.installed) "Nothing found offline. Try a postcode or a town name."
                    else "No signal, and offline search isn't downloaded yet. It downloads by itself on Wi-Fi, or from Menu › Offline search.")
            }
        }
    }

    fun clearSearch() { _search.value = SearchUi() }

    val offlineSearchStatus get() = app.offlineSearch.status
    fun downloadOfflineSearch() {
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            app.offlineSearch.download(okhttp3.OkHttpClient())
        }, "offline-search").start()
    }
    fun deleteOfflineSearch() = app.offlineSearch.delete()

    // ---- Talking to Mouthy ----

    val micState get() = app.voiceControl.state
    private var awaitingGo = false

    private fun mouthySays(key: String) {
        val sweary = settings.value.comedyLevel.rank >= com.gobshite.satnav.comedy.ComedyLevel.SWEARY.rank
        announcer.say(com.gobshite.satnav.voice.VoiceCommands.reply(key, sweary), Priority.NAVIGATION)
    }

    /** Mic button on the map. */
    fun talk() = app.voiceControl.listenForCommand()

    fun handleVoice(text: String) {
        val cmd = com.gobshite.satnav.voice.VoiceCommands.parse(text)
        android.util.Log.i("MM-VOICE", "command $cmd from '$text'")
        val wasAwaitingGo = awaitingGo
        awaitingGo = false
        when (cmd) {
            is com.gobshite.satnav.voice.VoiceCommand.Report -> {
                sendReport(cmd.kind)
            }
            is com.gobshite.satnav.voice.VoiceCommand.GoTo -> viewModelScope.launch {
                val near = _state.value.location?.let { LatLon(it.latitude, it.longitude) }
                val q = cmd.place
                // Favourites and recents first ("take me to work", "take me home").
                val mine = (favourites.value + recents.value).firstOrNull { it.name.contains(q, true) || q.contains(it.name, true) }
                val found = mine ?: withContext(Dispatchers.IO) {
                    runCatching { app.offlineSearch.search(q, near) }.getOrDefault(emptyList()).firstOrNull()
                        ?: runCatching { kotlinx.coroutines.withTimeoutOrNull(8_000) { app.searchClient.search(q, near) }?.firstOrNull() }.getOrNull()
                }
                if (found == null) { mouthySays("noplace"); return@launch }
                previewRoute(found)
                // Wait for the route, then ask.
                val ready = kotlinx.coroutines.withTimeoutOrNull(20_000) {
                    nav.first { it is NavState.Previewing && !it.loading }
                } as? NavState.Previewing
                val r = ready?.routes?.firstOrNull()
                if (r == null) { announcer.say("Found ${found.name}, but I can't get a route there right now.", Priority.NAVIGATION); return@launch }
                val mins = (r.durationS / 60).roundToInt().coerceAtLeast(1)
                announcer.say("${found.name}${found.address.substringBefore(',').takeIf { it.isNotBlank() }?.let { ", $it" } ?: ""}. $mins minutes. Say go, or tap Go.", Priority.NAVIGATION)
                awaitingGo = true
                // Listen for "go" once he's finished talking.
                kotlinx.coroutines.delay(1500)
                kotlinx.coroutines.withTimeoutOrNull(15_000) { while (app.voice.isSpeaking()) kotlinx.coroutines.delay(200) }
                if (awaitingGo && nav.value is NavState.Previewing) app.voiceControl.listenForCommand(prompt = true)
            }
            com.gobshite.satnav.voice.VoiceCommand.Start ->
                if (nav.value is NavState.Previewing) startNavigation() else if (!wasAwaitingGo) mouthySays("nonav")
            com.gobshite.satnav.voice.VoiceCommand.Cancel -> {
                if (nav.value is NavState.Idle) mouthySays("nonav") else { endNavigation(); mouthySays("cancel") }
            }
            com.gobshite.satnav.voice.VoiceCommand.Joke, com.gobshite.satnav.voice.VoiceCommand.Talk -> {
                jokesMutedUntil = 0L
                comedy.lineParts(Situation.CHATTER, settings.value.personality, settings.value.comedyLevel, settings.value.darkness)
                    ?.let { announcer.sayParts(it, Priority.NAVIGATION, isJoke = true) }
            }
            com.gobshite.satnav.voice.VoiceCommand.ShutUp -> {
                jokesMutedUntil = System.currentTimeMillis() + 30 * 60_000L
                mouthySays("shutup")
            }
            com.gobshite.satnav.voice.VoiceCommand.WhereAmI -> {
                val road = _state.value.roadName
                announcer.say(if (road.isNullOrBlank()) "No idea. Somewhere in Britain. Probably." else "You're on $road.", Priority.NAVIGATION)
            }
            com.gobshite.satnav.voice.VoiceCommand.HowLong -> {
                val p = (nav.value as? NavState.Navigating)?.progress
                if (p == null) mouthySays("nonav") else {
                    val mins = (p.remainingS / 60).roundToInt().coerceAtLeast(1)
                    val miles = p.remainingM / 1609.34
                    announcer.say("$mins minutes. ${"%.1f".format(miles)} miles. Stop asking.", Priority.NAVIGATION)
                }
            }
            com.gobshite.satnav.voice.VoiceCommand.Unknown -> if (!wasAwaitingGo) mouthySays("unknown")
        }
    }

    /** Press-and-hold on the map: name the spot (offline if we can) and show routes to it. */
    fun dropPin(at: com.gobshite.satnav.roaddata.LatLon) {
        viewModelScope.launch {
            val named = withContext(Dispatchers.IO) { runCatching { app.offlineSearch.nameOf(at.lat, at.lon) }.getOrNull() }
            previewRoute(named ?: Place("Dropped pin", "%.5f, %.5f".format(at.lat, at.lon), at.lat, at.lon))
        }
    }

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
