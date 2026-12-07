package com.reelcap.app.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

private val ColorScheme = darkColorScheme(
    primary = RC.Accent,
    onPrimary = Color.White,
    primaryContainer = RC.AccentTint,
    onPrimaryContainer = RC.AccentSoft,
    secondary = RC.AccentSoft,
    onSecondary = Color.Black,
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
    onError = Color.Black,
    inverseSurface = RC.TextPrimary,
    inverseOnSurface = RC.Bg,
    scrim = Color.Black,
)

@Composable
fun ReelCapTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ColorScheme, typography = RCTypography, shapes = RCMaterialShapes) {
        CompositionLocalProvider(LocalIndication provides ripple(color = RC.TextPrimary)) {
            content()
        }
    }
}
