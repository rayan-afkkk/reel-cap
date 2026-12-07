package com.reelcap.app.ui.theme

import androidx.compose.ui.graphics.Color

/** ReelCap design tokens. Dark only, warm black. */
object RC {
    val Bg = Color(0xFF000000)
    val Surface = Color(0xFF1E1C1A)
    val SurfaceRaised = Color(0xFF262320)
    val SegmentTrack = Color(0xFF161412)
    val SegmentThumb = Color(0xFF24211E)
    val Border = Color(0xFF2E2B28)
    val Divider = Color(0xFF1F1D1B)
    val DashedBorder = Color(0xFF3A3632)

    val TextPrimary = Color(0xFFF2EDE4)
    val TextSecondary = Color(0xFFA8A29A)
    val TextTertiary = Color(0xFF857F77)
    val TextOnCard = Color(0xFFC9C2B8)

    val Accent = Color(0xFFFF6A3D)
    val AccentSoft = Color(0xFFFF8A63)
    val AccentTint = Color(0xFF2A1C16)
    val AccentCircle = Color(0xFF3A2420)
    val AccentBorder = Color(0xFF5A3424)

    val Navy = Color(0xFF1F3A52)
    val Success = Color(0xFF4ADE80)
    val Danger = Color(0xFFF07167)
    val SwitchOff = Color(0xFF4A4540)

    val PreviewBg = Color(0xFF0D0C0B)

    /** Caption highlight presets (ARGB). */
    val HighlightPresets = listOf(0xFFFF8A63, 0xFFC6FF3D, 0xFFFFD23D, 0xFFFF6B4A, 0xFF3DD6FF, 0xFFFFFFFF)
        .map { it.toInt() }
}
