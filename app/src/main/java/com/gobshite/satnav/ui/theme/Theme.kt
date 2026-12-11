package com.gobshite.satnav.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object GColors {
    val Background = Color(0xFF000000)   // jet black
    val Surface = Color(0xFF0A0B10)      // panels (used sparingly)
    val SurfaceHigh = Color(0xFF16181F)
    val Line = Color(0xFF1E2029)         // hairline dividers
    val Accent = Color(0xFF00E5FF)       // neon cyan
    val Danger = Color(0xFFFF2D55)       // neon red
    val Ok = Color(0xFF39FF88)           // neon green
    val Amber = Color(0xFFFFB300)        // camera warnings
    val TextDim = Color(0xFF7C8394)
}

private val scheme = darkColorScheme(
    primary = GColors.Accent,
    onPrimary = Color.Black,
    secondary = GColors.Danger,
    background = GColors.Background,
    surface = GColors.Surface,
    surfaceVariant = GColors.SurfaceHigh,
    onBackground = Color.White,
    onSurface = Color.White,
    onSurfaceVariant = GColors.TextDim,
    error = GColors.Danger,
)

private val typography = Typography(
    headlineLarge = TextStyle(fontWeight = FontWeight.Black, fontSize = 30.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 22.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 18.sp),
    bodyLarge = TextStyle(fontSize = 17.sp),
    bodyMedium = TextStyle(fontSize = 15.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 16.sp),
)

@Composable
fun GobshiteTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typography) {
        // Default all text/icons to white — without this, plain Text() renders black on our dark UI.
        CompositionLocalProvider(LocalContentColor provides Color.White, content = content)
    }
}
