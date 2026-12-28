package com.reelcap.app.data

import java.util.UUID
import kotlin.math.min

/** Where the person's own photos and logos go on the video, and how large they are. Free of Android, so it can be tested. */
object Pictures {
    /** The sizes the chat can ask for, as [Graphic.scale]. */
    val SIZES = mapOf("s" to 0.5f, "m" to 1f, "l" to 1.6f, "xl" to 2.1f)

    val LOOKS = listOf("plain", "rounded", "circle", "full")

    /** How long one shows when nothing else says so. */
    const val SHOW_MS = 3000L

    /** Width and height, as parts of the frame, of a picture at scale 1 in a frame of [frameAspect] (width over height). */
    fun size(aspect: Double, design: Int, frameAspect: Float): Pair<Float, Float> {
        if (design == PICTURE_FULL) return 1f to 1f
        val a = aspect.toFloat().takeIf { it > 0f && it.isFinite() } ?: 1f
        val wide = frameAspect > 1.05f
        val mostW = if (wide) 0.3f else 0.44f
        val mostH = if (wide) 0.5f else 0.3f
        // A height, as part of the frame's height, is this wide as part of its width.
        fun across(h: Float, shape: Float) = h * shape / frameAspect
        if (design == PICTURE_CIRCLE) {
            val h = min(mostH, mostW * frameAspect) * 0.9f
            return across(h, 1f) to h
        }
        val w = min(mostW, across(mostH, a))
        return w to w * frameAspect / a
    }

    /** The middle of a picture put at [place] ("top-right", "middle"...), clear of the edges and of what apps lay over a reel. */
    fun spot(place: String, w: Float, h: Float, frameAspect: Float): Pair<Float, Float>? {
        val p = place.lowercase().replace('_', '-').replace(' ', '-').trim('-')
        val tall = frameAspect < 0.7f
        val side = if (frameAspect > 1.05f) 0.03f else 0.05f
        val top = if (tall) 0.075f else 0.045f
        val bottom = if (tall) 0.165f else 0.05f
        val words = p.split('-').filter { it.isNotEmpty() }
        if (words.isEmpty() || words.any { it !in PLACES }) return null
        // Very large ones run off the frame evenly instead of being pushed out on one side.
        fun low(edge: Float, size: Float) = min(edge + size / 2, 0.5f)
        val x = when { "left" in words -> low(side, w); "right" in words -> 1f - low(side, w); else -> 0.5f }
        val y = when { "top" in words -> low(top, h); "bottom" in words -> 1f - low(bottom, h); else -> if (tall) 0.44f else 0.5f }
        return x to y
    }

    private val PLACES = setOf("top", "bottom", "left", "right", "middle", "center", "centre", "corner")

    /** [pic] as a layer on the video. A logo (cut out) keeps its shape; a photo gets soft corners. */
    fun layer(
        pic: Picture, frameAspect: Float, atMs: Long = 0, durationMs: Long = SHOW_MS, always: Boolean = false,
        place: String = "middle", scale: Float = 1f, look: String = "", id: String = UUID.randomUUID().toString().take(10),
    ): Graphic {
        val full = place.equals("full", true) || look.equals("full", true)
        val design = if (full) PICTURE_FULL else LOOKS.indexOf(look.lowercase()).takeIf { it >= 0 } ?: if (pic.seeThrough) PICTURE_PLAIN else PICTURE_ROUNDED
        val (w, h) = size(pic.aspect.toDouble(), design, frameAspect)
        val (x, y) = spot(place, w * scale, h * scale, frameAspect) ?: spot("middle", w * scale, h * scale, frameAspect)!!
        return Graphic(
            id, GraphicType.IMAGE, atMs, durationMs, value = pic.aspect.toDouble(), auto = false, design = design,
            x = if (full) -1f else x, y = if (full) -1f else y, scale = if (full) 1f else scale, file = pic.file, always = always,
        )
    }
}
