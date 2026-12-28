package com.reelcap.app.caption

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.PICTURE_CIRCLE
import com.reelcap.app.data.PICTURE_PLAIN
import com.reelcap.app.data.Pictures
import kotlin.math.max
import kotlin.math.min

/** Draws the person's own photos and logos: over the video, under the captions. Not thread-safe (one per renderer). */
class PictureRenderer {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val area = RectF()
    private val matrix = Matrix()
    private var shaderOf: Bitmap? = null
    private var shader: BitmapShader? = null

    /** Where the ones drawn since [clear] are, from the bottom one to the top one. */
    val boxes = ArrayList<GraphicBox>()

    fun clear() = boxes.clear()

    fun draw(canvas: Canvas, w: Int, h: Int, t: Long, list: List<RenderGraphic>, pictureOf: (Graphic) -> Bitmap?) {
        for (r in list) if (t >= r.startMs && t < r.endMs) draw(canvas, w, h, t, r, pictureOf(r.g))
    }

    private fun draw(canvas: Canvas, w: Int, h: Int, t: Long, r: RenderGraphic, bmp: Bitmap?) {
        val g = r.g
        val sp = g.animSpeed.coerceIn(0.25f, 4f)
        // One that is on all the time is simply there, from the first frame to the last.
        val inK = if (g.always) 1f else easeOut((t - r.startMs) * sp / IN_MS)
        val outK = if (g.always) 0f else (1f - (r.endMs - t) * sp / OUT_MS).coerceIn(0f, 1f)
        val alpha = min(inK * 1.4f, 1f) * (1f - outK)
        if (g.fillsFrame) {
            boxes += GraphicBox(g.id, w / 2f, h / 2f, RectF(0f, 0f, w.toFloat(), h.toFloat()), 1f, 0f)
            if (bmp == null) return
            // It fills the frame and moves in slowly, like a photo in the B-roll.
            val along = ((t - r.startMs).toFloat() / (r.endMs - r.startMs).coerceAtLeast(1)).coerceIn(0f, 1f)
            val k = max(w.toFloat() / bmp.width, h.toFloat() / bmp.height) * (1f + 0.07f * along)
            matrix.setScale(k, k)
            matrix.postTranslate((w - bmp.width * k) / 2f, (h - bmp.height * k) / 2f)
            paint.shader = null
            paint.alpha = (alpha * 255).toInt()
            canvas.drawBitmap(bmp, matrix, paint)
            paint.alpha = 255
            return
        }
        val (fw, fh) = Pictures.size(g.value, g.design, w.toFloat() / h)
        val cx = (if (g.x >= 0f) g.x else 0.5f) * w
        val cy = (if (g.y >= 0f) g.y else 0.44f) * h
        area.set(cx - fw * w / 2, cy - fh * h / 2, cx + fw * w / 2, cy + fh * h / 2)
        val scale = g.scale.coerceIn(0.1f, 4f)
        boxes += GraphicBox(g.id, cx, cy, RectF(area), scale, g.rotation)
        if (bmp == null) return
        val size = scale * (0.9f + 0.1f * inK) * (1f - 0.05f * outK)
        canvas.save()
        canvas.rotate(g.rotation, cx, cy)
        canvas.scale(size, size, cx, cy)
        if (g.design == PICTURE_PLAIN) {
            paint.shader = null
            paint.alpha = (alpha * 255).toInt()
            canvas.drawBitmap(bmp, null, area, paint)
        } else {
            // A shader instead of a clip, so the round edge is smooth in the export too.
            val s = if (shaderOf === bmp) shader!! else BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { shaderOf = bmp; shader = it }
            val k = max(area.width() / bmp.width, area.height() / bmp.height)
            matrix.setScale(k, k)
            matrix.postTranslate(cx - bmp.width * k / 2, cy - bmp.height * k / 2)
            s.setLocalMatrix(matrix)
            val round = if (g.design == PICTURE_CIRCLE) area.width() / 2 else min(area.width(), area.height()) * 0.07f
            val u = min(w, h * 9 / 16) / 100f
            // The shadow lies a little inside the picture, so no dark line shows at its edge.
            // A cut-out logo gets a white tile to stand on.
            shadow.color = if (bmp.hasAlpha()) Color.argb((alpha * 255).toInt(), 255, 255, 255) else Color.argb((alpha * 255).toInt(), 0, 0, 0)
            shadow.setShadowLayer(3.2f * u, 0f, 1.1f * u, Color.argb((alpha * 105).toInt(), 0, 0, 0))
            val inset = min(0.5f * u, area.width() / 10)
            area.inset(inset, inset)
            canvas.drawRoundRect(area, round, round, shadow)
            area.inset(-inset, -inset)
            paint.shader = s
            paint.alpha = (alpha * 255).toInt()
            canvas.drawRoundRect(area, round, round, paint)
            paint.shader = null
        }
        paint.alpha = 255
        canvas.restore()
    }

    private fun easeOut(x: Float): Float = x.coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) * (1f - it) }

    private companion object {
        const val IN_MS = 320f
        const val OUT_MS = 220f
    }
}
