package com.gobshite.satnav.navigation

import android.content.Context
import android.location.Location
import com.gobshite.satnav.comedy.Situation
import com.gobshite.satnav.roaddata.Geo
import com.gobshite.satnav.roaddata.LatLon
import com.gobshite.satnav.routing.Route
import com.gobshite.satnav.routing.ValhallaClient
import com.gobshite.satnav.search.Place
import com.gobshite.satnav.search.PlacesRepository
import com.gobshite.satnav.voice.Announcer
import com.gobshite.satnav.voice.Phrases
import com.gobshite.satnav.voice.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface NavState {
    data object Idle : NavState

    data class Previewing(
        val destination: Place,
        val routes: List<Route> = emptyList(),
        val selected: Int = 0,
        val loading: Boolean = true,
        val error: String? = null,
    ) : NavState

    data class Navigating(
        val destination: Place,
        val route: Route,
        val progress: NavProgress? = null,
        val rerouting: Boolean = false,
    ) : NavState

    data class Arrived(val destination: Place) : NavState
}

/**
 * Owns routing, the active navigation session, spoken turn instructions and rerouting.
 * The DriveViewModel feeds it GPS fixes.
 */
class NavigationManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val routing: ValhallaClient,
    private val places: PlacesRepository,
    private val announcer: Announcer,
) {
    private val _state = MutableStateFlow<NavState>(NavState.Idle)
    val state: StateFlow<NavState> = _state.asStateFlow()

    /** Every sentence this route's directions will use, for the natural voice to prepare in advance. */
    fun routePhrases(route: com.gobshite.satnav.routing.Route): List<String> =
        route.maneuvers.flatMap { m -> listOfNotNull(m.preInstruction, m.instruction, lowerFirst(m.alertInstruction ?: m.instruction)) }.distinct()

    /** Extra seconds of warning before turns (slow natural voice needs time to speak). */
    @Volatile var extraLeadS: Double = 0.0

    /** Set by the view model so missed-turn / arrival quips go through its joke throttle. */
    var onJoke: ((Situation) -> Unit)? = null

    private var session: NavigationSession? = null
    private var lastLocation: Location? = null
    private val announced = HashMap<Int, MutableSet<Stage>>()
    private var lastRerouteMs = 0L
    private var previewJob: Job? = null
    private var avoidMotorways = false
    private var avoidTolls = false

    private enum class Stage { FAR, NEAR, NOW }

    fun preview(destination: Place, avoidMotorways: Boolean, avoidTolls: Boolean) {
        val from = lastLocation
        this.avoidMotorways = avoidMotorways
        this.avoidTolls = avoidTolls
        if (from == null) {
            _state.value = NavState.Previewing(destination, loading = false, error = "Waiting for GPS — try again in a moment.")
            return
        }
        _state.value = NavState.Previewing(destination)
        previewJob?.cancel()
        previewJob = scope.launch {
            try {
                val routes = routing.route(
                    LatLon(from.latitude, from.longitude),
                    if (from.hasBearing() && from.speed > 3f) from.bearing.toDouble() else null,
                    destination.latLon, avoidMotorways, avoidTolls, alternates = 2,
                )
                _state.value = NavState.Previewing(destination, routes, 0, loading = false)
            } catch (e: Exception) {
                _state.value = NavState.Previewing(destination, loading = false, error = friendly(e))
            }
        }
    }

    fun selectRoute(index: Int) {
        val s = _state.value as? NavState.Previewing ?: return
        if (index in s.routes.indices) _state.value = s.copy(selected = index)
    }

    fun start() {
        val s = _state.value as? NavState.Previewing ?: return
        val route = s.routes.getOrNull(s.selected) ?: return
        session = NavigationSession(route)
        announced.clear()
        _state.value = NavState.Navigating(s.destination, route)
        scope.launch { places.addRecent(s.destination) }
        NavigationService.start(context, s.destination.name)
        route.maneuvers.firstOrNull()?.let { first ->
            announced[0] = Stage.entries.toMutableSet()
            announcer.say(first.preInstruction ?: first.instruction, Priority.NAVIGATION)
        }
    }

    fun cancel() {
        previewJob?.cancel()
        session = null
        _state.value = NavState.Idle
        NavigationService.stop(context)
    }

    fun onLocation(loc: Location) {
        lastLocation = loc
        val nav = _state.value as? NavState.Navigating ?: return
        val sess = session ?: return
        val accuracy = if (loc.hasAccuracy()) loc.accuracy.toDouble() else 30.0
        val progress = sess.update(loc.latitude, loc.longitude, accuracy)
        _state.value = nav.copy(progress = progress)

        if (progress.arrived) {
            arrive(nav.destination)
            return
        }
        if (progress.offRoute && !nav.rerouting) {
            reroute(nav, loc)
            return
        }
        announceTurns(progress, if (loc.hasSpeed()) loc.speed.toDouble() else 0.0)
    }

    private fun announceTurns(p: NavProgress, speedMs: Double) {
        val idx = p.nextIndex ?: return
        val m = p.next ?: return
        val done = announced.getOrPut(idx) { mutableSetOf() }
        val d = p.distanceToNextM
        val nowDist = maxOf(speedMs * (5.0 + extraLeadS), 35.0 + extraLeadS * 8)
        val nearDist = maxOf(speedMs * (15.0 + extraLeadS), 160.0 + extraLeadS * 10)
        val farDist = if (speedMs > 20.0) 1_700.0 else 0.0
        val alert = m.alertInstruction ?: m.instruction

        when {
            d <= nowDist && Stage.NOW !in done -> {
                done += Stage.entries
                // The arrival line is spoken by arrive(), so don't double up.
                if (!m.isDestination) announcer.say(m.preInstruction ?: m.instruction, Priority.NAVIGATION)
            }
            d <= nearDist && d > nowDist * 1.5 && Stage.NEAR !in done -> {
                done += setOf(Stage.NEAR, Stage.FAR)
                announcer.sayParts(listOf(Phrases.distance(Geo.spokenDistance(d)), lowerFirst(alert)), Priority.NAVIGATION)
            }
            farDist > 0 && d <= farDist && d > nearDist * 2 && Stage.FAR !in done -> {
                done += Stage.FAR
                announcer.sayParts(listOf(Phrases.distance(Geo.spokenDistance(d)), lowerFirst(alert)), Priority.NAVIGATION)
            }
        }
    }

    private fun reroute(nav: NavState.Navigating, loc: Location) {
        val now = System.currentTimeMillis()
        if (now - lastRerouteMs < 12_000L) return
        lastRerouteMs = now
        _state.value = nav.copy(rerouting = true)
        announcer.say(Phrases.RECALCULATING, Priority.NAVIGATION)
        onJoke?.invoke(Situation.MISSED_TURN)
        scope.launch {
            try {
                val routes = routing.route(
                    LatLon(loc.latitude, loc.longitude),
                    if (loc.hasBearing() && loc.speed > 3f) loc.bearing.toDouble() else null,
                    nav.destination.latLon, avoidMotorways, avoidTolls, alternates = 0,
                )
                val current = _state.value as? NavState.Navigating ?: return@launch
                val route = routes.first()
                session = NavigationSession(route)
                announced.clear()
                announced[0] = Stage.entries.toMutableSet()
                _state.value = current.copy(route = route, progress = null, rerouting = false)
            } catch (e: Exception) {
                val current = _state.value as? NavState.Navigating ?: return@launch
                _state.value = current.copy(rerouting = false)
            }
        }
    }

    private fun arrive(destination: Place) {
        session = null
        _state.value = NavState.Arrived(destination)
        NavigationService.stop(context)
        announcer.say("You have arrived at ${destination.name}.", Priority.NAVIGATION)
        onJoke?.invoke(Situation.ARRIVAL)
        scope.launch {
            delay(30_000L)
            if (_state.value is NavState.Arrived) _state.value = NavState.Idle
        }
    }

    private fun lowerFirst(s: String) = if (s.isEmpty()) s else s[0].lowercaseChar() + s.substring(1)

    private fun friendly(e: Exception): String = when {
        e.message?.contains("No path", ignoreCase = true) == true -> "No driveable route found to there."
        e is java.net.UnknownHostException -> "No internet connection."
        e is java.net.SocketTimeoutException -> "The routing server took too long. Try again."
        else -> e.message ?: "Couldn't get a route."
    }
}
