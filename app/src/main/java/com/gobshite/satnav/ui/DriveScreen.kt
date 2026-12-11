package com.gobshite.satnav.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gobshite.satnav.drive.DriveUiState
import com.gobshite.satnav.navigation.NavState
import com.gobshite.satnav.search.Place
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Star as OutlinedStar
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import com.gobshite.satnav.roaddata.Geo
import com.gobshite.satnav.roaddata.RoadDataStatus
import com.gobshite.satnav.roaddata.SpeedLimit
import com.gobshite.satnav.settings.AppSettings
import com.gobshite.satnav.ui.theme.GColors
import kotlin.math.roundToInt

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
        val landscape = maxWidth > maxHeight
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
        )

        val panelWidth = if (landscape) Modifier.width(340.dp).fillMaxHeight() else Modifier.fillMaxSize()
        Column(
            panelWidth.safeDrawingPadding().padding(if (landscape) 10.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (nav) {
                is NavState.Navigating -> TurnPanel(nav)
                is NavState.Arrived -> ArrivedPanel(nav.destination, onEnd)
                is NavState.Previewing -> DestinationHeader(nav.destination, favourites.any { it.sameAs(nav.destination) }) {
                    onToggleFavourite(nav.destination)
                }
                NavState.Idle -> WhereToBar(onOpenSearch)
            }
            StatusChip(state)
            state.camera?.let { CameraCard(it.distanceM, it.camera.maxspeedMph) }
            Spacer(Modifier.weight(1f))
            if (preview != null) {
                RoutePreviewPanel(preview, settings, onSelectRoute, onStart, onEnd, onSetAvoid)
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    SpeedCluster(state)
                    Spacer(Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        RoundButton(Icons.Filled.LocationOn, "Re-centre map", GColors.Surface.copy(alpha = 0.92f), Color.White, 52.dp) { recentre++ }
                        if (navigating == null) RoundButton(Icons.Filled.Menu, "Menu", GColors.Accent, Color.Black, 68.dp, onOpenMenu)
                    }
                }
                if (navigating != null) NavBottomBar(navigating, onEnd)
            }
        }
    }
}

@Composable
private fun WhereToBar(onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(28.dp))
            .background(GColors.Surface.copy(alpha = 0.94f)).clickable(onClick = onClick).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = GColors.Accent, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(12.dp))
        Text("Where to?", fontSize = 18.sp, color = GColors.TextDim)
    }
}

/** Only shown when something is wrong — otherwise the screen stays clean. */
@Composable
private fun StatusChip(state: DriveUiState) {
    val msg = when {
        !state.hasFix -> "Waiting for GPS…"
        state.roadDataStatus == RoadDataStatus.ERROR && state.roadName == null -> "Speed-limit data unavailable"
        else -> null
    } ?: return
    Text(
        msg, fontSize = 13.sp, color = Color.White,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.7f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

@Composable
private fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, bg: Color, fg: Color, size: Dp, onClick: () -> Unit) {
    FilledIconButton(
        onClick = onClick, modifier = Modifier.size(size),
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = bg, contentColor = fg),
    ) { Icon(icon, contentDescription = label, modifier = Modifier.size(size * 0.45f)) }
}

/** Speed + limit in one compact card, road name underneath. */
@Composable
private fun SpeedCluster(state: DriveUiState) {
    val bg = if (state.overLimit) GColors.Danger else GColors.Surface.copy(alpha = 0.94f)
    val speed = state.speedMph?.let { if (it < 2) 0 else it }
    Column(Modifier.clip(RoundedCornerShape(24.dp)).background(bg).padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(84.dp)) {
                Text(speed?.toString() ?: "–", fontSize = 52.sp, fontWeight = FontWeight.Black, color = Color.White, lineHeight = 54.sp)
                Text("mph", fontSize = 13.sp, color = Color.White.copy(alpha = 0.75f))
            }
            Spacer(Modifier.width(10.dp))
            LimitSign(state.limit, size = 66.dp)
        }
        state.roadName?.let {
            Text(
                it, fontSize = 13.sp, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp).width(170.dp),
            )
        }
    }
}

@Composable
private fun TurnPanel(nav: NavState.Navigating) {
    val p = nav.progress
    val m = p?.next
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFF1B5E20)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(m?.arrow ?: "↑", fontSize = 56.sp, color = Color.White, fontWeight = FontWeight.Black, modifier = Modifier.width(72.dp), textAlign = TextAlign.Center)
        Column(Modifier.weight(1f)) {
            Text(
                when {
                    nav.rerouting -> "Recalculating…"
                    p == null -> "Starting…"
                    else -> Geo.shortDistance(p.distanceToNextM)
                },
                color = Color.White, fontWeight = FontWeight.Black, fontSize = 30.sp,
            )
            Text(
                m?.instruction ?: nav.route.maneuvers.firstOrNull()?.instruction ?: "",
                color = Color.White, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun NavBottomBar(nav: NavState.Navigating, onEnd: () -> Unit) {
    val p = nav.progress
    val remainingS = p?.remainingS ?: nav.route.durationS
    val remainingM = p?.remainingM ?: nav.route.distanceM
    val eta = java.time.LocalTime.now().plusSeconds(remainingS.toLong())
        .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(GColors.Surface.copy(alpha = 0.95f))
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text("Arrive $eta", fontWeight = FontWeight.Black, fontSize = 22.sp, color = GColors.Ok)
            Text("${formatDuration(remainingS)} · ${Geo.shortDistance(remainingM)}", color = GColors.TextDim, fontSize = 14.sp)
        }
        Button(
            onClick = onEnd, modifier = Modifier.height(64.dp),
            colors = ButtonDefaults.buttonColors(containerColor = GColors.Danger, contentColor = Color.White),
        ) { Text("End", fontWeight = FontWeight.Black, fontSize = 18.sp) }
    }
}

@Composable
private fun ArrivedPanel(place: Place, onDone: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFF1B5E20)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("⚑", fontSize = 44.sp, color = Color.White, modifier = Modifier.width(60.dp), textAlign = TextAlign.Center)
        Column(Modifier.weight(1f)) {
            Text("Arrived", color = Color.White, fontWeight = FontWeight.Black, fontSize = 24.sp)
            Text(place.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Button(
            onClick = onDone, modifier = Modifier.height(56.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
        ) { Text("Done", fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun DestinationHeader(place: Place, isFavourite: Boolean, onToggleFavourite: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(GColors.Surface.copy(alpha = 0.95f))
            .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(place.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (place.address.isNotBlank()) Text(place.address, color = GColors.TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onToggleFavourite, modifier = Modifier.size(56.dp)) {
            Icon(
                if (isFavourite) Icons.Filled.Star else Icons.Outlined.OutlinedStar,
                contentDescription = if (isFavourite) "Remove favourite" else "Add favourite",
                tint = GColors.Accent, modifier = Modifier.size(30.dp),
            )
        }
    }
}

@Composable
private fun RoutePreviewPanel(
    preview: NavState.Previewing,
    settings: AppSettings,
    onSelectRoute: (Int) -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onSetAvoid: (Boolean, Boolean) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(GColors.Surface.copy(alpha = 0.97f)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            preview.loading -> Text("Finding routes…", style = MaterialTheme.typography.titleMedium)
            preview.error != null -> Text(preview.error, color = GColors.Danger)
            else -> preview.routes.forEachIndexed { i, r ->
                val sel = i == preview.selected
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (sel) GColors.SurfaceHigh else Color.Transparent)
                        .border(2.dp, if (sel) Color(0xFF2F80ED) else GColors.SurfaceHigh, RoundedCornerShape(12.dp))
                        .clickable { onSelectRoute(i) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("${formatDuration(r.durationS)} · ${Geo.shortDistance(r.distanceM)}", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        val tags = listOfNotNull(r.viaLabel.ifBlank { null }, if (r.hasToll) "tolls" else null)
                        if (tags.isNotEmpty()) Text(tags.joinToString(" · "), color = GColors.TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (i == 0) Text("Fastest", color = GColors.Ok, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = settings.avoidMotorways,
                onClick = { onSetAvoid(!settings.avoidMotorways, settings.avoidTolls) },
                label = { Text("Avoid motorways") },
            )
            FilterChip(
                selected = settings.avoidTolls,
                onClick = { onSetAvoid(settings.avoidMotorways, !settings.avoidTolls) },
                label = { Text("Avoid tolls") },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onCancel, modifier = Modifier.weight(1f).height(60.dp),
                colors = ButtonDefaults.buttonColors(containerColor = GColors.SurfaceHigh, contentColor = Color.White),
            ) { Text("Cancel", fontWeight = FontWeight.Bold) }
            Button(
                onClick = onStart, enabled = preview.routes.isNotEmpty() && !preview.loading,
                modifier = Modifier.weight(2f).height(60.dp),
                colors = ButtonDefaults.buttonColors(containerColor = GColors.Accent, contentColor = Color.Black),
            ) { Text("Start", fontWeight = FontWeight.Black, fontSize = 20.sp) }
        }
        Text("Routing: OpenStreetMap via FOSSGIS Valhalla (test server)", color = GColors.TextDim, fontSize = 11.sp)
    }
}

fun formatDuration(seconds: Double): String {
    val mins = (seconds / 60).roundToInt().coerceAtLeast(1)
    return if (mins < 60) "$mins min" else "${mins / 60} h ${mins % 60} min"
}

@Composable
private fun CameraCard(distanceM: Double, limit: Int?) {
    val yards = (Geo.metresToYards(distanceM) / 10).roundToInt() * 10
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(GColors.Accent).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Warning, contentDescription = null, tint = Color.Black, modifier = Modifier.size(32.dp))
        Spacer(Modifier.width(10.dp))
        Column {
            Text("Speed camera · $yards yd", color = Color.Black, fontWeight = FontWeight.Black, fontSize = 20.sp)
            Text(
                (limit?.let { "Camera limit $it mph · " } ?: "") + "OpenStreetMap community data",
                color = Color.Black, fontSize = 12.sp,
            )
        }
    }
}

@Composable
fun LimitSign(limit: SpeedLimit, size: Dp) {
    val ring = when (limit) {
        is SpeedLimit.Verified, is SpeedLimit.Implied -> GColors.Danger
        SpeedLimit.Unknown -> Color(0xFF6B7280)
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(size).clip(CircleShape).background(Color.White).border(size * 0.11f, ring, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                limit.mphOrNull?.toString() ?: "?",
                fontSize = (size.value * 0.38f).sp, fontWeight = FontWeight.Black, color = Color.Black,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(2.dp))
        val label = when (limit) {
            is SpeedLimit.Verified -> null
            is SpeedLimit.Implied -> "national"
            SpeedLimit.Unknown -> "unknown"
        }
        label?.let { Text(it, fontSize = 10.sp, color = Color.White.copy(alpha = 0.75f)) }
    }
}

