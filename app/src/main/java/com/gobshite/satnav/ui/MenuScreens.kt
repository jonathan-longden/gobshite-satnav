package com.gobshite.satnav.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gobshite.satnav.comedy.ComedyLevel
import com.gobshite.satnav.comedy.JokeFrequency
import com.gobshite.satnav.comedy.Situation
import com.gobshite.satnav.settings.AppSettings
import com.gobshite.satnav.settings.NightMode
import com.gobshite.satnav.ui.theme.GColors
import com.gobshite.satnav.voice.Personality
import com.gobshite.satnav.voice.PiperVoiceInfo
import com.gobshite.satnav.voice.PiperVoiceUi
import com.gobshite.satnav.voice.VoiceOption
import androidx.compose.material3.LinearProgressIndicator
import com.gobshite.satnav.voice.VoiceStatus
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import kotlin.math.roundToInt

enum class Screen { DRIVE, MENU, NAVIGATE, FAVOURITES, RECENTS, VOICE, COMEDY, SPEED, MAP, ABOUT }

@Composable
fun ScreenScaffold(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize()
            // Swallow touches so the map underneath doesn't pan while a menu is open.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent().changes.forEach { it.consume() } } } }
            .background(GColors.Background).safeDrawingPadding()
    ) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(56.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", modifier = Modifier.size(28.dp))
            }
            Text(title, style = MaterialTheme.typography.titleLarge)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { content() }
    }
}

private data class MenuItem(val number: Int, val title: String, val subtitle: String, val target: Screen?)

@Composable
fun MainMenu(onBack: () -> Unit, onOpen: (Screen) -> Unit) {
    val items = listOf(
        MenuItem(1, "Navigate", "Postcode or place, turn-by-turn", Screen.NAVIGATE),
        MenuItem(2, "Choose your voice", "12 personalities", Screen.VOICE),
        MenuItem(3, "Comedy settings", "Filth level, darkness, frequency", Screen.COMEDY),
        MenuItem(4, "Speed settings", "Warnings, tolerance, cameras", Screen.SPEED),
        MenuItem(5, "Map settings", "Day / night", Screen.MAP),
        MenuItem(6, "Report a hazard", "Coming in Stage 5", null),
        MenuItem(7, "Favourites", "Your starred places", Screen.FAVOURITES),
        MenuItem(8, "Recent journeys", "Where you've been lately", Screen.RECENTS),
        MenuItem(9, "About & data sources", "Licences, attributions, limitations", Screen.ABOUT),
    )
    ScreenScaffold("Menu", onBack) {
        items.forEach { item ->
            val enabled = item.target != null
            Row(
                Modifier.fillMaxWidth().heightIn(min = 72.dp).clip(RoundedCornerShape(16.dp))
                    .background(GColors.Surface)
                    .clickable(enabled = enabled) { item.target?.let(onOpen) }
                    .alpha(if (enabled) 1f else 0.45f)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    item.number.toString(), color = GColors.Accent, fontWeight = FontWeight.Black, fontSize = 24.sp,
                    modifier = Modifier.width(40.dp),
                )
                Column {
                    Text(item.title, style = MaterialTheme.typography.titleMedium)
                    Text(item.subtitle, color = GColors.TextDim, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = GColors.Accent, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun <T> RadioList(options: List<T>, selected: T?, label: (T) -> String, sub: (T) -> String? = { null }, onSelect: (T) -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(16.dp)).background(GColors.Surface)) {
        options.forEachIndexed { i, opt ->
            if (i > 0) HorizontalDivider(color = GColors.Background)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp).selectable(selected = opt == selected) { onSelect(opt) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = opt == selected, onClick = null)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(label(opt), style = MaterialTheme.typography.bodyLarge)
                    sub(opt)?.let { Text(it, color = GColors.TextDim, fontSize = 13.sp) }
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(GColors.Surface).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let { Text(it, color = GColors.TextDim, fontSize = 13.sp) }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SmallButton(text: String, primary: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick, modifier = Modifier.heightIn(min = 48.dp),
        colors = if (primary) ButtonDefaults.buttonColors(containerColor = GColors.Accent, contentColor = Color.Black)
        else ButtonDefaults.buttonColors(containerColor = GColors.SurfaceHigh, contentColor = Color.White),
    ) { Text(text, fontWeight = FontWeight.Bold) }
}

@Composable
private fun BigButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        colors = ButtonDefaults.buttonColors(containerColor = GColors.Accent, contentColor = Color.Black),
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

@Composable
fun VoiceScreen(
    settings: AppSettings,
    voiceStatus: VoiceStatus,
    voices: List<VoiceOption>,
    britishVoices: List<PiperVoiceUi>,
    onChange: ((AppSettings) -> AppSettings) -> Unit,
    onTest: () -> Unit,
    onChooseVoice: (String) -> Unit,
    onDownload: (PiperVoiceInfo) -> Unit,
    onDelete: (PiperVoiceInfo) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    ScreenScaffold("Choose your voice", onBack) {
        SwitchRow("Voice on", "Turn off to mute everything, including warnings", settings.voiceEnabled) { v ->
            onChange { it.copy(voiceEnabled = v) }
        }
        BigButton("Test: say something") { onTest() }

        SectionTitle("Personality")
        Text(
            "Changes the wording, slang and attitude — not the accent. All personalities use the voice chosen below.",
            color = GColors.TextDim, fontSize = 13.sp,
        )
        RadioList(
            options = Personality.entries.toList(),
            selected = settings.personality,
            label = { it.displayName },
            sub = { it.tagline },
        ) { p -> onChange { it.copy(personality = p) } }

        SectionTitle("British voices (recommended)")
        Text(
            "Neural voices recorded from real British speakers. Free, one-off download, then they work offline.",
            color = GColors.TextDim, fontSize = 13.sp,
        )
        britishVoices.forEach { v ->
            val inUse = settings.voiceName == v.info.settingKey
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(if (inUse) GColors.SurfaceHigh else GColors.Surface)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(v.info.title, style = MaterialTheme.typography.titleMedium)
                        Text(v.info.description, color = GColors.TextDim, fontSize = 13.sp)
                    }
                    if (inUse) Text("IN USE", color = GColors.Ok, fontWeight = FontWeight.Black, fontSize = 12.sp)
                }
                when {
                    v.progress != null -> {
                        LinearProgressIndicator(progress = { v.progress }, modifier = Modifier.fillMaxWidth(), color = GColors.Accent)
                        Text(if (v.progress >= 0.95f) "Unpacking…" else "Downloading… ${(v.progress * 100).roundToInt()}%", color = GColors.TextDim, fontSize = 13.sp)
                    }
                    !v.installed -> SmallButton("Download (${v.info.sizeMb} MB)") { onDownload(v.info) }
                    else -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!inUse) SmallButton("Use this voice") { onChooseVoice(v.info.settingKey) }
                        else SmallButton("Play sample") { onTest() }
                        SmallButton("Delete", primary = false) { onDelete(v.info) }
                    }
                }
                v.error?.let { Text(it, color = GColors.Danger, fontSize = 13.sp) }
                Text(v.info.licence, color = GColors.TextDim, fontSize = 11.sp)
            }
        }

        SectionTitle("Phone voices")
        voiceStatus.error?.takeIf { !settings.voiceName.startsWith("piper:") }?.let { Text(it, color = GColors.Accent, fontSize = 13.sp) }
        if (voices.isNotEmpty()) {
            val auto = VoiceOption("", "Automatic — phone's best voice", natural = true, needsInternet = false)
            val all = listOf(auto) + voices
            RadioList(
                options = all,
                selected = all.firstOrNull { it.name == settings.voiceName } ?: if (settings.voiceName.startsWith("piper:")) null else auto,
                label = { it.label },
            ) { v -> onChooseVoice(v.name) }
        }
        BigButton("Phone's speech settings") {
            runCatching {
                context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        Text(
            "Phone voices are generic. If one sounds robotic, use a British voice above.",
            color = GColors.TextDim, fontSize = 13.sp,
        )
    }
}

@Composable
fun ComedyScreen(settings: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit, onTest: (Situation) -> Unit, onBack: () -> Unit) {
    ScreenScaffold("Comedy settings", onBack) {
        Text(
            "Jokes never interrupt warnings. They're dropped whenever anything important needs saying.",
            color = GColors.TextDim, fontSize = 13.sp,
        )
        SectionTitle("Language")
        RadioList(ComedyLevel.entries.toList(), settings.comedyLevel, { it.label }, { it.description }) { l ->
            onChange { it.copy(comedyLevel = l) }
        }
        SectionTitle("Dark humour: ${listOf("None", "A bit", "Grim", "Bleak")[settings.darkness]}")
        Slider(
            value = settings.darkness.toFloat(), valueRange = 0f..3f, steps = 2,
            onValueChange = { v -> onChange { it.copy(darkness = v.roundToInt()) } },
        )
        SectionTitle("Joke frequency")
        RadioList(JokeFrequency.entries.toList(), settings.jokeFrequency, { it.label }) { f ->
            onChange { it.copy(jokeFrequency = f) }
        }
        SectionTitle("Try it")
        BigButton("Random chatter") { onTest(Situation.CHATTER) }
        BigButton("Missed turning") { onTest(Situation.MISSED_TURN) }
        BigButton("Roadworks") { onTest(Situation.ROADWORKS) }
        BigButton("Arrival") { onTest(Situation.ARRIVAL) }
    }
}

@Composable
fun SpeedScreen(settings: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit, onBack: () -> Unit) {
    ScreenScaffold("Speed settings", onBack) {
        SwitchRow("Over-limit warnings", "Spoken + red speedo when over the limit", settings.speedWarnings) { v ->
            onChange { it.copy(speedWarnings = v) }
        }
        SectionTitle("Warn when over the limit by more than ${settings.toleranceMph} mph")
        Slider(
            value = settings.toleranceMph.toFloat(), valueRange = 0f..10f, steps = 9,
            onValueChange = { v -> onChange { it.copy(toleranceMph = v.roundToInt()) } },
        )
        SwitchRow("Announce limit changes", "Says the new limit when it changes", settings.limitChangeAlerts) { v ->
            onChange { it.copy(limitChangeAlerts = v) }
        }
        SwitchRow("Speed camera alerts", "Fixed cameras from OpenStreetMap community data", settings.cameraAlerts) { v ->
            onChange { it.copy(cameraAlerts = v) }
        }
        Column(Modifier.clip(RoundedCornerShape(16.dp)).background(GColors.SurfaceHigh).padding(14.dp)) {
            Text("How limits are shown", fontWeight = FontWeight.Bold)
            Text("• Signed limit — the road is tagged with its limit in OpenStreetMap.", color = GColors.TextDim, fontSize = 13.sp)
            Text("• National limit (car) — worked out from a national-speed-limit tag or motorway class. Lower limits apply to vans, towing and HGVs.", color = GColors.TextDim, fontSize = 13.sp)
            Text("• ? — no reliable data. The app will not guess, and won't warn.", color = GColors.TextDim, fontSize = 13.sp)
            Text("GPS speed can differ slightly from your speedometer. Always obey the signs.", color = GColors.TextDim, fontSize = 13.sp)
        }
    }
}

@Composable
fun MapSettingsScreen(settings: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit, onBack: () -> Unit) {
    ScreenScaffold("Map settings", onBack) {
        SectionTitle("Night mode")
        RadioList(NightMode.entries.toList(), settings.nightMode, { it.label }) { m ->
            onChange { it.copy(nightMode = m) }
        }
        Text("Map: OpenFreeMap (OpenStreetMap data). Speed cameras show as amber dots.", color = GColors.TextDim, fontSize = 13.sp)
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    ScreenScaffold("About & data sources", onBack) {
        val lines = listOf(
            "Map data" to "© OpenStreetMap contributors, available under the Open Database Licence (ODbL).",
            "Map tiles" to "OpenFreeMap © OpenMapTiles, data from OpenStreetMap.",
            "Speed limits & cameras" to "OpenStreetMap community data via the Overpass API. Not an official or complete camera list. Unknown limits are shown as '?' — never guessed.",
            "Voice" to "British voices: Piper neural voices (OpenSLR 83 UK & Ireland dialect recordings, CC BY-SA 4.0; University of Edinburgh recordings, CC BY 4.0) run with sherpa-onnx (Apache 2.0). Or your phone's own text-to-speech. Personalities change wording, not accent.",
            "Map engine" to "MapLibre Native (BSD licence).",
            "Routing" to "OpenStreetMap data via the FOSSGIS Valhalla test server (max 1 request per second, no guarantee).",
            "Search" to "Postcodes: postcodes.io (Contains OS data © Crown copyright and database right). Places: Photon by komoot (OpenStreetMap).",
            "Build" to "Version 0.4 — Stages 1–4. Roadworks, traffic, average-speed zones and hazard reports are not built yet.",
        )
        lines.forEach { (t, b) ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(GColors.Surface).padding(14.dp)) {
                Text(t, fontWeight = FontWeight.Bold)
                Text(b, color = GColors.TextDim)
            }
        }
    }
}
