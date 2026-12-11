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
import com.gobshite.satnav.roaddata.Geo
import com.gobshite.satnav.roaddata.RoadDataStatus
import com.gobshite.satnav.roaddata.SpeedLimit
import com.gobshite.satnav.settings.AppSettings
import com.gobshite.satnav.ui.theme.GColors
import kotlin.math.roundToInt

@Composable
fun DriveScreen(state: DriveUiState, settings: AppSettings, onOpenMenu: () -> Unit) {
    var recentre by remember { mutableIntStateOf(0) }

    BoxWithConstraints(Modifier.fillMaxSize().background(GColors.Background)) {
        val landscape = maxWidth > maxHeight
        MapLibreMap(
            modifier = Modifier.fillMaxSize(),
            night = state.night,
            location = state.location,
            cameras = state.cameras,
            recentreToken = recentre,
        )

        if (landscape) {
            Column(
                Modifier.fillMaxHeight().width(240.dp).safeDrawingPadding().padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RoadNameBar(state)
                state.camera?.let { CameraCard(it.distanceM, it.camera.maxspeedMph) }
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SpeedDial(state, size = 104.dp)
                    LimitSign(state.limit, size = 92.dp)
                }
                BottomControls(settings, onOpenMenu) { recentre++ }
            }
        } else {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RoadNameBar(state)
                state.camera?.let { CameraCard(it.distanceM, it.camera.maxspeedMph) }
                Spacer(Modifier.weight(1f))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SpeedDial(state, size = 120.dp)
                    LimitSign(state.limit, size = 104.dp)
                    Spacer(Modifier.weight(1f))
                }
                BottomControls(settings, onOpenMenu) { recentre++ }
            }
        }
    }
}

@Composable
private fun RoadNameBar(state: DriveUiState) {
    val status = when {
        !state.hasFix -> "Waiting for GPS…"
        state.roadDataStatus == RoadDataStatus.LOADING && state.roadName == null -> "Loading road data…"
        state.roadDataStatus == RoadDataStatus.ERROR && state.roadName == null -> "Road data unavailable — limits unknown"
        else -> null
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(GColors.Surface.copy(alpha = 0.92f))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(
            state.roadName ?: status ?: "Unnamed road",
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (state.roadName != null && status == null) {
            Text("Free drive · routing arrives in Stage 4", color = GColors.TextDim, fontSize = 12.sp)
        } else if (state.hasFix && state.accuracyM != null) {
            Text("GPS accuracy ±${state.accuracyM} m", color = GColors.TextDim, fontSize = 12.sp)
        }
    }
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
private fun SpeedDial(state: DriveUiState, size: Dp) {
    val bg = if (state.overLimit) GColors.Danger else GColors.Surface.copy(alpha = 0.95f)
    Column(
        Modifier.size(size).clip(RoundedCornerShape(22.dp)).background(bg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            state.speedMph?.toString() ?: "--",
            fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Black, color = Color.White,
        )
        Text("mph", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp)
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
        Spacer(Modifier.height(4.dp))
        val label = when (limit) {
            is SpeedLimit.Verified -> "Signed limit"
            is SpeedLimit.Implied -> "National limit (car)"
            SpeedLimit.Unknown -> "Limit unknown"
        }
        Text(
            label,
            fontSize = 11.sp, color = Color.White,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.6f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun BottomControls(settings: AppSettings, onOpenMenu: () -> Unit, onRecentre: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(GColors.Surface.copy(alpha = 0.92f))
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(settings.personality.displayName, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${settings.comedyLevel.label} · jokes ${settings.jokeFrequency.label.lowercase()}" +
                    if (!settings.voiceEnabled) " · muted" else "",
                color = GColors.TextDim, fontSize = 12.sp, maxLines = 1,
            )
        }
        FilledIconButton(
            onClick = onRecentre, modifier = Modifier.size(64.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = GColors.SurfaceHigh),
        ) { Icon(Icons.Filled.LocationOn, contentDescription = "Re-centre map", modifier = Modifier.size(30.dp)) }
        FilledIconButton(
            onClick = onOpenMenu, modifier = Modifier.size(64.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = GColors.Accent, contentColor = Color.Black),
        ) { Icon(Icons.Filled.Menu, contentDescription = "Menu", modifier = Modifier.size(32.dp)) }
    }
}
