package com.reelcap.app.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * ReelCap design tokens. Light theme ("Daylight"): white ground, ink text, recording-red accent.
 * Dark theme ("Night"): pure black ground, neutral greys (no blue tint), soft white text, the same red. Colors are read through
 * [dark], which is snapshot state, so flipping it recolors the whole app.
 */
object RC {
    var dark by mutableStateOf(false)

    val TextPrimaryDay = Color(0xFF111114)
    val TextPrimaryNight = Color(0xFFF5F5F5)
    val TextSecondaryDay = Color(0xFF62626B)
    val TextSecondaryNight = Color(0xFFA6A6A6)

    /** Grouped cards that sit on a grey ground (Settings). */
    val Card: Color get() = if (dark) Color(0xFF121212) else Color(0xFFFFFFFF)
    /** Inactive icons in the floating nav bar. */
    val NavIdle: Color get() = if (dark) Color(0xFF9C9C9C) else Color(0xFF4A4A52)
    /** Caption chips' resting outline on the timeline. */
    val ChipEdge: Color get() = if (dark) Color(0xFF333333) else Color(0xFFD9D9DF)

    val Bg: Color get() = if (dark) Color(0xFF000000) else Color(0xFFFFFFFF)
    val Surface: Color get() = if (dark) Color(0xFF141414) else Color(0xFFF4F4F6)
    val SurfaceRaised: Color get() = if (dark) Color(0xFF212121) else Color(0xFFECECEF)
    val SegmentTrack: Color get() = if (dark) Color(0xFF161616) else Color(0xFFF1F1F3)
    val SegmentThumb: Color get() = if (dark) Color(0xFF333333) else Color(0xFFFFFFFF)
    val Border: Color get() = if (dark) Color(0xFF292929) else Color(0xFFE6E6EA)
    val Divider: Color get() = if (dark) Color(0xFF1F1F1F) else Color(0xFFEFEFF2)
    val DashedBorder: Color get() = if (dark) Color(0xFF3D3D3D) else Color(0xFFD4D4DA)

    val TextPrimary: Color get() = if (dark) Color(0xFFF5F5F5) else Color(0xFF111114)
    val TextSecondary: Color get() = if (dark) Color(0xFFA6A6A6) else Color(0xFF62626B)
    val TextTertiary: Color get() = if (dark) Color(0xFF8C8C8C) else Color(0xFF6E6E77)
    val TextOnCard: Color get() = if (dark) Color(0xFFD9D9D9) else Color(0xFF3A3A42)

    /** Text and icons drawn on an ink (TextPrimary) or accent fill. */
    val OnInk: Color get() = if (dark) Color(0xFF0A0A0A) else Color(0xFFFFFFFF)

    /** Brand color sent over the air (live config), light and dark. Null keeps the built-in red. */
    var liveAccent by mutableStateOf<Color?>(null)
    var liveAccentDark by mutableStateOf<Color?>(null)
    private val live: Color? get() = if (dark) liveAccentDark ?: liveAccent else liveAccent
    private fun mix(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)

    val Accent: Color get() = live ?: if (dark) Color(0xFFF0402C) else Color(0xFFE0301E)
    val AccentSoft: Color get() = live?.let { mix(it, if (dark) Color.White else Color.Black, 0.18f) } ?: if (dark) Color(0xFFFF6E5A) else Color(0xFFC42614)
    val AccentTint: Color get() = live?.let { mix(Bg, it, if (dark) 0.2f else 0.1f) } ?: if (dark) Color(0xFF3B1814) else Color(0xFFFDECEA)
    val AccentCircle: Color get() = live?.let { mix(Bg, it, if (dark) 0.28f else 0.18f) } ?: if (dark) Color(0xFF4C1E18) else Color(0xFFFBD9D4)
    val AccentBorder: Color get() = live?.let { mix(Bg, it, if (dark) 0.5f else 0.35f) } ?: if (dark) Color(0xFF7C2E23) else Color(0xFFF4B5AC)

    val Navy: Color get() = if (dark) Color(0xFF1F3A52) else Color(0xFF1F3A52)
    val Success: Color get() = if (dark) Color(0xFF2FBF71) else Color(0xFF12804A)
    val Danger: Color get() = if (dark) Color(0xFFFF5A4E) else Color(0xFFD92D20)
    val SwitchOff: Color get() = if (dark) Color(0xFF3D3D3D) else Color(0xFFD4D4DA)

    val PreviewBg: Color get() = if (dark) Color(0xFF0F0F0F) else Color(0xFFEDEDF0)
    /** Behind mock video frames (always dark, like real footage). */
    val VideoBg: Color get() = if (dark) Color(0xFF14110F) else Color(0xFF14110F)

    /** Frosted glass: a light veil over a blurred backdrop. */
    val Glass: Color get() = if (dark) Color(0x8C171717) else Color(0x99FFFFFF)
    val GlassStrong: Color get() = if (dark) Color(0xC7171717) else Color(0xC7FFFFFF)
    val GlassEdge: Color get() = if (dark) Color(0x26FFFFFF) else Color(0xBFFFFFFF)
    val GlassDark: Color get() = if (dark) Color(0x5C000000) else Color(0x5C111114)

    /** Timeline lanes. */
    val GfxFill: Color get() = if (dark) Color(0xFF33270F) else Color(0xFFFFF1D6)
    val GfxBorder: Color get() = if (dark) Color(0xFF8A6A2A) else Color(0xFFEDC06A)
    val GfxText: Color get() = if (dark) Color(0xFFFFD27A) else Color(0xFF7A4E00)
    val BrollFill: Color get() = if (dark) Color(0xFF161F3C) else Color(0xFFE8EEFF)
    val BrollBorder: Color get() = if (dark) Color(0xFF3552A6) else Color(0xFFB4C6FF)
    val BrollText: Color get() = if (dark) Color(0xFFAFC2FF) else Color(0xFF1D3FB8)

    /** Caption highlight presets (ARGB). */
    val HighlightPresets = listOf(0xFFE0301E, 0xFFFFD23F, 0xFF2F6BFF, 0xFFFF8A1F, 0xFFFF4F8B, 0xFFFFFFFF)
        .map { it.toInt() }
}
