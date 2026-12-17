package com.reelcap.app.ui.theme

import androidx.compose.runtime.collectAsState

import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/** Global UI scale: everything (dp and sp) is drawn at this fraction of the stock size. */
const val UiScale = 0.9f

private fun scheme() = lightColorScheme(
    primary = RC.Accent,
    onPrimary = Color.White,
    primaryContainer = RC.AccentTint,
    onPrimaryContainer = RC.AccentSoft,
    secondary = RC.AccentSoft,
    onSecondary = Color.White,
    tertiary = RC.Success,
    background = RC.Bg,
    onBackground = RC.TextPrimary,
    surface = RC.Surface,
    onSurface = RC.TextPrimary,
    surfaceVariant = RC.SurfaceRaised,
    onSurfaceVariant = RC.TextSecondary,
    surfaceContainer = RC.Surface,
    surfaceContainerLow = RC.Surface,
    surfaceContainerHigh = RC.SurfaceRaised,
    surfaceContainerHighest = RC.SurfaceRaised,
    surfaceContainerLowest = RC.Bg,
    surfaceTint = Color.Transparent,
    outline = RC.Border,
    outlineVariant = RC.Divider,
    error = RC.Danger,
    onError = Color.White,
    inverseSurface = RC.TextPrimary,
    inverseOnSurface = RC.Bg,
    scrim = Color(0xFF111114),
)

@Composable
fun ReelCapTheme(content: @Composable () -> Unit) {
    val dark = RC.dark
    // Brand color from live config. Read here in composition (not inside the effect) so a new value recomposes the theme.
    val liveUi = com.reelcap.app.update.Live.config.collectAsState().value.ui
    val liveAccent = remember(liveUi.accent) { com.reelcap.app.update.Live.parseColor(liveUi.accent)?.let { Color(it) } }
    val liveAccentDark = remember(liveUi.accentDark) { com.reelcap.app.update.Live.parseColor(liveUi.accentDark)?.let { Color(it) } }
    androidx.compose.runtime.SideEffect {
        RC.liveAccent = liveAccent
        RC.liveAccentDark = liveAccentDark
    }
    val accent = RC.Accent
    val colors = remember(dark, accent) { scheme() }
    val type = remember(dark) { rcTypography() }
    MaterialTheme(colorScheme = colors, typography = type, shapes = RCMaterialShapes) {
        // Fixed UI scale: slightly tighter than stock, and the system font-size setting never resizes the app.
        val d = LocalDensity.current
        val fixed = remember(d.density) { Density(d.density * UiScale, fontScale = 1f) }
        CompositionLocalProvider(
            LocalIndication provides ripple(color = RC.TextPrimary),
            LocalDensity provides fixed,
            // Styles without a color (Button, NavLabel) follow the theme instead of Material's default black.
            androidx.compose.material3.LocalContentColor provides RC.TextPrimary,
        ) {
            content()
        }
    }
}
