package com.gobshite.satnav.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star as OutlinedStar
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gobshite.satnav.drive.DriveUiState
import com.gobshite.satnav.navigation.NavState
import com.gobshite.satnav.roaddata.Geo
import com.gobshite.satnav.roaddata.RoadDataStatus
import com.gobshite.satnav.roaddata.SpeedLimit
import com.gobshite.satnav.search.Place
import com.gobshite.satnav.settings.AppSettings
import com.gobshite.satnav.ui.theme.GColors
import kotlin.math.roundToInt

private val Glass = Color(0xEB000000) // black at ~92%
private val StripShape = RoundedCornerShape(22.dp)

@Composable
fun DriveScreen(
    state: DriveUiState,
    settings: AppSettings,
    nav: NavState,
    favourites: List<Place>,
    onOpenMenu: () -> Unit,
    onOpenSearch: () -> Unit,
    onSelectRoute: (Int) -> Unit,
    onStart: () -> Unit,
    onEnd: () -> Unit,
    onSetAvoid: (Boolean, Boolean) -> Unit,
    onToggleFavourite: (Place) -> Unit,
    onReport: (com.gobshite.satnav.reports.ReportKind) -> Unit = {},
    onLongPress: (com.gobshite.satnav.roaddata.LatLon) -> Unit = {},
    micState: com.gobshite.satnav.voice.MicState = com.gobshite.satnav.voice.MicState.OFF,
    onTalk: () -> Unit = {},
) {
    var recentre by remember { mutableIntStateOf(0) }

    val preview = nav as? NavState.Previewing
    val navigating = nav as? NavState.Navigating
    val mainRoute = navigating?.route?.points ?: preview?.routes?.getOrNull(preview.selected)?.points
    val altRoutes = preview?.routes?.filterIndexed { i, _ -> i != preview.selected }?.map { it.points }.orEmpty()
    val destination = when (nav) {
        is NavState.Previewing -> nav.destination.latLon
        is NavState.Navigating -> nav.destination.latLon
        is NavState.Arrived -> nav.destination.latLon
        NavState.Idle -> null
    }
    val camMode = when {
        preview != null -> MapCameraMode.OVERVIEW
        navigating != null -> MapCameraMode.NAVIGATE
        else -> MapCameraMode.FOLLOW
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(GColors.Background)) {
        MapLibreMap(
            modifier = Modifier.fillMaxSize(),
            night = state.night,
            location = state.location,
            cameras = state.cameras,
            recentreToken = recentre,
            mainRoute = mainRoute,
            altRoutes = altRoutes,
            destination = destination,
            cameraMode = camMode,
            // Not mid-journey: a stray hold while driving shouldn't swap the route.
            onLongPress = { if (navigating == null) onLongPress(it) },
        )

        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val barMod = Modifier.fillMaxWidth().widthIn(max = 720.dp)
            when (nav) {
                is NavState.Navigating -> TurnBar(nav, barMod)
                is NavState.Arrived -> ArrivedBar(nav.destination, onEnd, barMod)
                is NavState.Previewing -> DestinationBar(nav.destination, favourites.any { it.sameAs(nav.destination) }, barMod) {
                    onToggleFavourite(nav.destination)
                }
                NavState.Idle -> Unit
            }
            state.camera?.let { CameraBar(it.distanceM, it.camera.maxspeedMph, barMod) }
            state.zone?.let { ZoneBar(it, barMod) }
            state.reportAhead?.let { ReportBar(it, barMod) }
            StatusLine(state)
            state.reportMessage?.let {
                Text(it, color = GColors.Ok, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                    modifier = barMod.clip(StripShape).background(Glass).padding(horizontal = 16.dp, vertical = 10.dp))
            }
            Spacer(Modifier.weight(1f))

            if (preview != null) {
                RoutePreviewSheet(preview, settings, onSelectRoute, onStart, onEnd, onSetAvoid, barMod)
            } else {
                var reporting by remember { androidx.compose.runtime.mutableStateOf(false) }
                if (reporting) {
                    // Big two-column grid: one tap reports and closes.
                    Column(
                        barMod.clip(StripShape).background(Glass).border(1.dp, GColors.Amber.copy(alpha = 0.5f), StripShape).padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("What's ahead?", color = Color.White, fontWeight = FontWeight.Black, fontSize = 18.sp, modifier = Modifier.padding(start = 4.dp))
                        com.gobshite.satnav.reports.ReportKind.entries.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                pair.forEach { k ->
                                    ReportChoice("${k.icon}  ${k.label}", Color(k.colour), Modifier.weight(1f)) { reporting = false; onReport(k) }
                                }
                                if (pair.size == 1) ReportChoice("✕  Cancel", GColors.TextDim, Modifier.weight(1f)) { reporting = false }
                            }
                        }
                        if (com.gobshite.satnav.reports.ReportKind.entries.size % 2 == 0) {
                            ReportChoice("✕  Cancel", GColors.TextDim, Modifier.fillMaxWidth()) { reporting = false }
                        }
                    }
                } else Row(barMod, verticalAlignment = Alignment.CenterVertically) {
                    ReportChoice("Report", GColors.Amber, Modifier.width(110.dp)) { reporting = true }
                    Spacer(Modifier.width(10.dp))
                    val listening = micState == com.gobshite.satnav.voice.MicState.LISTENING || micState == com.gobshite.satnav.voice.MicState.THINKING
                    ReportChoice(
                        when (micState) {
                            com.gobshite.satnav.voice.MicState.LISTENING -> "🎙 Listening…"
                            com.gobshite.satnav.voice.MicState.THINKING -> "🎙 …"
                            com.gobshite.satnav.voice.MicState.WAITING_FOR_WAKE -> "🎙 Say \"Mouthy\""
                            else -> "🎙 Talk"
                        },
                        if (listening) GColors.Ok else GColors.Accent, Modifier.width(170.dp),
                    ) { onTalk() }
                    Spacer(Modifier.weight(1f))
                    GhostIcon(Icons.Filled.LocationOn, "Re-centre map", GColors.Accent) { recentre++ }
                }
                BottomStrip(state, navigating, onOpenSearch, onOpenMenu, onEnd, barMod)
            }
        }
    }
}

// ---------- Bottom strip: speed · limit · info · actions ----------

@Composable
private fun BottomStrip(
    state: DriveUiState,
    navigating: NavState.Navigating?,
    onSearch: () -> Unit,
    onMenu: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier,
) {
    val over = state.overLimit
    Row(
        modifier.clip(StripShape).background(Glass)
            .border(1.dp, if (over) GColors.Danger else GColors.Accent.copy(alpha = 0.35f), StripShape)
            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Speed
        val speed = state.speedMph?.let { if (it < 2) 0 else it }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(66.dp)) {
            Text(
                speed?.toString() ?: "–", fontSize = 40.sp, lineHeight = 42.sp, fontWeight = FontWeight.Black,
                color = if (over) GColors.Danger else Color.White,
            )
            Text("MPH", fontSize = 10.sp, color = GColors.TextDim, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        }
        Spacer(Modifier.width(8.dp))
        LimitSign(state.limit, size = 50.dp)
        Spacer(Modifier.width(14.dp))

        // Middle: journey info when navigating, road name otherwise
        Column(Modifier.weight(1f)) {
            if (navigating != null) {
                val p = navigating.progress
                val remainingS = p?.remainingS ?: navigating.route.durationS
                val remainingM = p?.remainingM ?: navigating.route.distanceM
                val eta = java.time.LocalTime.now().plusSeconds(remainingS.toLong())
                    .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
                Text(eta, fontSize = 24.sp, fontWeight = FontWeight.Black, color = GColors.Ok)
                Text("${formatDuration(remainingS)} · ${Geo.shortDistance(remainingM)}", fontSize = 13.sp, color = GColors.TextDim, maxLines = 1)
            } else {
                Text(
                    state.roadName ?: " ", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "Where to?", fontSize = 13.sp, color = GColors.Accent,
                    modifier = Modifier.clickable(onClick = onSearch).padding(vertical = 2.dp),
                )
            }
        }

        // Actions
        if (navigating != null) {
            Text(
                "END", color = GColors.Danger, fontWeight = FontWeight.Black, fontSize = 16.sp, letterSpacing = 1.sp,
                modifier = Modifier.clip(RoundedCornerShape(14.dp)).border(1.5.dp, GColors.Danger, RoundedCornerShape(14.dp))
                    .clickable(onClick = onEnd).padding(horizontal = 16.dp, vertical = 14.dp),
            )
        } else {
            GhostIcon(Icons.Filled.Search, "Where to?", GColors.Accent, onSearch)
            GhostIcon(Icons.Filled.Menu, "Menu", Color.White, onMenu)
        }
    }
}

@Composable
private fun GhostIcon(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(52.dp)) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(28.dp))
    }
}

/** Only shown when something is wrong — otherwise the screen stays clean. */
@Composable
private fun StatusLine(state: DriveUiState) {
    val msg = when {
        !state.hasFix -> "Waiting for GPS…"
        state.roadDataStatus == RoadDataStatus.ERROR && state.roadName == null -> "Speed-limit data unavailable"
        else -> null
    } ?: return
    Text(msg, fontSize = 12.sp, color = GColors.TextDim, modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Glass).padding(horizontal = 10.dp, vertical = 4.dp))
}

// ---------- Top bars ----------

@Composable
private fun TurnBar(nav: NavState.Navigating, modifier: Modifier) {
    val p = nav.progress
    val m = p?.next
    Row(
        modifier.clip(StripShape).background(Glass).border(1.dp, GColors.Accent.copy(alpha = 0.35f), StripShape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            m?.arrow ?: "↑", fontSize = 46.sp, color = GColors.Accent, fontWeight = FontWeight.Black,
            modifier = Modifier.width(60.dp), textAlign = TextAlign.Center,
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                when {
                    nav.rerouting -> "Recalculating…"
                    p == null -> "Starting…"
                    else -> Geo.shortDistance(p.distanceToNextM)
                },
                color = Color.White, fontWeight = FontWeight.Black, fontSize = 28.sp,
            )
            Text(
                m?.instruction ?: nav.route.maneuvers.firstOrNull()?.instruction ?: "",
                color = GColors.TextDim, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ArrivedBar(place: Place, onDone: () -> Unit, modifier: Modifier) {
    Row(
        modifier.clip(StripShape).background(Glass).border(1.dp, GColors.Ok.copy(alpha = 0.6f), StripShape).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("⚑", fontSize = 36.sp, color = GColors.Ok, modifier = Modifier.width(50.dp), textAlign = TextAlign.Center)
        Column(Modifier.weight(1f)) {
            Text("Arrived", color = Color.White, fontWeight = FontWeight.Black, fontSize = 22.sp)
            Text(place.name, color = GColors.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            "DONE", color = GColors.Ok, fontWeight = FontWeight.Black,
            modifier = Modifier.clip(RoundedCornerShape(14.dp)).border(1.5.dp, GColors.Ok, RoundedCornerShape(14.dp))
                .clickable(onClick = onDone).padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun DestinationBar(place: Place, isFavourite: Boolean, modifier: Modifier, onToggleFavourite: () -> Unit) {
    Row(
        modifier.clip(StripShape).background(Glass).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(place.name, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (place.address.isNotBlank()) Text(place.address, color = GColors.TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        GhostIcon(
            if (isFavourite) Icons.Filled.Star else Icons.Outlined.OutlinedStar,
            if (isFavourite) "Remove favourite" else "Add favourite", GColors.Accent, onToggleFavourite,
        )
    }
}

@Composable
private fun CameraBar(distanceM: Double, limit: Int?, modifier: Modifier) {
    val yards = (Geo.metresToYards(distanceM) / 10).roundToInt() * 10
    Row(
        modifier.clip(StripShape).background(Glass).border(1.5.dp, GColors.Amber, StripShape)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("◉", color = GColors.Amber, fontSize = 22.sp)
        Spacer(Modifier.width(10.dp))
        Text("Speed camera", color = GColors.Amber, fontWeight = FontWeight.Black, fontSize = 18.sp, modifier = Modifier.weight(1f))
        Text("$yards yd" + (limit?.let { " · $it" } ?: ""), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
    }
}

@Composable
private fun ReportChoice(label: String, colour: Color, modifier: Modifier, onClick: () -> Unit) {
    Text(
        label, color = colour, fontWeight = FontWeight.Black, fontSize = 16.sp, textAlign = TextAlign.Center, maxLines = 1,
        modifier = modifier.clip(StripShape).background(Glass).border(1.5.dp, colour, StripShape)
            .clickable(onClick = onClick).padding(vertical = 14.dp),
    )
}

@Composable
private fun ReportBar(r: com.gobshite.satnav.drive.ReportAheadUi, modifier: Modifier) {
    val colour = Color(r.kind.colour)
    val yards = (Geo.metresToYards(r.distanceM) / 10).roundToInt() * 10
    Row(
        modifier.clip(StripShape).background(Glass).border(1.5.dp, colour, StripShape)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(r.kind.icon, fontSize = 22.sp)
        Spacer(Modifier.width(10.dp))
        Text("${r.kind.label} reported", color = colour, fontWeight = FontWeight.Black, fontSize = 17.sp, modifier = Modifier.weight(1f))
        val ago = if (r.minutesAgo < 120) "${r.minutesAgo} min ago" else "${r.minutesAgo / 60} h ago"
        Text("$yards yd · $ago", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
private fun ZoneBar(z: com.gobshite.satnav.drive.ZoneUi, modifier: Modifier) {
    val colour = if (z.over) GColors.Danger else GColors.Amber
    Row(
        modifier.clip(StripShape).background(Glass).border(1.5.dp, colour, StripShape)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("⏱", color = colour, fontSize = 22.sp)
        Spacer(Modifier.width(10.dp))
        Text("Average speed check", color = colour, fontWeight = FontWeight.Black, fontSize = 17.sp, modifier = Modifier.weight(1f))
        Text(
            listOfNotNull(z.averageMph?.let { "avg $it" }, z.limitMph?.let { "limit $it" }).joinToString(" · "),
            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp,
        )
    }
}

// ---------- Route preview ----------

@Composable
private fun RoutePreviewSheet(
    preview: NavState.Previewing,
    settings: AppSettings,
    onSelectRoute: (Int) -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onSetAvoid: (Boolean, Boolean) -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier.clip(StripShape).background(Glass).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when {
            preview.loading -> Text("Finding routes…", fontSize = 17.sp, color = GColors.Accent)
            preview.error != null -> Text(preview.error, color = GColors.Danger)
            else -> preview.routes.forEachIndexed { i, r ->
                val sel = i == preview.selected
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .border(1.dp, if (sel) GColors.Accent else Color.Transparent, RoundedCornerShape(14.dp))
                        .clickable { onSelectRoute(i) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(if (sel) GColors.Accent else GColors.TextDim))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(formatDuration(r.durationS), fontWeight = FontWeight.Black, fontSize = 20.sp, color = if (sel) Color.White else GColors.TextDim)
                        val tags = listOfNotNull(Geo.shortDistance(r.distanceM), r.viaLabel.ifBlank { null }, if (r.hasToll) "tolls" else null)
                        Text(tags.joinToString(" · "), color = GColors.TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (i == 0) Text("FASTEST", color = GColors.Ok, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NeonChip("No motorways", settings.avoidMotorways) { onSetAvoid(!settings.avoidMotorways, settings.avoidTolls) }
            NeonChip("No tolls", settings.avoidTolls) { onSetAvoid(settings.avoidMotorways, !settings.avoidTolls) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Cancel", color = GColors.TextDim, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                modifier = Modifier.clickable(onClick = onCancel).padding(horizontal = 16.dp, vertical = 16.dp),
            )
            val enabled = preview.routes.isNotEmpty() && !preview.loading
            Text(
                "GO", color = if (enabled) Color.Black else GColors.TextDim, fontWeight = FontWeight.Black, fontSize = 20.sp,
                letterSpacing = 2.sp, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(16.dp))
                    .background(if (enabled) GColors.Accent else GColors.SurfaceHigh)
                    .clickable(enabled = enabled, onClick = onStart).padding(top = 14.dp),
            )
        }
    }
}

@Composable
private fun NeonChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent,
            labelColor = GColors.TextDim,
            selectedContainerColor = GColors.Accent.copy(alpha = 0.15f),
            selectedLabelColor = GColors.Accent,
        ),
    )
}

fun formatDuration(seconds: Double): String {
    val mins = (seconds / 60).roundToInt().coerceAtLeast(1)
    return if (mins < 60) "$mins min" else "${mins / 60} h ${mins % 60} min"
}

// ---------- Speed-limit sign (UK style: white disc, red ring) ----------

@Composable
fun LimitSign(limit: SpeedLimit, size: Dp) {
    val ring = when (limit) {
        is SpeedLimit.Verified, is SpeedLimit.Implied -> Color(0xFFE0102A)
        SpeedLimit.Unknown -> Color(0xFF3A3D48)
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(size).clip(CircleShape)
                .background(if (limit == SpeedLimit.Unknown) Color(0xFF15161C) else Color.White)
                .border(size * 0.11f, ring, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                limit.mphOrNull?.toString() ?: "?",
                fontSize = (size.value * 0.4f).sp, fontWeight = FontWeight.Black,
                color = if (limit == SpeedLimit.Unknown) GColors.TextDim else Color.Black, textAlign = TextAlign.Center,
            )
        }
        if (limit is SpeedLimit.Implied) Text("NSL", fontSize = 9.sp, color = GColors.TextDim, fontWeight = FontWeight.Bold)
    }
}
