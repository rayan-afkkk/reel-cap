package com.reelcap.app.data

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * How one stretch of the video is framed and heard. Found by SOURCE time, like the speeds in [Project.speeds].
 * [x] and [y] move the picture, as fractions of the frame's width and height.
 */
@Serializable
data class ClipLook(
    val startMs: Long,
    val endMs: Long,
    val volume: Float = 1f,
    val zoom: Float = 1f,
    val x: Float = 0f,
    val y: Float = 0f,
    val rotation: Float = 0f,
    val flip: Boolean = false,
) {
    /** Whether the picture was moved, resized, turned or mirrored. */
    val framed: Boolean get() = zoom != 1f || x != 0f || y != 0f || rotation != 0f || flip
    val plain: Boolean get() = !framed && volume == 1f

    fun clamped() = copy(
        volume = volume.coerceIn(0f, MAX_VOLUME), zoom = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM),
        x = x.coerceIn(-1.5f, 1.5f), y = y.coerceIn(-1.5f, 1.5f), rotation = rotation.coerceIn(-180f, 180f),
    )

    companion object {
        const val MAX_VOLUME = 2f
        const val MIN_ZOOM = 0.3f
        const val MAX_ZOOM = 4f
    }
}

/** What fills the frame where the video doesn't reach: a soft copy of the video, or one colour. */
@Serializable
data class CanvasSettings(
    /** Show the whole video inside the frame instead of filling it. */
    val fit: Boolean = false,
    /** Background colour (ARGB); null is the blurred video. */
    val color: Int? = null,
)

/** Where the video sits in the frame: its size against one that just covers the frame, its shift, turn and mirror. */
class VideoPose {
    var scale = 1f
    var x = 0f
    var y = 0f
    var rotation = 0f
    var flip = false

    fun set(look: ClipLook?, base: Float) {
        scale = base * (look?.zoom ?: 1f)
        x = look?.x ?: 0f
        y = look?.y ?: 0f
        rotation = look?.rotation ?: 0f
        flip = look?.flip ?: false
    }

    val identity: Boolean get() = scale == 1f && x == 0f && y == 0f && rotation == 0f && !flip
}

object Framing {
    /** Shapes to pick from, with the names people know them by. */
    val shapes = listOf(FrameMode.VERTICAL, FrameMode.PORTRAIT, FrameMode.SQUARE, FrameMode.WIDE, FrameMode.ORIGINAL)

    /** The size of a video that just covers the frame, in frame widths and heights. */
    fun cover(videoAspect: Float, frameAspect: Float): Pair<Float, Float> =
        if (videoAspect > frameAspect) (videoAspect / frameAspect) to 1f else 1f to (frameAspect / videoAspect)

    /** How much a covering video shrinks so that all of it shows. */
    fun fitScale(videoAspect: Float, frameAspect: Float): Float =
        min(videoAspect / frameAspect, frameAspect / videoAspect).coerceIn(0.05f, 1f)

    /** The video's four corners in the frame, as x, y pairs in frame pixels, clockwise from the top left. */
    fun corners(pose: VideoPose, videoAspect: Float, frameW: Float, frameH: Float): FloatArray {
        val (cw, ch) = cover(videoAspect, frameW / frameH)
        val hw = cw * frameW * pose.scale / 2f
        val hh = ch * frameH * pose.scale / 2f
        val cx = frameW / 2f + pose.x * frameW
        val cy = frameH / 2f + pose.y * frameH
        val a = Math.toRadians(pose.rotation.toDouble())
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        val out = FloatArray(8)
        var i = 0
        for ((px, py) in listOf(-hw to -hh, hw to -hh, hw to hh, -hw to hh)) {
            out[i++] = cx + px * c - py * s
            out[i++] = cy + px * s + py * c
        }
        return out
    }

    /** Whether the video leaves part of the frame empty. */
    fun leavesGaps(pose: VideoPose, videoAspect: Float, frameAspect: Float): Boolean {
        if (pose.identity) return false
        val (cw, ch) = cover(videoAspect, frameAspect)
        val a = Math.toRadians(pose.rotation.toDouble())
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        // Each corner of the frame, turned back into the video's own upright box.
        for (fx in floatArrayOf(-0.5f, 0.5f)) for (fy in floatArrayOf(-0.5f, 0.5f)) {
            val px = (fx - pose.x) * frameAspect
            val py = fy - pose.y
            val ux = px * c + py * s
            val uy = -px * s + py * c
            if (abs(ux) > cw * frameAspect * pose.scale / 2f + 0.002f || abs(uy) > ch * pose.scale / 2f + 0.002f) return true
        }
        return false
    }

    /** The least zoom that keeps a video turned by [degrees] covering the frame. */
    fun coverZoom(degrees: Float, frameAspect: Float): Float {
        val a = Math.toRadians(abs(degrees).toDouble())
        val c = abs(cos(a)).toFloat()
        val s = abs(sin(a)).toFloat()
        return max(c + s / frameAspect, c + s * frameAspect)
    }

    /**
     * [looks] with the stretch [clip] changed by [change]. A look shared with a neighbour (split later) keeps its
     * other part, and one that says nothing is dropped.
     */
    fun with(looks: List<ClipLook>, clip: Segment, change: (ClipLook) -> ClipLook): List<ClipLook> {
        val now = looks.lastOrNull { (clip.startMs + clip.endMs) / 2 in it.startMs until it.endMs } ?: ClipLook(clip.startMs, clip.endMs)
        val others = looks.flatMap { l ->
            if (l.endMs <= clip.startMs || l.startMs >= clip.endMs) listOf(l)
            else listOf(l.copy(endMs = min(l.endMs, clip.startMs)), l.copy(startMs = max(l.startMs, clip.endMs))).filter { it.endMs > it.startMs }
        }
        val next = change(now).copy(startMs = clip.startMs, endMs = clip.endMs).clamped()
        return (if (next.plain) others else others + next).sortedBy { it.startMs }
    }
}
