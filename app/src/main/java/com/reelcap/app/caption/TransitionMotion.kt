package com.reelcap.app.caption

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.reelcap.app.data.RenderTransition
import com.reelcap.app.data.TransitionKind

/**
 * How transitions look. [cover] draws the kinds that hide the picture for a moment; [move] steers the camera
 * for the ones that move it: the picture speeds up into the cut and settles after it, always enlarged
 * enough that its edges stay outside the frame.
 */
object TransitionMotion {
    fun move(tr: RenderTransition, t: Long, cam: Camera) {
        val k = tr.closeness(t)
        if (k <= 0f) return
        val before = t < tr.atMs
        // Slow at the outer ends, fastest on the cut.
        val e = k * k * k
        when (tr.kind) {
            TransitionKind.ZOOM -> cam.scale *= 1f + (if (before) 0.55f else 0.4f) * e
            TransitionKind.SWIPE -> {
                val s = 1f + 0.5f * easeOut(k)
                cam.scale *= s
                // Half of what the enlargement adds on each side, so no edge shows.
                val room = (s - 1f) / 2f
                cam.dx += (if (before) -room else room) * e
            }
            TransitionKind.SPIN -> {
                cam.scale *= 1f + 0.6f * easeOut(k)
                cam.rotation += (if (before) 9f else -9f) * e
            }
            else -> Unit
        }
    }

    /** [accent] colours the panel that wipes across, unless it's close to white. */
    fun cover(canvas: Canvas, w: Int, h: Int, paint: Paint, tr: RenderTransition, t: Long, accent: Int) {
        val k = tr.closeness(t)
        if (k <= 0f) return
        when (tr.kind) {
            TransitionKind.FADE -> canvas.drawColor(alpha(0x000000, CaptionTimeline.easeInOut((k * 1.15f).coerceAtMost(1f))))
            TransitionKind.FLASH -> canvas.drawColor(alpha(0xFFFFFF, (k * k * 1.1f).coerceAtMost(1f)))
            TransitionKind.WIPE -> {
                val c = accent or 0xFF000000.toInt()
                paint.color = if (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c) > 0.93f * 255) DARK else c
                val edge = w * CaptionTimeline.easeInOut((k * 1.12f).coerceAtMost(1f))
                if (t < tr.atMs) canvas.drawRect(0f, 0f, edge, h.toFloat(), paint)
                else canvas.drawRect(w - edge, 0f, w.toFloat(), h.toFloat(), paint)
            }
            TransitionKind.DOORS -> {
                paint.color = DARK
                val e = CaptionTimeline.easeInOut((k * 1.12f).coerceAtMost(1f)) * h / 2f
                canvas.drawRect(0f, 0f, w.toFloat(), e, paint)
                canvas.drawRect(0f, h - e, w.toFloat(), h.toFloat(), paint)
            }
            else -> Unit
        }
    }

    private const val DARK = 0xFF15110E.toInt()
    private fun alpha(rgb: Int, a: Float) = ((a.coerceIn(0f, 1f) * 255).toInt() shl 24) or rgb

    private fun easeOut(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x)
}
