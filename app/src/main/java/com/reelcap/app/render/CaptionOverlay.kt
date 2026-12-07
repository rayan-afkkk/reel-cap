package com.reelcap.app.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import androidx.media3.common.util.Size
import androidx.media3.effect.BitmapOverlay
import com.reelcap.app.caption.CaptionRenderer
import com.reelcap.app.caption.CaptionTimeline
import com.reelcap.app.data.CaptionStyle
import com.reelcap.app.data.Effects

/**
 * Draws the captions for each output frame with the same [CaptionRenderer] used by the
 * preview. Composition timestamps are edited time, exactly what the timeline expects.
 * Two bitmaps are alternated so a changed frame is always a new object (forces re-upload).
 */
class CaptionOverlay(
    private val renderer: CaptionRenderer,
    private val timeline: CaptionTimeline,
    private val style: CaptionStyle,
    private val effects: Effects,
) : BitmapOverlay() {

    private var width = 0
    private var height = 0
    private var buffers: Array<Bitmap>? = null
    private var index = 0

    override fun configure(videoSize: Size) {
        super.configure(videoSize)
        if (videoSize.width != width || videoSize.height != height || buffers == null) {
            width = videoSize.width.coerceAtLeast(2)
            height = videoSize.height.coerceAtLeast(2)
            buffers?.forEach { it.recycle() }
            buffers = Array(2) { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }
        }
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val bufs = buffers ?: Array(2) { Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888) }.also {
            buffers = it; width = 1080; height = 1920
        }
        index = (index + 1) % 2
        val bmp = bufs[index]
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        renderer.draw(canvas, width, height, presentationTimeUs / 1000, timeline, style, effects)
        return bmp
    }

    override fun release() {
        super.release()
        buffers?.forEach { it.recycle() }
        buffers = null
    }
}
