package io.github.jonathanlongden.limitwatch

import android.Manifest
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

private val Bg = Color(0xFF05070A)
private val Panel = Color(0xFF10151C)
private val Neon = Color(0xFF00E5FF)
private val Lime = Color(0xFF7CFF6B)
private val Danger = Color(0xFFFF3B3B)
private val Dim = Color(0xFF8A96A3)

class MainActivity : ComponentActivity() {
    private val app get() = application as LimitWatchApp

    private val askPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res[Manifest.permission.ACCESS_FINE_LOCATION] == true) DriveService.start(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Neon, background = Bg, surface = Panel)) {
                var screen by remember { mutableStateOf(if (app.settings.acceptedNotice) "drive" else "notice") }
                Surface(Modifier.fillMaxSize(), color = Bg) {
                    when (screen) {
                        "notice" -> Notice { app.settings.acceptedNotice = true; screen = "drive" }
                        "settings" -> SettingsScreen(app, this, onBack = { screen = "drive" })
                        else -> DriveScreen(app, onStart = ::startDriving, onStop = { DriveService.stop(this) }, onSettings = { screen = "settings" })
                    }
                }
            }
        }
        lifecycleScope.launch {
            DriveService.stateFlow.collect { s ->
                if (s.running && app.settings.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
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
        Text("Limit Watch", color = Neon, fontSize = 34.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(16.dp))
        Text("Speed limits come from OpenStreetMap, a map made by volunteers. Most UK roads are covered, but some limits are missing or out of date, and temporary limits (roadworks, variable motorway signs) aren't included.", color = Color.White, fontSize = 17.sp)
        Spacer(Modifier.height(12.dp))
        Text("Always obey the road signs. Set up the app before you drive and don't touch your phone while driving.", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(28.dp))
        Button(onClick = onOk, modifier = Modifier.fillMaxWidth().height(56.dp), colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = Color.Black)) {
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
        val signSize = if (landscape) (maxHeight * 0.5f) else (maxWidth * 0.42f)
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("LIMIT WATCH", color = Neon, fontSize = 15.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp, modifier = Modifier.weight(1f))
                Text("⚙", color = Dim, fontSize = 26.sp, modifier = Modifier.clickable { onSettings() }.padding(8.dp))
            }
            Spacer(Modifier.weight(0.3f))
            if (landscape) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                    Speed(s, 140)
                    LimitBlock(s, signSize, shop.pro)
                }
            } else {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Speed(s, 150)
                    Spacer(Modifier.height(18.dp))
                    LimitBlock(s, signSize, shop.pro)
                }
            }
            Spacer(Modifier.weight(0.4f))
            if (s.road.isNotEmpty()) Text(s.road, color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            if (s.status.isNotEmpty()) Text(s.status, color = Dim, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { if (s.running) onStop() else onStart() },
                modifier = Modifier.fillMaxWidth().height(60.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = if (s.running) Panel else Neon, contentColor = if (s.running) Color.White else Color.Black),
            ) { Text(if (s.running) "Stop" else "Start", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun Speed(s: DriveState, size: Int) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(s.speedMph?.toString() ?: "--", color = if (s.over) Danger else Color.White, fontSize = size.sp, fontWeight = FontWeight.Black, lineHeight = size.sp)
        Text("mph", color = Dim, fontSize = 18.sp, letterSpacing = 2.sp)
    }
}

@Composable
private fun LimitBlock(s: DriveState, size: Dp, pro: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                LimitSign(s.limit, s.limitNational, size)
                Text("NOW", color = Dim, fontSize = 13.sp, letterSpacing = 2.sp, modifier = Modifier.padding(top = 6.dp))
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
    var tol by remember { mutableIntStateOf(st.tolerance) }

    Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState())) {
        Text("‹ Back", color = Neon, fontSize = 18.sp, modifier = Modifier.clickable { onBack() }.padding(vertical = 8.dp))
        Text("Settings", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Black)

        if (!shop.pro) Card(Modifier.fillMaxWidth().padding(vertical = 14.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.padding(16.dp)) {
                Text("Limit Watch Pro", color = Neon, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Next limit ahead with distance • spoken warnings • speed cameras • keeps working with the screen off. One payment, yours to keep.", color = Color.White, fontSize = 15.sp, modifier = Modifier.padding(vertical = 8.dp))
                if (shop.price != null) Button(onClick = { app.shop.buy(activity) }, colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = Color.Black)) { Text("Unlock for ${shop.price}", fontWeight = FontWeight.Bold) }
                Text("Restore purchase", color = Dim, modifier = Modifier.clickable { app.shop.restore() }.padding(top = 10.dp))
            }
        }
        shop.message?.let { Text(it, color = Lime, modifier = Modifier.padding(vertical = 6.dp).clickable { app.shop.clearMessage() }) }

        Section("Warnings")
        Toggle("Spoken warnings", voice) { voice = it; st.voice = it }
        Toggle("Beeps", beeps) { beeps = it; st.beeps = it }
        Toggle("Speed cameras", cams) { cams = it; st.cameras = it }
        Toggle("Keep screen on while driving", screen) { screen = it; st.keepScreenOn = it }
        Text("Warn me when I'm over the limit by", color = Color.White, fontSize = 16.sp, modifier = Modifier.padding(top = 12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            for (v in listOf(0, 1, 2, 3, 5)) FilterChip(selected = tol == v, onClick = { tol = v; st.tolerance = v }, label = { Text(if (v == 0) "Any" else "$v mph") })
        }

        Section("Offline data")
        val mb = { b: Long -> "%.0f MB".format(b / 1e6) }
        Text(
            if (data.cellsTotal == 0) "Speed limits download automatically for the area you're in."
            else "${data.cellsOnPhone} of ${data.cellsTotal} areas on your phone (${mb(data.bytesOnPhone)} of ${mb(data.bytesTotal)}). Data from ${data.built}.",
            color = Color.White, fontSize = 15.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
            OutlinedButton(onClick = {
                scope.launch { app.packs.downloadAll { d, t -> progress = "Downloading $d of $t…" }; progress = null }
            }) { Text("Download all of GB") }
            OutlinedButton(onClick = { scope.launch { app.packs.clear() } }) { Text("Remove") }
        }
        (progress ?: data.message)?.let { Text(it, color = Lime, modifier = Modifier.padding(top = 6.dp)) }

        Section("About")
        Text("Speed limits and camera locations © OpenStreetMap contributors, available under the Open Database Licence. Limits can be missing or wrong, and temporary limits aren't included. Always obey road signs.", color = Dim, fontSize = 14.sp)
        Text("Privacy policy", color = Neon, modifier = Modifier.padding(top = 10.dp).clickable {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://jonathan-longden.github.io/family-bets/limit-watch/privacy.html")))
        })
        Text("Version ${BuildConfig.VERSION_NAME}", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp, bottom = 30.dp))
    }
}

@Composable private fun Section(t: String) = Text(t.uppercase(), color = Neon, fontSize = 13.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 22.dp, bottom = 4.dp))

@Composable private fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = onChange)
    }
}
