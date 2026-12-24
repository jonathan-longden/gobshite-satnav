package io.github.jonathanlongden.limitwatch

import android.Manifest
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.jonathanlongden.limitwatch.core.Words
import kotlinx.coroutines.launch

class LimitWatchApp : Application() {
    lateinit var packs: PackStore
    lateinit var shop: Shop
    lateinit var settings: Settings
    override fun onCreate() {
        super.onCreate()
        packs = PackStore(this); shop = Shop(this); settings = Settings(this)
    }
}

// Retro dashboard look: navy dash, amber instrument lights, cream dial.
private val Bg = Color(0xFF14213D)
private val Panel = Color(0xFF1C2B4F)
private val Neon = Color(0xFFFCA311)      // amber
private val Lime = Color(0xFFFFD166)      // soft amber for "in 300 yd"
private val Danger = Color(0xFFFF4D4D)
private val Dim = Color(0xFF9AA6C2)
private val Cream = Color(0xFFF4EBD0)
private val Bezel = Color(0xFF2B3A5E)

class MainActivity : ComponentActivity() {
    private val app get() = application as LimitWatchApp

    private val askPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res[Manifest.permission.ACCESS_FINE_LOCATION] == true) DriveService.start(this)
    }

    private var cameraResult: ((Boolean) -> Unit)? = null
    private val askCameraLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> cameraResult?.invoke(ok); cameraResult = null }
    fun askCamera(done: (Boolean) -> Unit) { cameraResult = done; askCameraLauncher.launch(Manifest.permission.CAMERA) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        if (savedInstanceState == null) holdStartupScreen()
        // Test hook for the build's emulator check: read the sign pictures that ship with the app.
        if (intent?.getBooleanExtra("lw_sign_selftest", false) == true) SignSelfTest.run(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Neon, onPrimary = Bg, background = Bg, surface = Panel, secondaryContainer = Panel, onSecondaryContainer = Neon, outline = Neon)) {
                var screen by remember { mutableStateOf(if (app.settings.acceptedNotice) "drive" else "notice") }
                // Keep everything clear of the status bar, the phone's back/home buttons and any camera notch.
                Surface(Modifier.fillMaxSize(), color = Bg) { Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    when (screen) {
                        "notice" -> Notice { app.settings.acceptedNotice = true; screen = "drive" }
                        "settings" -> SettingsScreen(app, this@MainActivity, onBack = { screen = "drive" })
                        else -> DriveScreen(app, onStart = ::startDriving, onStop = { DriveService.stop(this@MainActivity) }, onSettings = { screen = "settings" })
                    }
                } }
            }
        }
        lifecycleScope.launch {
            DriveService.stateFlow.collect { s ->
                if (s.running && app.settings.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    /** Keep the startup screen (app icon + "Wilbous Apps") up for a moment so people can read it. */
    private fun holdStartupScreen(ms: Long = 1600) {
        if (Build.VERSION.SDK_INT < 31) return
        val until = android.os.SystemClock.uptimeMillis() + ms
        val content = findViewById<android.view.View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (android.os.SystemClock.uptimeMillis() < until) return false
                content.viewTreeObserver.removeOnPreDrawListener(this); return true
            }
        })
        content.postDelayed({ content.invalidate() }, ms + 50)
    }

    private fun startDriving() {
        val need = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) need += Manifest.permission.POST_NOTIFICATIONS
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) DriveService.start(this)
        else askPermission.launch(need.toTypedArray())
    }

    override fun onStop() {
        super.onStop()
        // Free version: warnings only while the app is on screen.
        if (!app.shop.state.value.pro && !isChangingConfigurations) DriveService.stop(this)
    }
}

@Composable
private fun Notice(onOk: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(28.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
        Text("Limit Watch", color = Neon, fontSize = 36.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Serif)
        Spacer(Modifier.height(16.dp))
        Text("Speed limits come from OpenStreetMap, a map made by volunteers. Most UK roads are covered, but some limits are missing or out of date, and temporary limits (roadworks, variable motorway signs) aren't included.", color = Cream, fontSize = 17.sp)
        Spacer(Modifier.height(12.dp))
        Text("Always obey the road signs. Set up the app before you drive and don't touch your phone while driving.", color = Cream, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(28.dp))
        Button(onClick = onOk, modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = Bg)) {
            Text("I understand", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun DriveScreen(app: LimitWatchApp, onStart: () -> Unit, onStop: () -> Unit, onSettings: () -> Unit) {
    val s by DriveService.stateFlow.collectAsStateWithLifecycle()
    val shop by app.shop.state.collectAsStateWithLifecycle()
    BoxWithConstraints(Modifier.fillMaxSize().background(if (s.over) Danger.copy(alpha = 0.18f) else Bg).padding(16.dp)) {
        val landscape = maxWidth > maxHeight
        val signSize = if (landscape) minOf(maxHeight * 0.42f, maxWidth * 0.2f) else minOf(maxWidth * 0.36f, maxHeight * 0.17f)
        val gaugeSize = if (landscape) minOf(maxHeight * 0.78f, maxWidth * 0.42f) else minOf(maxWidth * 0.9f, maxHeight * 0.44f)
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("LIMIT WATCH", color = Neon, fontSize = 16.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp, fontFamily = FontFamily.Serif, modifier = Modifier.weight(1f))
                Text("⚙", color = Dim, fontSize = 26.sp, modifier = Modifier.clickable { onSettings() }.padding(8.dp))
            }
            // Everything between the title and the START/STOP button lives here, so the camera
            // banner can never push anything over the button.
            Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally) {
            if (landscape) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                    Gauge(s, gaugeSize)
                    LimitBlock(s, signSize, shop.pro)
                }
            } else {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Gauge(s, gaugeSize)
                    Spacer(Modifier.height(6.dp))
                    LimitBlock(s, signSize, shop.pro)
                }
            }
            if (s.road.isNotEmpty()) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(s.road, color = Cream, fontSize = 17.sp, fontFamily = FontFamily.Serif, textAlign = TextAlign.Center,
                    modifier = Modifier.background(Panel, RoundedCornerShape(8.dp)).padding(horizontal = 14.dp, vertical = 6.dp))
            }
            if (s.status.isNotEmpty()) Text(s.status, color = Dim, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { if (s.running) onStop() else onStart() },
                modifier = Modifier.fillMaxWidth().height(60.dp),
                shape = RoundedCornerShape(14.dp),
                border = if (s.running) androidx.compose.foundation.BorderStroke(2.dp, Neon) else null,
                colors = ButtonDefaults.buttonColors(containerColor = if (s.running) Bg else Neon, contentColor = if (s.running) Neon else Bg),
            ) { Text(if (s.running) "STOP" else "START", fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp) }
        }
    }
}

/** A classic-car speedo: cream dial, 0-90 mph, amber sweep, red zone above the limit, digital readout. */
@Composable
private fun Gauge(s: DriveState, size: Dp) {
    val tm = rememberTextMeasurer()
    val mph = s.speedMph
    val lim = s.limit?.takeIf { it > 0 && !s.limitNational }
    Box(Modifier.size(size), contentAlignment = Alignment.TopCenter) {
        Canvas(Modifier.size(size)) {
            val c = center
            val r = this.size.minDimension / 2
            val start = 150f; val sweep = 240f; val max = 90f
            fun ang(v: Float) = start + sweep * (v.coerceIn(0f, max) / max)
            drawCircle(Bezel, r)
            drawCircle(Color(0xFF0E1830), r * 0.93f)
            val band = r * 0.09f
            val arcR = r * 0.80f
            val tl = Offset(c.x - arcR, c.y - arcR); val sz = androidx.compose.ui.geometry.Size(arcR * 2, arcR * 2)
            drawArc(Color(0xFF26365C), start, sweep, false, tl, sz, style = Stroke(band, cap = StrokeCap.Butt))
            if (lim != null) drawArc(Danger.copy(alpha = 0.55f), ang(lim.toFloat()), start + sweep - ang(lim.toFloat()), false, tl, sz, style = Stroke(band))
            if (mph != null) drawArc(if (s.over) Danger else Neon, start, ang(mph.toFloat()) - start, false, tl, sz, style = Stroke(band))
            for (v in 0..90 step 5) {
                val a = Math.toRadians(ang(v.toFloat()).toDouble())
                val major = v % 10 == 0
                val r1 = r * 0.68f; val r2 = if (major) r * 0.58f else r * 0.63f
                drawLine(Cream, Offset(c.x + r1 * cos(a).toFloat(), c.y + r1 * sin(a).toFloat()), Offset(c.x + r2 * cos(a).toFloat(), c.y + r2 * sin(a).toFloat()), strokeWidth = if (major) r * 0.022f else r * 0.012f)
                if (major && v % 20 == 0) {
                    val lr = r * 0.46f
                    val t = tm.measure(v.toString(), TextStyle(color = Cream, fontSize = (r * 0.085f / density).sp, fontFamily = FontFamily.Serif))
                    drawText(t, topLeft = Offset(c.x + lr * cos(a).toFloat() - t.size.width / 2, c.y + lr * sin(a).toFloat() - t.size.height / 2))
                }
            }
            if (mph != null) {
                val a = Math.toRadians(ang(mph.toFloat()).toDouble())
                drawLine(if (s.over) Danger else Color(0xFFFF6B35), c, Offset(c.x + r * 0.70f * cos(a).toFloat(), c.y + r * 0.70f * sin(a).toFloat()), strokeWidth = r * 0.03f, cap = StrokeCap.Round)
            }
            drawCircle(Bezel, r * 0.07f)
            drawCircle(Neon, r * 0.035f)
        }
        Column(Modifier.padding(top = size * 0.62f), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.background(Color(0xFF0A1122), RoundedCornerShape(8.dp)).padding(horizontal = 14.dp, vertical = 2.dp)) {
                Text(mph?.toString() ?: "--", color = if (s.over) Danger else Neon, fontSize = (size.value * 0.17f).sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, lineHeight = (size.value * 0.19f).sp)
            }
            Text("MPH", color = Dim, fontSize = 13.sp, letterSpacing = 3.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun LimitBlock(s: DriveState, size: Dp, pro: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (s.likely) Box(Modifier.size(size).graphicsLayer { alpha = 0.55f }) { LimitSign(s.limit, false, size) } else LimitSign(s.limit, s.limitNational, size)
                Text(if (s.likely) "LIKELY" else if (s.fromSign) "FROM SIGN" else "NOW", color = Dim, fontSize = 13.sp, letterSpacing = 2.sp, modifier = Modifier.padding(top = 6.dp))
            }
            if (pro && s.running) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (s.nextLimit != null && s.nextDistanceM != null) {
                    LimitSign(s.nextLimit, s.nextNational, size * 0.6f)
                    Text("in ${Words.shortDistance(s.nextDistanceM)}", color = Lime, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                } else {
                    Box(Modifier.size(size * 0.6f), contentAlignment = Alignment.Center) { Text("—", color = Dim, fontSize = 30.sp) }
                    Text("NEXT", color = Dim, fontSize = 13.sp, letterSpacing = 2.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        if (s.cameraDistanceM != null) {
            Box(Modifier.padding(top = 14.dp).background(Color(0xFFFFC400), RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("📷 Speed camera in ${Words.shortDistance(s.cameraDistanceM)}", color = Color.Black, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** A UK speed limit roundel: red ring with the number, or the national-limit sign (diagonal bar). */
@Composable
fun LimitSign(limit: Int?, national: Boolean, size: Dp) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2
            val ring = r * 0.17f
            if (limit == null || limit == 0) {
                drawCircle(Color(0xFF2A323C), r)
                drawCircle(Color(0xFF55606C), r - ring / 2, style = Stroke(ring))
            } else if (national) {
                drawCircle(Color.White, r)
                drawCircle(Color.Black, r - r * 0.04f, style = Stroke(r * 0.08f))
                rotate(-45f) { drawLine(Color.Black, Offset(center.x - r * 0.95f, center.y), Offset(center.x + r * 0.95f, center.y), strokeWidth = r * 0.28f, cap = StrokeCap.Butt) }
            } else {
                drawCircle(Color.White, r)
                drawCircle(Color(0xFFD71920), r - ring / 2, style = Stroke(ring))
            }
        }
        val text = when { limit == null -> "—"; limit == 0 -> "?"; national -> ""; else -> limit.toString() }
        val fs = (size.value * (if (text.length > 2) 0.34f else 0.42f)).sp
        Text(text, color = if (limit == null || limit == 0) Dim else Color.Black, fontSize = fs, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun SettingsScreen(app: LimitWatchApp, activity: ComponentActivity, onBack: () -> Unit) {
    val st = app.settings
    val shop by app.shop.state.collectAsStateWithLifecycle()
    val data by app.packs.status.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<String?>(null) }
    var voice by remember { mutableStateOf(st.voice) }
    var beeps by remember { mutableStateOf(st.beeps) }
    var cams by remember { mutableStateOf(st.cameras) }
    var screen by remember { mutableStateOf(st.keepScreenOn) }
    var signCam by remember { mutableStateOf(st.signCamera) }
    var tol by remember { mutableIntStateOf(st.tolerance) }
    var boost by remember { mutableIntStateOf(st.speedoBoost) }

    Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState())) {
        Text("‹ Back", color = Neon, fontSize = 18.sp, modifier = Modifier.clickable { onBack() }.padding(vertical = 8.dp))
        Text("Settings", color = Cream, fontSize = 28.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Serif)

        if (!shop.pro) Card(Modifier.fillMaxWidth().padding(vertical = 14.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.padding(16.dp)) {
                Text("Limit Watch Pro", color = Neon, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Next limit ahead with distance • spoken warnings • speed cameras • reads speed signs with the camera • keeps working with the screen off. One payment, yours to keep.", color = Cream, fontSize = 15.sp, modifier = Modifier.padding(vertical = 8.dp))
                if (shop.price != null) Button(onClick = { app.shop.buy(activity) }, colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = Color.Black)) { Text("Unlock for ${shop.price}", fontWeight = FontWeight.Bold) }
                Text("Restore purchase", color = Dim, modifier = Modifier.clickable { app.shop.restore() }.padding(top = 10.dp))
            }
        }
        shop.message?.let { Text(it, color = Lime, modifier = Modifier.padding(vertical = 6.dp).clickable { app.shop.clearMessage() }) }

        Section("Warnings")
        Toggle("Spoken warnings", voice) { voice = it; st.voice = it }
        Toggle("Beeps", beeps) { beeps = it; st.beeps = it }
        Toggle("Speed cameras", cams) { cams = it; st.cameras = it }
        if (shop.pro) {
            Toggle("Read speed signs with the camera", signCam) { on ->
                if (on && ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    (activity as? MainActivity)?.askCamera { ok -> signCam = ok; st.signCamera = ok }
                } else { signCam = on; st.signCamera = on }
            }
            Text("Put the phone in a windscreen holder facing the road. Signs are read on the phone and never saved or sent. Catches roadworks and new limits the map doesn't know yet. Takes effect next time you press Start.", color = Dim, fontSize = 13.sp)
        }
        Toggle("Keep screen on while driving", screen) { screen = it; st.keepScreenOn = it }
        Text("Warn me when I'm over the limit by (mph)", color = Cream, fontSize = 16.sp, modifier = Modifier.padding(top = 12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            for (v in listOf(0, 1, 2, 3, 5)) FilterChip(selected = tol == v, onClick = { tol = v; st.tolerance = v }, label = { Text(if (v == 0) "Any" else "+$v") })
        }
        Text("Match my car's speedo", color = Cream, fontSize = 16.sp, modifier = Modifier.padding(top = 12.dp))
        Text("Car speedos read a little high by law. GPS shows your true speed; add a bit so it matches your dash.", color = Dim, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            for (v in listOf(0, 3, 5, 7, 10)) FilterChip(selected = boost == v, onClick = { boost = v; st.speedoBoost = v }, label = { Text(if (v == 0) "GPS" else "+$v%") })
        }

        Section("Offline data")
        val mb = { b: Long -> "%.0f MB".format(b / 1e6) }
        Text(
            if (data.cellsTotal == 0) "Speed limits download automatically for the area you're in."
            else "${data.cellsOnPhone} of ${data.cellsTotal} areas on your phone (${mb(data.bytesOnPhone)} of ${mb(data.bytesTotal)}). Data from ${data.built}.",
            color = Cream, fontSize = 15.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
            OutlinedButton(onClick = {
                scope.launch { app.packs.downloadAll { d, t -> progress = "Downloading $d of $t…" }; progress = null }
            }) { Text("Download all of GB") }
            OutlinedButton(onClick = { scope.launch { app.packs.clear() } }) { Text("Remove") }
        }
        (progress ?: data.message)?.let { Text(it, color = Lime, modifier = Modifier.padding(top = 6.dp)) }

        Section("About")
        Text("Speed limits and camera locations © OpenStreetMap contributors, available under the Open Database Licence. Limits can be missing or wrong, and temporary limits aren't in the map (the camera can catch them). Always obey road signs.", color = Dim, fontSize = 14.sp)
        Text("Privacy policy", color = Neon, modifier = Modifier.padding(top = 10.dp).clickable {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://jonathan-longden.github.io/family-bets/limit-watch/privacy.html")))
        })
        Text("Version ${BuildConfig.VERSION_NAME}", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp, bottom = 30.dp))
    }
}

@Composable private fun Section(t: String) = Text(t.uppercase(), color = Neon, fontSize = 13.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 22.dp, bottom = 4.dp))

@Composable private fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Cream, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = onChange)
    }
}
