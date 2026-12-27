package com.reelcap.app.caption

import com.reelcap.app.data.Effects
import com.reelcap.app.data.Framing
import com.reelcap.app.data.Project
import com.reelcap.app.data.VideoPose

/** Where the video sits in the frame through the reel. The preview and the export both follow it. */
class FramePlan(private val p: Project, val follow: FollowPath? = followPathFor(p)) {
    val videoAspect = p.videoAspect
    val frameAspect = p.frameAspect
    private val scale = p.baseScale
    private val shift = headShift(p, follow != null)
    private val still = !p.looks.any { it.framed }

    /** Nothing moves the video: it just covers the frame. */
    val plain: Boolean = still && scale > 0.995f && shift == 0f

    /** The video may leave part of the frame empty, so something has to be drawn there. */
    val mayLeaveGaps: Boolean = !plain && (scale < 0.995f || !still)

    private val pan = Pan()
    private val covers = Framing.cover(videoAspect, frameAspect)

    fun pose(sourceMs: Long, out: VideoPose) {
        out.set(if (still) null else p.lookAt(sourceMs), if (scale > 0.995f) 1f else scale)
        out.y += shift
        // Camera follow pans inside a video that covers the frame; a clip made smaller stays where it was put.
        if (follow == null || out.scale < 0.999f) return
        follow.at(sourceMs, pan)
        out.scale *= pan.zoom
        val dx = (0.5f - pan.cx) * covers.first * frameAspect * out.scale * (if (out.flip) -1f else 1f)
        val dy = (0.5f - pan.cy) * covers.second * out.scale
        val a = Math.toRadians(out.rotation.toDouble())
        val c = kotlin.math.cos(a).toFloat()
        val s = kotlin.math.sin(a).toFloat()
        out.x += (dx * c - dy * s) / frameAspect
        out.y += dx * s + dy * c
    }

    companion object {
        /** Where the head goes when a tall video is cut to a shorter frame, from the top. */
        private const val HEAD_AT = 0.4f

        /** A crop of a tall video keeps the head in the frame instead of cutting straight through the middle. */
        private fun headShift(p: Project, following: Boolean): Float {
            if (p.canvas.fit || following) return 0f
            val (_, high) = Framing.cover(p.videoAspect, p.frameAspect)
            if (high < 1.03f) return 0f
            val e = p.effects
            val head = if (e.headTop >= 0f && e.headBottom > e.headTop) (e.headTop + e.headBottom) / 2f else 0.34f
            val room = (high - 1f) / 2f
            return (HEAD_AT - ((head - 0.5f) * high + 0.5f)).coerceIn(-room, room)
        }

        /** A height in the video as a height in the frame, both from the top. */
        fun frameY(p: Project, y: Float): Float {
            val (_, high) = Framing.cover(p.videoAspect, p.frameAspect)
            return (y - 0.5f) * high * p.baseScale + 0.5f + headShift(p, following = false)
        }

        /** [Project.effects] with the speaker's head where it is in the frame. */
        fun effects(p: Project): Effects {
            val e = p.effects
            if (e.headTop < 0f || e.headBottom <= e.headTop) return e
            val top = frameY(p, e.headTop).coerceIn(0f, 1f)
            val bottom = frameY(p, e.headBottom).coerceIn(0f, 1f)
            return if (kotlin.math.abs(top - e.headTop) < 0.005f && kotlin.math.abs(bottom - e.headBottom) < 0.005f) e
            else if (bottom - top < 0.04f) e.copy(headTop = -1f, headBottom = -1f) else e.copy(headTop = top, headBottom = bottom)
        }
    }
}
