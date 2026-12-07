package com.reelcap.app.caption

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import com.reelcap.app.caption.CaptionRenderer.Companion.clamp01
import com.reelcap.app.caption.CaptionRenderer.Companion.contrastOn
import com.reelcap.app.caption.CaptionRenderer.Companion.easeOutCubic
import com.reelcap.app.caption.CaptionRenderer.Companion.withAlpha
import com.reelcap.app.data.CaptionPosition
import com.reelcap.app.data.CaptionStyle
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** A motion graphic placed on the EDITED timeline. */
data class RenderGraphic(val g: Graphic, val startMs: Long, val endMs: Long)

/**
 * Draws animated pop-up graphics (bar chart, counter, percent ring, step badge, callout) with
 * android.graphics so preview and export look identical. Not thread-safe (one per renderer).
 */
class GraphicRenderer(private val fonts: CaptionFonts) {

    private companion object { const val CARD_SCALE = 0.7f }

    private val card = Paint(Paint.ANTI_ALIAS_FLAG)
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val path = Path()
    private val partial = Path()

    fun draw(canvas: Canvas, w: Int, h: Int, t: Long, list: List<RenderGraphic>, style: CaptionStyle) {
        val r = list.lastOrNull { t >= it.startMs && t < it.endMs } ?: return
        val u = min(w, h * 9 / 16) / 100f
        val lt = t - r.startMs
        val left = r.endMs - t
        // Pop in with a slight overshoot, shrink out.
        val inK = clamp01(lt / 260f)
        val back = 1f + 2.4f * (inK - 1f).pow(3) + 1.4f * (inK - 1f).pow(2)
        val outK = clamp01(left / 220f)
        val scale = (0.72f + 0.28f * back) * (0.9f + 0.1f * outK)
        val alpha = min(clamp01(lt / 140f), outK)
        if (alpha <= 0.01f) return

        val cy = h * when (style.position) {
            CaptionPosition.TOP -> 0.5f
            CaptionPosition.MIDDLE -> 0.2f
            else -> 0.22f
        }
        val cx = w / 2f
        val accent = style.highlightColor
        canvas.save()
        // Cards are laid out on a 100-unit grid, then drawn at ~70% so they sit compactly over the video.
        canvas.scale(scale * CARD_SCALE, scale * CARD_SCALE, cx, cy)
        when (r.g.type) {
            GraphicType.CHART -> chart(canvas, cx, cy, u, lt, r.g, accent, alpha)
            GraphicType.COUNTER -> counter(canvas, cx, cy, u, lt, r.g, accent, alpha)
            GraphicType.PERCENT -> percent(canvas, cx, cy, u, lt, r.g, accent, alpha)
            GraphicType.STEP -> step(canvas, cx, cy, u, lt, r.g, accent, alpha)
            GraphicType.CALLOUT -> callout(canvas, cx, cy, u, lt, r.g, accent, alpha)
        }
        canvas.restore()
    }

    // ------------------------------------------------------------------ pieces

    private fun panel(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, u: Float, alpha: Float) {
        rect.set(l, t, r, b)
        card.color = withAlpha(0xF2151311.toInt(), alpha)
        card.setShadowLayer(4 * u, 0f, 1.2f * u, withAlpha(Color.BLACK, 0.55f * alpha))
        canvas.drawRoundRect(rect, 5 * u, 5 * u, card)
        card.clearShadowLayer()
        border.strokeWidth = 0.35f * u
        border.color = withAlpha(Color.WHITE, 0.14f * alpha)
        canvas.drawRoundRect(rect, 5 * u, 5 * u, border)
    }

    private fun label(canvas: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align = Paint.Align.LEFT, bold: Boolean = false) {
        text.typeface = if (bold) fonts.hook else fonts.label
        text.textSize = size
        text.letterSpacing = if (bold) -0.02f else 0.08f
        text.textAlign = align
        text.color = color
        canvas.drawText(s, x, y, text)
    }

    private fun fit(s: String, size: Float, maxW: Float, bold: Boolean): Float {
        text.typeface = if (bold) fonts.hook else fonts.label
        text.letterSpacing = if (bold) -0.02f else 0.08f
        text.textSize = size
        val m = text.measureText(s)
        return if (m <= maxW || m == 0f) size else size * maxW / m
    }

    private fun countUp(lt: Long, from: Double, to: Double, delay: Long = 160, dur: Long = 1000): Double {
        val k = easeOutCubic((lt - delay) / dur.toFloat())
        return from + (to - from) * k
    }

    // ------------------------------------------------------------------ types

    private fun chart(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, accent: Int, a: Float) {
        val pw = 66 * u
        val ph = 50 * u
        val l = cx - pw / 2
        val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a)
        val pad = 5 * u
        val lbl = g.label.ifBlank { "GROWTH" }
        label(c, lbl, l + pad, t + pad + 3.4f * u, 3.4f * u, withAlpha(Color.WHITE, 0.65f * a))
        val from = g.fromValue ?: 0.0
        val reveal = g.revealMs
        // With a reveal, the card holds on the first amount, then climbs when the speaker gets to the second.
        val shown = GraphicDetector.format(countUp(lt, from, g.value, delay = if (reveal > 0) reveal else 160), g.prefix, g.suffix)
        label(c, shown, l + pad, t + pad + 14f * u, fit(shown, 10.5f * u, pw * 0.6f, true), withAlpha(Color.WHITE, a), bold = true)

        // Growth badge
        val badge = g.fromValue?.takeIf { it > 0 }?.let {
            val pct = (g.value - it) / it * 100
            (if (pct >= 0) "+" else "−") + GraphicDetector.format(kotlin.math.abs(pct)).replace(",", "") + "%"
        } ?: "▲"
        text.typeface = fonts.hook; text.textSize = 3.6f * u; text.letterSpacing = 0f
        val bw = text.measureText(badge) + 4 * u
        val bk = clamp01((lt - reveal - 700) / 250f)
        rect.set(l + pw - pad - bw, t + pad - 0.5f * u, l + pw - pad, t + pad + 5.5f * u)
        fill.color = withAlpha(accent, a * bk)
        c.drawRoundRect(rect, 3 * u, 3 * u, fill)
        label(c, badge, rect.centerX(), rect.bottom - 1.6f * u, 3.6f * u, withAlpha(contrastOn(accent), a * bk), Paint.Align.CENTER, bold = true)

        // Bars: a rising run of five, from the "from" value up to the final one when we know both.
        val heights: List<Float> = if (g.fromValue != null && g.value > 0 && g.fromValue > 0) {
            val up = g.value >= g.fromValue
            val r0 = (if (up) g.fromValue / g.value else g.value / g.fromValue).toFloat().coerceIn(0.14f, 0.85f)
            val rising = List(5) { i -> r0 + (1f - r0) * (i / 4f).pow(1.35f) }
            if (up) rising else rising.reversed()
        } else listOf(0.22f, 0.31f, 0.4f, 0.52f, 0.7f, 1f)
        val labelled = g.fromValue != null
        val areaTop = t + 22 * u
        val areaBottom = t + ph - pad - (if (labelled) 4.5f * u else 0f)
        val areaH = areaBottom - areaTop
        val n = heights.size
        val gap = 2.2f * u
        val areaL = l + pad
        val areaR = l + pw - pad
        val barW = (areaR - areaL - gap * (n - 1)) / n
        path.reset()
        heights.forEachIndexed { i, hFrac ->
            val delay = if (reveal > 0) (if (i == 0) 150L else reveal + (i - 1) * 110L) else 150L + i * 110L
            val k = easeOutCubic((lt - delay) / 480f)
            val bh = max(areaH * hFrac * k, 0.6f * u)
            val bl = areaL + i * (barW + gap)
            rect.set(bl, areaBottom - bh, bl + barW, areaBottom)
            fill.color = if (i == n - 1) withAlpha(accent, a) else withAlpha(Color.WHITE, (0.16f + 0.1f * i / n) * a)
            c.drawRoundRect(rect, 1.2f * u, 1.2f * u, fill)
            val topY = areaBottom - areaH * hFrac
            if (i == 0) path.moveTo(bl + barW / 2, topY - 2 * u) else path.lineTo(bl + barW / 2, topY - 2 * u)
            if (labelled && (i == 0 || i == n - 1)) {
                val v = if (i == 0) g.fromValue ?: 0.0 else g.value
                label(c, GraphicDetector.format(v, g.prefix, g.suffix), bl + barW / 2, areaBottom + 3.8f * u, 3.2f * u, withAlpha(Color.WHITE, 0.7f * a * k), Paint.Align.CENTER)
            }
        }
        // Trend line drawn on progressively, with a dot at the tip.
        val tk = easeOutCubic((lt - (if (reveal > 0) reveal + 350 else 500)) / 700f)
        if (tk > 0f) {
            val pm = PathMeasure(path, false)
            partial.reset()
            pm.getSegment(0f, pm.length * tk, partial, true)
            line.strokeWidth = 0.9f * u
            line.color = withAlpha(Color.WHITE, 0.9f * a)
            c.drawPath(partial, line)
            val pos = FloatArray(2)
            pm.getPosTan(pm.length * tk, pos, null)
            fill.color = withAlpha(Color.WHITE, a)
            c.drawCircle(pos[0], pos[1], 1.4f * u, fill)
        }
    }

    private fun counter(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, accent: Int, a: Float) {
        val range = g.fromValue?.let { GraphicDetector.format(it, g.prefix) + "–" }
        val final = (range ?: "") + GraphicDetector.format(g.value, g.prefix, g.suffix)
        val size = fit(final, 16 * u, 58 * u, true)
        text.typeface = fonts.hook; text.textSize = size; text.letterSpacing = -0.02f
        val vw = text.measureText(final)
        val lbl = g.label
        val lsize = if (lbl.isBlank()) 0f else fit(lbl, 4.2f * u, 58 * u, false)
        text.typeface = fonts.label; text.textSize = lsize; text.letterSpacing = 0.08f
        val lw = if (lbl.isBlank()) 0f else text.measureText(lbl)
        val pw = max(vw, lw) + 12 * u
        val ph = size * 1.05f + (if (lbl.isBlank()) 0f else lsize * 2.2f) + 9 * u
        panel(c, cx - pw / 2, cy - ph / 2, cx + pw / 2, cy + ph / 2, u, a)
        val baseline = cy - ph / 2 + 4.5f * u + size * 0.86f
        val shown = if (range != null) final
        else GraphicDetector.format(countUp(lt, 0.0, g.value, dur = 850).let { if (g.value % 1.0 == 0.0) kotlin.math.round(it) else it }, g.prefix, g.suffix)
        label(c, shown, cx, baseline, size, withAlpha(Color.WHITE, a), Paint.Align.CENTER, bold = true)
        // Accent underline grows under the number.
        val k = easeOutCubic((lt - 250) / 500f)
        rect.set(cx - vw / 2 * k, baseline + 1.6f * u, cx + vw / 2 * k, baseline + 2.6f * u)
        fill.color = withAlpha(accent, a)
        c.drawRoundRect(rect, u, u, fill)
        if (lbl.isNotBlank()) label(c, lbl, cx, baseline + 3.2f * u + lsize * 1.2f, lsize, withAlpha(Color.WHITE, 0.7f * a), Paint.Align.CENTER)
    }

    private fun percent(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, accent: Int, a: Float) {
        val hasLabel = g.label.isNotBlank()
        val pw = 46 * u
        val ph = if (hasLabel) 52 * u else 46 * u
        val top = cy - ph / 2
        panel(c, cx - pw / 2, top, cx + pw / 2, top + ph, u, a)
        val rr = 15 * u
        val rcy = top + 6 * u + rr
        rect.set(cx - rr, rcy - rr, cx + rr, rcy + rr)
        line.strokeWidth = 3.4f * u
        line.color = withAlpha(Color.WHITE, 0.14f * a)
        c.drawArc(rect, 0f, 360f, false, line)
        val k = easeOutCubic((lt - 150) / 1000f)
        line.color = withAlpha(accent, a)
        c.drawArc(rect, -90f, 360f * (g.value / 100.0).toFloat().coerceIn(0f, 1f) * k, false, line)
        val shown = GraphicDetector.format(kotlin.math.round(g.value * k), "", "%")
        label(c, shown, cx, rcy + 3.2f * u, fit(shown, 9 * u, rr * 1.5f, true), withAlpha(Color.WHITE, a), Paint.Align.CENTER, bold = true)
        if (hasLabel) label(c, g.label, cx, top + ph - 4.5f * u, fit(g.label, 3.6f * u, pw - 8 * u, false), withAlpha(Color.WHITE, 0.7f * a), Paint.Align.CENTER)
    }

    private fun step(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, accent: Int, a: Float) {
        val num = g.value.toInt().toString().padStart(2, '0')
        val lbl = g.label.ifBlank { "STEP ${g.value.toInt()}" }
        val lsize = fit(lbl, 5 * u, 50 * u, true)
        text.typeface = fonts.hook; text.textSize = lsize; text.letterSpacing = -0.02f
        val lw = text.measureText(lbl)
        val box = 15 * u
        val pw = box + lw + 12 * u
        val ph = box + 5 * u
        val slide = (1f - easeOutCubic(lt / 320f)) * -10 * u
        val l = cx - pw / 2 + slide
        val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a)
        rect.set(l + 2.5f * u, t + 2.5f * u, l + 2.5f * u + box, t + 2.5f * u + box)
        fill.color = withAlpha(accent, a)
        c.drawRoundRect(rect, 3.4f * u, 3.4f * u, fill)
        label(c, num, rect.centerX(), rect.centerY() + 3f * u, 8 * u, withAlpha(contrastOn(accent), a), Paint.Align.CENTER, bold = true)
        val tk = clamp01((lt - 120) / 220f)
        label(c, lbl, rect.right + 4 * u, cy + lsize * 0.36f, lsize, withAlpha(Color.WHITE, a * tk), bold = true)
    }

    private fun callout(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, accent: Int, a: Float) {
        val s = g.label.ifBlank { "IMPORTANT" }
        val size = fit(s, 7.5f * u, 66 * u, true)
        text.typeface = fonts.hook; text.textSize = size; text.letterSpacing = -0.02f
        val tw = text.measureText(s)
        val pulse = 1f + 0.035f * sin(lt / 90.0).toFloat() * (1f - clamp01(lt / 900f))
        c.save()
        c.rotate(-3f, cx, cy)
        c.scale(pulse, pulse, cx, cy)
        rect.set(cx - tw / 2 - 5 * u, cy - size * 0.75f, cx + tw / 2 + 5 * u, cy + size * 0.6f)
        fill.color = withAlpha(accent, a)
        fill.setShadowLayer(3 * u, 0f, u, withAlpha(Color.BLACK, 0.5f * a))
        c.drawRoundRect(rect, 3 * u, 3 * u, fill)
        fill.clearShadowLayer()
        label(c, s, cx, cy + size * 0.28f, size, withAlpha(contrastOn(accent), a), Paint.Align.CENTER, bold = true)
        c.restore()
    }
}
