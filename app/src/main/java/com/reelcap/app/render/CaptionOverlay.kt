package com.reelcap.app.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import androidx.media3.common.util.Size
import androidx.media3.effect.BitmapOverlay
import com.reelcap.app.caption.CaptionRenderer
import com.reelcap.app.caption.CaptionTimeline
import com.reelcap.app.data.CaptionStyle
import com.reelcap.app.data.BRoll
import com.reelcap.app.data.BRollImages
import com.reelcap.app.data.BRollKind
import com.reelcap.app.data.Effects
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.RenderBRoll
import com.reelcap.app.data.activeAt
import java.io.File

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
    private val brolls: List<RenderBRoll> = emptyList(),
    private val background: FrameBackground? = null,
    /** The person's own photos and logos. */
    private val pictureFile: (Graphic) -> File = { File(it.file) },
    private val fileOf: (BRoll) -> File = { File(it.file) },
    /** The speaker cut out, for scenes they stand in front of. */
    private val cutouts: CutoutFrames? = null,
) : BitmapOverlay() {

    private val images = HashMap<String, Bitmap?>()
    private val pictures = HashMap<String, Bitmap?>()
    private val videos = HashMap<String, BRollFrames?>()
    private val brollPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val matrix = Matrix()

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
        val t = presentationTimeUs / 1000
        background?.draw(canvas, width, height, t)
        brolls.activeAt(t)?.let { drawBRoll(canvas, it, t) }
        renderer.draw(
            canvas, width, height, t, timeline, style, effects,
            pictureOf = { g -> pictures.getOrPut(g.file) { BRollImages.decode(pictureFile(g), (maxOf(width, height) * 1.1f).toInt()) } },
            personOf = { cutouts?.at(t) },
        )
        return bmp
    }

    private fun drawBRoll(canvas: Canvas, r: RenderBRoll, t: Long) {
        val frame: Bitmap = when (r.b.kind) {
            BRollKind.IMAGE -> images.getOrPut(r.id) { BRollImages.decode(fileOf(r.b), (maxOf(width, height) * 1.1f).toInt()) }
            BRollKind.VIDEO -> videos.getOrPut(r.id) {
                try { BRollFrames(fileOf(r.b), r.b.mediaDurationMs) } catch (_: Exception) { null }
            }?.frameAt(r.mediaTimeMs(t))
        } ?: return
        // Cover-fit, then the camera move and transition around the centre.
        val cover = maxOf(width.toFloat() / frame.width, height.toFloat() / frame.height) * r.scale(t)
        matrix.reset()
        matrix.postScale(cover, cover)
        matrix.postTranslate((width - frame.width * cover) / 2f + r.offsetX(t) * width, (height - frame.height * cover) / 2f)
        brollPaint.alpha = (255 * r.alpha(t)).toInt().coerceIn(0, 255)
        canvas.drawBitmap(frame, matrix, brollPaint)
    }

    override fun release() {
        cutouts?.close()
        videos.values.forEach { it?.release() }
        videos.clear()
        images.values.forEach { it?.recycle() }
        images.clear()
        pictures.values.forEach { it?.recycle() }
        pictures.clear()
        super.release()
        buffers?.forEach { it.recycle() }
        buffers = null
    }
}
