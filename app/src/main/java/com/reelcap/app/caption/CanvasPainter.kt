package com.reelcap.app.caption

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import com.reelcap.app.data.CanvasSettings
import com.reelcap.app.data.Framing
import com.reelcap.app.data.VideoPose
import com.reelcap.app.render.SoftBlur

/** Fills the part of the frame the video doesn't reach, in the preview, the export and a saved picture alike. */
class CanvasPainter(poster: Bitmap?) {
    private val soft: Bitmap? = poster?.let(SoftBlur::of)
    private val path = Path()
    private val matrix = Matrix()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    fun draw(canvas: Canvas, w: Int, h: Int, pose: VideoPose, videoAspect: Float, settings: CanvasSettings) {
        if (!Framing.leavesGaps(pose, videoAspect, w.toFloat() / h)) return
        val c = Framing.corners(pose, videoAspect, w.toFloat(), h.toFloat())
        path.rewind()
        // A pixel inside the video's edge, so no dark line shows between the two.
        val cx = (c[0] + c[4]) / 2
        val cy = (c[1] + c[5]) / 2
        for (i in 0 until 4) {
            val x = c[i * 2] + if (c[i * 2] < cx) 1f else -1f
            val y = c[i * 2 + 1] + if (c[i * 2 + 1] < cy) 1f else -1f
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.save()
        canvas.clipOutPath(path)
        val color = settings.color
        val img = soft
        if (color != null || img == null) canvas.drawColor(color ?: 0xFF15110E.toInt())
        else {
            val k = maxOf(w.toFloat() / img.width, h.toFloat() / img.height) * 1.12f
            matrix.reset()
            matrix.postScale(k, k)
            matrix.postTranslate((w - img.width * k) / 2f, (h - img.height * k) / 2f)
            canvas.drawBitmap(img, matrix, paint)
        }
        canvas.restore()
    }
}
