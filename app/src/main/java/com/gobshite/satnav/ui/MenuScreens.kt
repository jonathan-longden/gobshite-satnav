package com.gobshite.satnav.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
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
import com.gobshite.satnav.voice.PiperCatalogue
import com.gobshite.satnav.voice.PiperVoiceInfo
import com.gobshite.satnav.voice.PiperVoiceUi
import com.gobshite.satnav.voice.VoiceOption
import com.gobshite.satnav.voice.VoiceStatus
import com.gobshite.satnav.voice.VoiceStyle
import kotlin.math.roundToInt

enum class Screen { DRIVE, MENU, NAVIGATE, FAVOURITES, RECENTS, VOICE, COMEDY, SPEED, MAP, ABOUT }

// ---------- Shared building blocks (no boxes: rows + hairlines) ----------

@Composable
fun ScreenScaffold(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize()
            // Catch stray touches so the map underneath doesn't pan while a menu is open.
            // (A silent click catcher: buttons and text boxes on top still get every tap.)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .background(GColors.Background).safeDrawingPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().widthIn(max = 720.dp).padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(56.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = GColors.Accent, modifier = Modifier.size(28.dp))
            }
            Text(title, fontSize = 26.sp, fontWeight = FontWeight.Black)
        }
        Column(
            Modifier.fillMaxWidth().widthIn(max = 720.dp).verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
        ) { content() }
    }
}

@Composable
private fun Hairline() = HorizontalDivider(color = GColors.Line, thickness = 1.dp)

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(), color = GColors.Accent, fontWeight = FontWeight.Black, fontSize = 12.sp, letterSpacing = 1.5.sp,
        modifier = Modifier.padding(top = 24.dp, bottom = 6.dp),
    )
}

@Composable
private fun Note(text: String) = Text(text, color = GColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(vertical = 4.dp))

@Composable
private fun <T> RadioList(options: List<T>, selected: T?, label: (T) -> String, sub: (T) -> String? = { null }, onSelect: (T) -> Unit) {
    Column {
        options.forEachIndexed { i, opt ->
            if (i > 0) Hairline()
            Row(
                Modifier.fillMaxWidth().heightIn(min = 58.dp).selectable(selected = opt == selected) { onSelect(opt) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(label(opt), fontSize = 17.sp, color = if (opt == selected) Color.White else Color.White.copy(alpha = 0.85f))
                    sub(opt)?.let { Text(it, color = GColors.TextDim, fontSize = 13.sp) }
                }
                RadioButton(
                    selected = opt == selected, onClick = null,
                    colors = RadioButtonDefaults.colors(selectedColor = GColors.Accent, unselectedColor = GColors.TextDim),
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp)
            subtitle?.let { Text(it, color = GColors.TextDim, fontSize = 13.sp) }
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = GColors.Accent, checkedThumbColor = Color.Black, uncheckedTrackColor = GColors.SurfaceHigh),
        )
    }
    Hairline()
}

@Composable
private fun NeonSlider(value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, onChange: (Float) -> Unit) {
    Slider(
        value = value, valueRange = range, steps = steps, onValueChange = onChange,
        colors = SliderDefaults.colors(thumbColor = GColors.Accent, activeTrackColor = GColors.Accent, inactiveTrackColor = GColors.SurfaceHigh),
    )
}

/** Text-only neon button: outlined (secondary) or filled cyan (primary). */
@Composable
private fun NeonButton(text: String, primary: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Text(
        text, fontWeight = FontWeight.Bold, fontSize = 15.sp,
        color = if (primary) Color.Black else GColors.Accent,
        modifier = modifier.clip(shape)
            .then(if (primary) Modifier.background(GColors.Accent) else Modifier.border(1.dp, GColors.Accent.copy(alpha = 0.6f), shape))
            .clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
    )
}

// ---------- Main menu ----------

private data class MenuItem(val number: Int, val title: String, val subtitle: String, val target: Screen?)

@Composable
fun MainMenu(onBack: () -> Unit, onOpen: (Screen) -> Unit) {
    val items = listOf(
        MenuItem(1, "Navigate", "Postcode or place", Screen.NAVIGATE),
        MenuItem(2, "Voice", "Mouthy's voice and downloads", Screen.VOICE),
        MenuItem(3, "Comedy settings", "Filth, darkness, frequency", Screen.COMEDY),
        MenuItem(4, "Speed settings", "Warnings, tolerance, cameras", Screen.SPEED),
        MenuItem(5, "Map & offline search", "Dark or light, search with no signal", Screen.MAP),
        MenuItem(6, "Report something on the road", "Use the Report button on the map", null),
        MenuItem(7, "Favourites", "Starred places", Screen.FAVOURITES),
        MenuItem(8, "Recent journeys", "Where you've been", Screen.RECENTS),
        MenuItem(9, "About & data sources", "Licences and limitations", Screen.ABOUT),
    )
    ScreenScaffold("Menu", onBack) {
        items.forEachIndexed { i, item ->
            if (i > 0) Hairline()
            val enabled = item.target != null
            Row(
                Modifier.fillMaxWidth().heightIn(min = 70.dp)
                    .clickable(enabled = enabled) { item.target?.let(onOpen) }
                    .alpha(if (enabled) 1f else 0.35f)
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    item.number.toString().padStart(2, '0'), color = GColors.Accent, fontWeight = FontWeight.Black,
                    fontSize = 15.sp, modifier = Modifier.width(44.dp),
                )
                Column {
                    Text(item.title, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Text(item.subtitle, color = GColors.TextDim, fontSize = 13.sp)
                }
            }
        }
    }
}

// ---------- Voice ----------

@Composable
fun VoiceScreen(
    settings: AppSettings,
    voiceStatus: VoiceStatus,
    voices: List<VoiceOption>,
    britishVoices: List<PiperVoiceUi>,
    onChange: ((AppSettings) -> AppSettings) -> Unit,
    onTest: () -> Unit,
    onChooseVoice: (String) -> Unit,
    onChoosePersonality: (Personality) -> Unit,
    onSetMatchVoice: (Boolean) -> Unit,
    onSetVoiceStyle: (VoiceStyle) -> Unit,
    onDownload: (PiperVoiceInfo) -> Unit,
    onDelete: (PiperVoiceInfo) -> Unit,
    onBack: () -> Unit,
    onChooseMouthy: (com.gobshite.satnav.voice.MouthyVoiceChoice) -> Unit = {},
) {
    val context = LocalContext.current
    val pack = britishVoices.firstOrNull { it.info.id == PiperCatalogue.PACK_ID }
    val usingPack = settings.matchVoice && pack?.installed == true
    var showMore by remember { mutableStateOf(false) }

    ScreenScaffold("Choose your voice", onBack) {
        // Quick voices pack — the main thing.
        if (pack != null && !pack.installed) {
            SectionTitle("Quick voices")
            Text(pack.info.description, fontSize = 15.sp, modifier = Modifier.padding(bottom = 10.dp))
            val progress = pack.progress
            if (progress != null) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = GColors.Accent, trackColor = GColors.SurfaceHigh)
                Note(if (progress >= 0.95f) "Unpacking…" else "Downloading… ${(progress * 100).roundToInt()}%")
            } else {
                NeonButton("Download quick voices (${pack.info.sizeMb} MB)", primary = true) { onDownload(pack.info) }
            }
            pack.error?.let { Text(it, color = GColors.Danger, fontSize = 13.sp) }
            Note("Downloads automatically on Wi-Fi. Until then, your phone's own voice is used.")
        }

        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NeonButton("▶  Play sample", primary = true) { onTest() }
        }
        Note("Speaking with: ${voiceStatus.voiceDescription}")
        voiceStatus.error?.let { Text(it, color = GColors.Amber, fontSize = 13.sp, modifier = Modifier.padding(vertical = 4.dp)) }

        SectionTitle("Voice style")
        val natural = britishVoices.firstOrNull { it.info.id == PiperCatalogue.NATURAL_ID }
        RadioList(
            options = VoiceStyle.entries.toList(),
            selected = settings.voiceStyle,
            label = { it.label },
            sub = { it.description },
        ) { st -> onSetVoiceStyle(st) }
        if (settings.voiceStyle != VoiceStyle.REGIONAL && natural != null && !natural.installed) {
            val np = natural.progress
            if (np != null) {
                LinearProgressIndicator(progress = { np }, modifier = Modifier.fillMaxWidth(), color = GColors.Accent, trackColor = GColors.SurfaceHigh)
                Note(if (np >= 0.95f) "Unpacking natural voices…" else "Downloading natural voices… ${(np * 100).roundToInt()}%")
            } else {
                NeonButton("Download natural voices (${natural.info.sizeMb} MB)", primary = true) { onDownload(natural.info) }
                Note("Best on Wi-Fi. Until it's done, the quick voice is used.")
            }
            natural.error?.let { Text(it, color = GColors.Danger, fontSize = 13.sp) }
        }
        if (settings.voiceStyle != VoiceStyle.REGIONAL && natural?.installed == true) {
            Note("Mouthy's own voice. Jokes are prepared in the background — give it a minute or two after first install.")
        }

        SectionTitle("Mouthy")
        Note("One voice, all mouth. Foul-mouthed, miserable, and always right. Tone him down in Comedy settings if the kids are in the car.")
        SectionTitle("Mouthy's voice")
        val choices = com.gobshite.satnav.voice.MouthyVoices.all
        val current = when {
            settings.voiceStyle == VoiceStyle.REGIONAL && settings.voiceName.startsWith("piper:") -> choices.firstOrNull { it.key == settings.voiceName }
            settings.voiceStyle != VoiceStyle.REGIONAL -> choices.getOrNull(settings.mouthyVoice)
            else -> null
        }
        RadioList(choices, current, { it.title }, { c ->
            val v = britishVoices.firstOrNull { it.info.settingKey == c.key.substringBefore('#') }
            when {
                v == null -> c.sub
                v.progress != null -> "Downloading… ${(v.progress * 100).roundToInt()}% — switches over by itself"
                !v.installed -> c.sub + " · ${v.info.sizeMb} MB download"
                else -> c.sub
            }
        }) { c -> onChooseMouthy(c) }
        Note("Accent voices are real people, so the accent's there but gentler than down the pub. They speak instantly. The three natural ones sound smoothest.")

        SwitchRow("Listen for \"Mouthy\"", "Say \"Mouthy\" then: take me to…, report police here, pothole at my location, tell me a joke, shut up. Only while the app's open.", settings.wakeWord) { v ->
            onChange { it.copy(wakeWord = v) }
        }
        SwitchRow("Voice on", "Off mutes everything, including warnings", settings.voiceEnabled) { v ->
            onChange { it.copy(voiceEnabled = v) }
        }

        Text(
            if (showMore) "Hide other voices ▲" else "Other voices ▼", color = GColors.Accent, fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable { showMore = !showMore }.padding(vertical = 18.dp),
        )
        if (showMore) {
            if (usingPack) Note("Turn off \"Mouthy's own voice\" to use one of these instead.")
            britishVoices.filter { it.info.id != PiperCatalogue.PACK_ID && it.info.id != PiperCatalogue.NATURAL_ID }.forEachIndexed { i, v ->
                if (i > 0) Hairline()
                val inUse = !usingPack && settings.voiceName == v.info.settingKey
                Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(v.info.title, fontSize = 17.sp)
                            Text("${v.info.sizeMb} MB · ${v.info.licence}", color = GColors.TextDim, fontSize = 12.sp)
                        }
                        if (inUse) Text("IN USE", color = GColors.Ok, fontWeight = FontWeight.Black, fontSize = 11.sp)
                    }
                    val progress = v.progress
                    when {
                        progress != null -> LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = GColors.Accent, trackColor = GColors.SurfaceHigh)
                        !v.installed -> NeonButton("Download") { onDownload(v.info) }
                        else -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (!inUse) NeonButton("Use", primary = true) { onChooseVoice(v.info.settingKey) }
                            NeonButton("Delete") { onDelete(v.info) }
                        }
                    }
                    v.error?.let { Text(it, color = GColors.Danger, fontSize = 13.sp) }
                }
            }
            SectionTitle("Phone voices")
            Note("Generic and often robotic. Only used if you pick one here, or before the quick voices download.")
            if (voices.isNotEmpty()) {
                val auto = VoiceOption("", "Phone's best voice", natural = true, needsInternet = false)
                val all = listOf(auto) + voices
                RadioList(
                    options = all,
                    selected = if (usingPack || settings.voiceName.startsWith("piper:")) null else all.firstOrNull { it.name == settings.voiceName } ?: auto,
                    label = { it.label },
                ) { v -> onChooseVoice(v.name) }
            }
            NeonButton("Phone's speech settings", modifier = Modifier.padding(top = 12.dp)) {
                runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            if (pack?.installed == true) {
                NeonButton("Delete quick voices pack", modifier = Modifier.padding(top = 12.dp)) { onDelete(pack.info) }
            }
        }
    }
}

// ---------- Comedy ----------

@Composable
fun ComedyScreen(settings: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit, onTest: (Situation) -> Unit, onBack: () -> Unit) {
    ScreenScaffold("Comedy settings", onBack) {
        Note("Jokes never interrupt warnings or turns. They're dropped whenever anything important needs saying.")
        SectionTitle("Language")
        RadioList(ComedyLevel.entries.toList(), settings.comedyLevel, { it.label }, { it.description }) { l ->
            onChange { it.copy(comedyLevel = l) }
        }
        SectionTitle("Dark humour · ${listOf("None", "A bit", "Grim", "Bleak")[settings.darkness]}")
        NeonSlider(settings.darkness.toFloat(), 0f..3f, 2) { v -> onChange { it.copy(darkness = v.roundToInt()) } }
        SectionTitle("How often")
        RadioList(JokeFrequency.entries.toList(), settings.jokeFrequency, { it.label }) { f ->
            onChange { it.copy(jokeFrequency = f) }
        }
        SectionTitle("Try it")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NeonButton("Chatter") { onTest(Situation.CHATTER) }
            NeonButton("Missed turn") { onTest(Situation.MISSED_TURN) }
        }
        Spacer(Modifier.size(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NeonButton("Roadworks") { onTest(Situation.ROADWORKS) }
            NeonButton("Arrival") { onTest(Situation.ARRIVAL) }
        }
    }
}

// ---------- Speed ----------

@Composable
fun SpeedScreen(settings: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit, onBack: () -> Unit) {
    ScreenScaffold("Speed settings", onBack) {
        SwitchRow("Over-limit warnings", "Spoken, and the speed turns red", settings.speedWarnings) { v -> onChange { it.copy(speedWarnings = v) } }
        SectionTitle("Warn when more than ${settings.toleranceMph} mph over")
        NeonSlider(settings.toleranceMph.toFloat(), 0f..10f, 9) { v -> onChange { it.copy(toleranceMph = v.roundToInt()) } }
        SectionTitle(if (settings.speedoBoost == 0) "Speedo: true GPS speed" else "Speedo: GPS + ${settings.speedoBoost}% to match my car")
        Note("Car speedos read a bit high by law, so the app can look 1–3 mph slower than your dash. Slide this up until they match.")
        NeonSlider(settings.speedoBoost.toFloat(), 0f..10f, 9) { v -> onChange { it.copy(speedoBoost = v.roundToInt()) } }
        SwitchRow("Announce limit changes", "Says the new limit when it changes", settings.limitChangeAlerts) { v -> onChange { it.copy(limitChangeAlerts = v) } }
        SwitchRow("Speed camera alerts", "Fixed cameras from OpenStreetMap community data", settings.cameraAlerts) { v -> onChange { it.copy(cameraAlerts = v) } }
        SectionTitle("How limits are shown")
        Note("Number in a red ring — the road's signed limit from OpenStreetMap.")
        Note("NSL under the sign — national speed limit worked out from the road type (car limits; vans, towing and HGVs are lower).")
        Note("? — no reliable data. The app won't guess, and won't warn.")
        Note("GPS speed can differ slightly from your speedometer. Always obey the signs.")
    }
}

// ---------- Map ----------

@Composable
fun MapSettingsScreen(
    settings: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit, onBack: () -> Unit,
    offline: com.gobshite.satnav.search.OfflineSearchStatus? = null, onDownloadOffline: () -> Unit = {}, onDeleteOffline: () -> Unit = {},
) {
    ScreenScaffold("Map settings", onBack) {
        SectionTitle("Map style")
        RadioList(NightMode.entries.toList(), settings.nightMode, { it.label }) { m -> onChange { it.copy(nightMode = m) } }
        Note("Map: OpenFreeMap (OpenStreetMap data). Speed cameras show as amber dots. Press and hold anywhere on the map to go there.")
        if (offline != null) {
            SectionTitle("Offline search")
            Note("Every UK street, town, village, postcode and loads of places, on your phone, so search works with no signal. About 120 MB to download (260 MB on your phone); downloads by itself on Wi-Fi.")
            Text(offline.progress?.let { "Downloading… ${(it * 100).toInt()}%" } ?: offline.message, fontSize = 16.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                if (offline.progress == null) NeonButton(if (offline.installed) "Update" else "Download", primary = !offline.installed) { onDownloadOffline() }
                if (offline.installed && offline.progress == null) NeonButton("Delete") { onDeleteOffline() }
            }
        }
    }
}

// ---------- About ----------

@Composable
fun AboutScreen(onBack: () -> Unit) {
    ScreenScaffold("About & data sources", onBack) {
        val lines = listOf(
            "Map data" to "© OpenStreetMap contributors, Open Database Licence (ODbL).",
            "Map tiles" to "OpenFreeMap © OpenMapTiles, data from OpenStreetMap.",
            "Speed limits & cameras" to "OpenStreetMap community data via the Overpass API. Not an official or complete camera list. Unknown limits show as '?' — never guessed.",
            "Natural voices" to "Kokoro-82M by hexgrad (Apache 2.0), British voices George, Lewis, Emma and Isabella.",
            "Quick voices" to "Piper VCTK voice trained on the CSTR VCTK Corpus, University of Edinburgh (CC BY 4.0). Other voices: Piper models trained on OpenSLR 83 UK & Ireland dialect recordings (CC BY-SA 4.0) and University of Edinburgh recordings (CC BY 4.0). Speech engine: sherpa-onnx (Apache 2.0).",
            "Routing" to "OpenStreetMap data via the FOSSGIS Valhalla test server (max 1 request per second, no guarantee).",
            "Search" to "Postcodes: postcodes.io (contains OS data © Crown copyright and database right). Places: Photon by komoot (OpenStreetMap).",
            "Map engine" to "MapLibre Native (BSD licence).",
            "Build" to "Mouthy Maps version 0.8 — Stages 1–4. Roadworks, traffic, average-speed zones and hazard reports are not built yet.",
        )
        lines.forEachIndexed { i, (t, b) ->
            if (i > 0) Hairline()
            Column(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
                Text(t, fontWeight = FontWeight.Bold, color = GColors.Accent, fontSize = 14.sp)
                Text(b, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp)
            }
        }
    }
}
