package io.github.jonathanlongden.limitwatch

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import io.github.jonathanlongden.limitwatch.core.Ahead
import io.github.jonathanlongden.limitwatch.core.LookAhead
import io.github.jonathanlongden.limitwatch.core.Match
import io.github.jonathanlongden.limitwatch.core.Matcher
import io.github.jonathanlongden.limitwatch.core.Words
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.Locale

/** Everything the screen shows. */
data class DriveState(
    val running: Boolean = false,
    val speedMph: Int? = null,
    val gpsOk: Boolean = false,
    val limit: Int? = null,           // null = no road; 0 = road found but limit unknown
    val limitNational: Boolean = false,
    val road: String = "",
    val nextLimit: Int? = null,
    val nextNational: Boolean = false,
    val nextDistanceM: Double? = null,
    val cameraDistanceM: Double? = null,
    val cameraLimit: Int? = null,
    val over: Boolean = false,
    /** Limit isn't recorded on the map, so this is the usual limit for this kind of road. */
    val likely: Boolean = false,
    /** The limit came from a sign the camera just read. */
    val fromSign: Boolean = false,
    val signCamera: Boolean = false,
    val status: String = "Press Start to begin",
)

/** Speaks and beeps. Speech never overlaps: a newer, more urgent message replaces the old one. */
class Announcer(context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val tone = runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90) }.getOrNull()

    init {
        tts = TextToSpeech(context.applicationContext) { ok ->
            if (ok == TextToSpeech.SUCCESS) {
                tts?.language = Locale.UK
                tts?.setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                runCatching {
                    tts?.voices?.filter { it.locale == Locale.UK && !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
                        ?.maxByOrNull { it.quality }?.let { tts?.voice = it }
                }
                ready = true
            }
        }
    }

    fun say(text: String) { if (ready) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, text) }
    /** One beep, or a double beep for "you're over". Never blocks. */
    fun beep(times: Int = 1) { tone?.startTone(if (times > 1) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP, 400) }
    fun shutdown() { tts?.shutdown(); tone?.release() }
}

/** Decides what to say and when, so warnings come once and early enough. */
class Alerts(private val settings: Settings, private val announcer: Announcer) {
    private var lastLimit = -1
    private var warnedNext: String? = null
    private var warnedCamera = false
    private var overCount = 0
    private var lastOverWarn = 0L

    fun reset() { lastLimit = -1; warnedNext = null; warnedCamera = false; overCount = 0 }

    /** [limit] is the limit we trust right now: a sign just read, else the recorded one (never a guess). */
    fun update(speedMph: Double, m: Match?, a: Ahead?, pro: Boolean, limit: Int = m?.limit ?: 0) {
        val speedMs = speedMph / 2.2369363

        // Over the limit: beeps for everyone, a spoken reminder for Pro.
        val over = limit > 0 && speedMph > limit + settings.tolerance + 0.5
        overCount = if (over) overCount + 1 else 0
        val now = System.currentTimeMillis()
        if (overCount == 3 || (overCount > 3 && now - lastOverWarn > 30_000)) {
            lastOverWarn = now
            if (settings.beeps) announcer.beep(2)
            if (pro && settings.voice) announcer.say("Slow down. $limit limit.")
        }

        if (!pro) { lastLimit = limit; return }

        // The limit just changed.
        if (limit > 0 && limit != lastLimit && lastLimit != -1 && settings.voice) announcer.say("$limit limit")
        if (limit > 0) lastLimit = limit

        // A lower limit is coming up: warn about ten seconds ahead (at least 150 m).
        val next = a?.nextLimit; val nd = a?.nextLimitDistanceM
        if (next != null && nd != null && limit > 0 && next < limit) {
            val key = "${m?.road?.id}-$next"
            val warnAt = maxOf(150.0, speedMs * 10)
            if (nd <= warnAt && warnedNext != key && speedMph > 10) {
                warnedNext = key
                if (settings.beeps) announcer.beep(1)
                if (settings.voice) announcer.say("$next limit in ${Words.distance(nd)}")
            }
        }

        // Fixed speed camera ahead.
        val cd = a?.cameraDistanceM
        if (settings.cameras && cd != null) {
            if (!warnedCamera && cd <= maxOf(300.0, speedMs * 15) && speedMph > 10) {
                warnedCamera = true
                if (settings.beeps) announcer.beep(1)
                if (settings.voice) announcer.say("Speed camera ahead" + (a?.cameraLimit?.takeIf { it > 0 }?.let { ". $it limit." } ?: "."))
            }
        } else warnedCamera = false
    }
}

/** Runs while driving (in the foreground, with a notification), so warnings keep coming with the screen off. */
class DriveService : LifecycleService() {
    private lateinit var app: LimitWatchApp
    private lateinit var matcher: Matcher
    private lateinit var look: LookAhead
    private lateinit var alerts: Alerts
    private lateinit var announcer: Announcer
    private var callback: LocationCallback? = null
    private var lastFixAt = 0L
    private var signs: SignReader? = null
    private var lastMatch: Match? = null
    /** The last sign read: its limit, the road it was on, that road's recorded limit then, and when. */
    private data class SignSeen(val limit: Int, val roadKey: String, val recordedThen: Int, val at: Long)
    private var sign: SignSeen? = null

    private fun roadKey(m: Match?) = m?.road?.let { it.ref.ifEmpty { it.name }.ifEmpty { "way${it.id}" } }.orEmpty()

    private fun cameraAllowed() = app.settings.signCamera && app.shop.state.value.pro &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun startSigns() {
        if (signs != null || !cameraAllowed()) return
        signs = SignReader(this) { v ->
            val m = lastMatch
            sign = SignSeen(v, roadKey(m), m?.limit ?: 0, System.currentTimeMillis())
            android.util.Log.i(SignReader.TAG, "sign read: $v")
        }.also { it.start(this) }
    }

    override fun onCreate() {
        super.onCreate()
        app = application as LimitWatchApp
        matcher = Matcher(app.packs.roads)
        look = LookAhead(app.packs.roads)
        announcer = Announcer(this)
        alerts = Alerts(app.settings, announcer)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        startForegroundNow()
        startLocation()
        startSigns()
        state.value = state.value.copy(running = true, status = "Getting GPS…")
        return START_NOT_STICKY
    }

    private fun startForegroundNow() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Driving", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, DriveService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Limit Watch is on")
            .setContentText("Watching speed limits while you drive")
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setOngoing(true)
            .build()
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        if (Build.VERSION.SDK_INT >= 30 && cameraAllowed()) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, type) else startForeground(1, n)
    }

    @SuppressLint("MissingPermission")
    private fun startLocation() {
        if (callback != null) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            state.value = state.value.copy(status = "Location permission needed"); stopSelf(); return
        }
        val client = LocationServices.getFusedLocationProviderClient(this)
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L).setMinUpdateIntervalMillis(500L).build()
        val cb = object : LocationCallback() {
            override fun onLocationResult(r: LocationResult) { r.lastLocation?.let { onFix(it) } }
        }
        callback = cb
        client.requestLocationUpdates(req, cb, Looper.getMainLooper())
    }

    private fun onFix(loc: android.location.Location) {
        lastFixAt = System.currentTimeMillis()
        val lat = loc.latitude; val lon = loc.longitude
        val gpsMph = if (loc.hasSpeed()) loc.speed * 2.2369363 else 0.0
        // GPS gives true speed; car speedos read a little high, so optionally match the dash.
        val speedMph = gpsMph * (1 + app.settings.speedoBoost / 100.0)
        val bearing = if (loc.hasBearing() && gpsMph > 4) loc.bearing.toDouble() else null
        val acc = if (loc.hasAccuracy()) loc.accuracy.toDouble() else 30.0
        lifecycleScope.launch {
            app.packs.ensureAround(lat, lon)
            val m = matcher.match(lat, lon, bearing, acc)
            val pro = app.shop.state.value.pro
            val a = if (m != null && pro) look.ahead(m) else null
            lastMatch = m
            val now = System.currentTimeMillis()
            // A sign the camera read holds while we're on the same road, the map's own limit for it
            // hasn't changed (e.g. leaving a village), and for at most 15 minutes.
            // A sign read just as you turned in belongs to the road you've turned on to.
            sign?.let { sg -> if (m != null && roadKey(m) != sg.roadKey && now - sg.at < 8_000) sign = sg.copy(roadKey = roadKey(m), recordedThen = m.limit) }
            val held = sign?.takeIf { m != null && now - it.at < 15 * 60_000 && roadKey(m) == it.roadKey && m.limit == it.recordedThen }
            if (held == null && sign != null && m != null) sign = null
            val trusted = held?.limit ?: (m?.limit ?: 0)
            alerts.update(speedMph, m, a, pro, trusted)
            val known = if (held != null) held.limit else m?.limit
            // No recorded limit: show the likely one (gap fill, street lights, road type) greyed.
            // Likely limits are never spoken or used for warnings.
            val likelyLimit = if (known == 0) (m?.road?.likely(m.forward)?.takeIf { it > 0 }
                ?: when (m?.road?.roadClass) { "residential" -> 30; "living_street" -> 20; else -> null }) else null
            val limit = likelyLimit ?: known
            state.value = DriveState(
                running = true,
                likely = likelyLimit != null,
                fromSign = held != null,
                signCamera = signs != null,
                speedMph = kotlin.math.round(speedMph).toInt(),
                gpsOk = acc < 40,
                limit = limit,
                limitNational = held == null && (m?.let { it.implied && it.limit >= 60 && it.road.roadClass != "motorway" } ?: false),
                road = m?.road?.label.orEmpty(),
                nextLimit = a?.nextLimit,
                nextNational = a?.nextLimitImplied == true && (a.nextLimit ?: 0) >= 60,
                nextDistanceM = a?.nextLimitDistanceM,
                cameraDistanceM = a?.cameraDistanceM?.takeIf { app.settings.cameras && it <= 1000 },
                cameraLimit = a?.cameraLimit,
                over = likelyLimit == null && limit != null && limit > 0 && speedMph > limit + app.settings.tolerance + 0.5,
                status = when {
                    app.packs.roads.roadCount == 0 -> "Downloading speed limits for your area…"
                    acc >= 40 -> "Weak GPS signal"
                    m == null -> "Finding your road…"
                    limit == 0 -> "No limit recorded for this road. Watch the signs."
                    else -> ""
                },
            )
        }
    }

    override fun onDestroy() {
        callback?.let { LocationServices.getFusedLocationProviderClient(this).removeLocationUpdates(it) }
        callback = null
        signs?.stop(); signs = null; sign = null; lastMatch = null
        announcer.shutdown()
        alerts.reset(); matcher.reset()
        state.value = DriveState(running = false)
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "drive"
        const val ACTION_STOP = "stop"
        val state = MutableStateFlow(DriveState())
        val stateFlow: StateFlow<DriveState> get() = state

        fun start(context: Context) = ContextCompat.startForegroundService(context, Intent(context, DriveService::class.java))
        fun stop(context: Context) = context.stopService(Intent(context, DriveService::class.java))
    }
}
