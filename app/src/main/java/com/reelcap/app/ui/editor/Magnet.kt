package com.reelcap.app.ui.editor

import kotlin.math.abs

/** A spot something can snap to: [at] is the value it locks to, [grab] how close it must come. */
data class SnapTarget(val at: Float, val grab: Float, val key: String = "")

/**
 * Sticky snapping, like moving a sticker in Instagram stories. When the raw value (where the finger is)
 * comes within a target's grab distance, the value locks onto the target and stays there until the
 * finger has moved [release] × grab away, so a slight touch doesn't knock it off.
 */
class Magnet(private val release: Float = 2.2f) {
    var held: SnapTarget? = null
        private set

    /** Set when the last [pull] locked onto a new target: time for a haptic tick. */
    var justSnapped = false
        private set

    fun pull(raw: Float, targets: List<SnapTarget>): Float {
        justSnapped = false
        held?.let { h ->
            // The same target may have moved a little (edge targets follow the size); keep holding it.
            val now = targets.firstOrNull { it.key == h.key && h.key.isNotEmpty() } ?: targets.firstOrNull { it.at == h.at } ?: h
            if (abs(raw - now.at) <= now.grab * release) { held = now; return now.at }
            held = null
        }
        val t = targets.filter { abs(raw - it.at) <= it.grab }.minByOrNull { abs(raw - it.at) } ?: return raw
        held = t
        justSnapped = true
        return t.at
    }

    fun reset() { held = null; justSnapped = false }
}

/** Snap rules for pop-ups and captions on the preview, shared so both feel the same. */
object Snaps {
    /** Edges that apps cover least: graphics line up their sides with these. */
    const val SIDE = 0.06f
    const val TOP = 0.1f
    const val BOTTOM = 0.82f
    private const val GRAB = 0.022f

    /** Across: the centre line, and the left/right margin for the item's edges ([left]/[right] are its edge offsets from its centre). */
    fun xs(left: Float, right: Float): List<SnapTarget> = listOf(
        SnapTarget(0.5f, GRAB, "cx"),
        SnapTarget(SIDE - left, GRAB * 0.8f, "left"),
        SnapTarget(1f - SIDE - right, GRAB * 0.8f, "right"),
    )

    /** Down: the centre line, and the top/bottom of the safe area for the item's edges. */
    fun ys(top: Float, bottom: Float): List<SnapTarget> = listOf(
        SnapTarget(0.5f, GRAB, "cy"),
        SnapTarget(TOP - top, GRAB * 0.8f, "top"),
        SnapTarget(BOTTOM - bottom, GRAB * 0.8f, "bottom"),
    )

    /** Straight angles lock hard, diagonals lightly. Angles are -180..180. */
    val angles: List<SnapTarget> = listOf(-180f, -135f, -90f, -45f, 0f, 45f, 90f, 135f, 180f).map { a ->
        SnapTarget(a, if (a % 90f == 0f) 6f else 3f, "a$a")
    }

    /** The original size. */
    val scales: List<SnapTarget> = listOf(SnapTarget(1f, 0.05f, "s1"))

    /** Folds any angle into -180..180. */
    fun angle(deg: Float): Float = ((deg % 360f) + 540f) % 360f - 180f

    /** Where to draw a guide for a held across target. */
    fun lineX(t: SnapTarget?): Float? = when (t?.key) {
        "cx" -> 0.5f
        "left" -> SIDE
        "right" -> 1f - SIDE
        else -> null
    }

    fun lineY(t: SnapTarget?): Float? = when (t?.key) {
        "cy" -> 0.5f
        "top" -> TOP
        "bottom" -> BOTTOM
        else -> null
    }
}
