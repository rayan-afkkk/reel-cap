package com.reelcap.app.caption

import com.reelcap.app.data.SubjectTrack
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sign

/** Where the follow camera looks at one moment: the centre of the visible window (fractions of the video) and its zoom. */
class Pan {
    var cx = 0.5f
    var cy = 0.5f
    var zoom = 1f
    fun reset() { cx = 0.5f; cy = 0.5f; zoom = 1f }
}

/**
 * Camera follow: keeps the speaker framed as they move, like an operator panning with them.
 *
 * Built from a [SubjectTrack] (face centres sampled through the video). The window only moves once the
 * face leaves a small dead zone, then glides after it; the path is smoothed forwards and backwards so it
 * starts moving a beat before the speaker does instead of lagging behind. When the video already fills
 * the frame (no spare picture to pan into) it zooms in just enough to have room.
 */
class FollowPath(val stepMs: Long, private val cx: FloatArray, private val cy: FloatArray, val zoom: Float) {

    /** Fills [out] for SOURCE time [sourceMs]. */
    fun at(sourceMs: Long, out: Pan) {
        out.zoom = zoom
        if (cx.isEmpty()) { out.cx = 0.5f; out.cy = 0.5f; return }
        val f = (sourceMs.coerceAtLeast(0) / stepMs.toFloat()).coerceAtMost((cx.size - 1).toFloat())
        val i = f.toInt()
        val j = min(i + 1, cx.size - 1)
        val k = f - i
        out.cx = cx[i] + (cx[j] - cx[i]) * k
        out.cy = cy[i] + (cy[j] - cy[i]) * k
    }

    /** True when following changes nothing (the speaker stays put in the middle). */
    val isStill: Boolean get() = zoom == 1f && cx.all { abs(it - 0.5f) < 0.002f } && cy.all { abs(it - 0.5f) < 0.002f }

    companion object {
        /** Most it zooms in to make room when the video has no spare picture around the frame. */
        const val MAX_ZOOM = 1.35f
        /** Where the face should sit, from the top of the frame. */
        const val FACE_Y = 0.4f
        /** Fraction of the window the face can wander before the camera moves. */
        const val DEAD_ZONE = 0.07f
        /** How quickly the camera catches up, in ms. */
        const val GLIDE_MS = 450f
        /** Under this share of samples with a face, there's nothing to follow. */
        const val MIN_FOUND = 0.2f

        /**
         * [winW] and [winH] are the visible window as fractions of the video before any follow zoom:
         * 1 when the video exactly fills the frame, less when the frame crops it (a landscape video in 9:16).
         */
        fun build(track: SubjectTrack, winW: Float, winH: Float): FollowPath? {
            val n = min(track.x.size, track.y.size)
            if (n == 0) return null
            val found = (0 until n).count { track.x[it] >= 0f }
            if (found < n * MIN_FOUND) return null
            val fx = fillGaps(FloatArray(n) { track.x[it] })
            val fy = fillGaps(FloatArray(n) { track.y[it] })

            // A cropped frame (a wide video in 9:16) already has spare picture to pan into, so it never zooms.
            // A video that fills the frame zooms in only as far as needed to reach the face wherever it goes.
            val (x0, x1) = range(fx)
            val (y0, y1) = range(fy)
            val moving = x1 - x0 > 0.06f || y1 - y0 > 0.06f
            val zoom = if (winW < 0.999f || !moving) 1f else {
                val needW = (2f * min(x0, 1f - x1)).coerceAtLeast(0.05f)
                (winW / needW).coerceIn(1f, MAX_ZOOM)
            }
            val w = winW / zoom
            val h = winH / zoom
            val tx = FloatArray(n) { fx[it] }
            val ty = FloatArray(n) { fy[it] + (0.5f - FACE_Y) * h }
            val px = glide(tx, w, track.stepMs)
            val py = glide(ty, h, track.stepMs)
            for (i in 0 until n) {
                px[i] = px[i].coerceIn(w / 2f, 1f - w / 2f)
                py[i] = py[i].coerceIn(h / 2f, 1f - h / 2f)
            }
            return FollowPath(track.stepMs, px, py, zoom)
        }

        /** Missing samples (negative) take the nearest found one. */
        private fun fillGaps(v: FloatArray): FloatArray {
            val out = v.copyOf()
            var last = v.firstOrNull { it >= 0f } ?: 0.5f
            for (i in out.indices) if (out[i] >= 0f) last = out[i] else out[i] = last
            return out
        }

        private fun range(v: FloatArray): Pair<Float, Float> {
            val s = v.sortedArray()
            val lo = s[(s.size * 0.05f).toInt().coerceIn(0, s.size - 1)]
            val hi = s[(s.size * 0.95f).toInt().coerceIn(0, s.size - 1)]
            return lo to hi
        }

        /** Dead zone, then a glide after the face; smoothed both ways so it leads instead of lags. */
        private fun glide(target: FloatArray, window: Float, stepMs: Long): FloatArray {
            val n = target.size
            val dz = DEAD_ZONE * window
            val goal = FloatArray(n)
            var g = target[0]
            for (i in 0 until n) {
                val d = target[i] - g
                if (abs(d) > dz) g = target[i] - sign(d) * dz
                goal[i] = g
            }
            val a = 1f - exp(-stepMs / GLIDE_MS)
            val fwd = FloatArray(n)
            val bwd = FloatArray(n)
            var p = goal[0]
            for (i in 0 until n) { p += (goal[i] - p) * a; fwd[i] = p }
            p = goal[n - 1]
            for (i in n - 1 downTo 0) { p += (goal[i] - p) * a; bwd[i] = p }
            return FloatArray(n) { (fwd[it] + bwd[it]) / 2f }
        }

        /** The visible window of a video [videoAspect] (w/h) shown in a frame of [frameAspect], as fractions of the video. */
        fun window(videoAspect: Float, frameAspect: Float): Pair<Float, Float> =
            if (videoAspect > frameAspect) (frameAspect / videoAspect) to 1f else 1f to (videoAspect / frameAspect)
    }
}

/** The follow path for [p] when camera follow is on and there's someone to follow, else null. */
fun followPathFor(p: com.reelcap.app.data.Project): FollowPath? {
    // With the whole video in view there's nothing outside the frame to pan to.
    if (!p.effects.follow || p.canvas.fit) return null
    val track = p.track ?: return null
    val va = p.displayWidth.coerceAtLeast(1).toFloat() / p.displayHeight.coerceAtLeast(1)
    val fa = p.frameAspect
    val (w, h) = FollowPath.window(va, fa)
    return FollowPath.build(track, w, h)?.takeIf { !it.isStill }
}
