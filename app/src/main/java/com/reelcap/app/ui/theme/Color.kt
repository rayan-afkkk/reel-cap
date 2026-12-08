package com.reelcap.app.ui.theme

import androidx.compose.ui.graphics.Color

/** ReelCap design tokens. Light theme ("Daylight"): white ground, ink text, recording-red accent. */
object RC {
    val Bg = Color(0xFFFFFFFF)
    val Surface = Color(0xFFF4F4F6)
    val SurfaceRaised = Color(0xFFECECEF)
    val SegmentTrack = Color(0xFFF1F1F3)
    val SegmentThumb = Color(0xFFFFFFFF)
    val Border = Color(0xFFE6E6EA)
    val Divider = Color(0xFFEFEFF2)
    val DashedBorder = Color(0xFFD4D4DA)

    val TextPrimary = Color(0xFF111114)
    val TextSecondary = Color(0xFF62626B)
    val TextTertiary = Color(0xFF6E6E77)
    val TextOnCard = Color(0xFF3A3A42)

    /** Text and icons drawn on an ink (TextPrimary) or accent fill. */
    val OnInk = Color(0xFFFFFFFF)

    val Accent = Color(0xFFE0301E)
    val AccentSoft = Color(0xFFC42614)
    val AccentTint = Color(0xFFFDECEA)
    val AccentCircle = Color(0xFFFBD9D4)
    val AccentBorder = Color(0xFFF4B5AC)

    val Navy = Color(0xFF1F3A52)
    val Success = Color(0xFF12804A)
    val Danger = Color(0xFFD92D20)
    val SwitchOff = Color(0xFFD4D4DA)

    val PreviewBg = Color(0xFFEDEDF0)
    /** Behind mock video frames (always dark, like real footage). */
    val VideoBg = Color(0xFF14110F)

    /** Frosted glass: a light veil over a blurred backdrop. */
    val Glass = Color(0x99FFFFFF)
    val GlassStrong = Color(0xC7FFFFFF)
    val GlassEdge = Color(0xBFFFFFFF)
    val GlassDark = Color(0x5C111114)

    /** Timeline lanes. */
    val GfxFill = Color(0xFFFFF1D6)
    val GfxBorder = Color(0xFFEDC06A)
    val GfxText = Color(0xFF7A4E00)
    val BrollFill = Color(0xFFE8EEFF)
    val BrollBorder = Color(0xFFB4C6FF)
    val BrollText = Color(0xFF1D3FB8)

    /** Caption highlight presets (ARGB). */
    val HighlightPresets = listOf(0xFFE0301E, 0xFFFFD23F, 0xFF2F6BFF, 0xFFFF8A1F, 0xFFFF4F8B, 0xFFFFFFFF)
        .map { it.toInt() }
}
