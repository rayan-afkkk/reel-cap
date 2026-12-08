package com.reelcap.app.caption

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Shader
import com.reelcap.app.caption.CaptionRenderer.Companion.clamp01
import com.reelcap.app.caption.CaptionRenderer.Companion.contrastOn
import com.reelcap.app.caption.CaptionRenderer.Companion.easeOutCubic
import com.reelcap.app.caption.CaptionRenderer.Companion.withAlpha
import com.reelcap.app.data.CaptionPosition
import com.reelcap.app.data.CaptionStyle
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicLook
import com.reelcap.app.data.GraphicType
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** A motion graphic placed on the EDITED timeline. */
data class RenderGraphic(val g: Graphic, val startMs: Long, val endMs: Long)

/**
 * Where the last graphic was drawn, so the editor can hit-test and outline it.
 * [rect] is in the graphic's local layout space around ([cx], [cy]); screen = centre + rotate(scale * (p - centre)).
 */
class GraphicBox(val id: String, val cx: Float, val cy: Float, val rect: RectF, val scale: Float, val rotation: Float) {
    /** True when the screen point is on the graphic (with [slop] px of tolerance). */
    fun contains(x: Float, y: Float, slop: Float = 0f): Boolean {
        val dx = x - cx; val dy = y - cy
        val r = Math.toRadians(-rotation.toDouble())
        val lx = (dx * cos(r) - dy * sin(r)).toFloat() / scale + cx
        val ly = (dx * sin(r) + dy * cos(r)).toFloat() / scale + cy
        val s = slop / scale
        return lx >= rect.left - s && lx <= rect.right + s && ly >= rect.top - s && ly <= rect.bottom + s
    }

    /** Screen position of a local point. */
    fun toScreen(lx: Float, ly: Float): Pair<Float, Float> {
        val dx = (lx - cx) * scale; val dy = (ly - cy) * scale
        val r = Math.toRadians(rotation.toDouble())
        return (cx + dx * cos(r) - dy * sin(r)).toFloat() to (cy + dx * sin(r) + dy * cos(r)).toFloat()
    }
}

/**
 * Draws animated pop-up graphics with android.graphics so preview and export look identical.
 * Each type has three designs; the colour look (dark, light or accent card) is shared per project.
 * Not thread-safe (one per renderer).
 */
class GraphicRenderer(private val fonts: CaptionFonts) {

    private companion object {
        const val CARD_SCALE = 0.7f
        const val UP = 0xFF12B76A.toInt()
        const val DOWN = 0xFFF04438.toInt()
    }

    private val card = Paint(Paint.ANTI_ALIAS_FLAG)
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val bounds = RectF()
    private val path = Path()
    private val partial = Path()

    // Colours for the current frame, from the project look.
    private var fg = Color.WHITE
    private var panelColor = 0xF2151311.toInt()
    private var acc = Color.WHITE
    private var onAcc = Color.BLACK

    /** The graphic drawn in the last [draw] call, or null. */
    var lastBox: GraphicBox? = null
        private set

    fun clear() { lastBox = null }

    fun draw(canvas: Canvas, w: Int, h: Int, t: Long, list: List<RenderGraphic>, style: CaptionStyle, look: GraphicLook = GraphicLook.AUTO) {
        lastBox = null
        val r = list.lastOrNull { t >= it.startMs && t < it.endMs } ?: return
        val g = r.g
        val u = min(w, h * 9 / 16) / 100f
        val lt = t - r.startMs
        val left = r.endMs - t
        // Pop in with a slight overshoot, shrink out.
        val inK = clamp01(lt / 260f)
        val back = 1f + 2.4f * (inK - 1f).pow(3) + 1.4f * (inK - 1f).pow(2)
        val outK = clamp01(left / 220f)
        val pop = (0.72f + 0.28f * back) * (0.9f + 0.1f * outK)
        val alpha = min(clamp01(lt / 140f), outK)
        if (alpha <= 0.01f) return

        val defaultCy = when (style.position) {
            CaptionPosition.TOP -> 0.5f
            CaptionPosition.MIDDLE -> 0.2f
            else -> 0.22f
        }
        val cx = if (g.x >= 0f) g.x * w else w / 2f
        val cy = (if (g.y >= 0f) g.y else defaultCy) * h
        setLook(resolveLook(look, list), style.highlightColor)

        val userScale = g.scale.coerceIn(0.3f, 4f)
        canvas.save()
        canvas.rotate(g.rotation, cx, cy)
        canvas.scale(pop * CARD_SCALE * userScale, pop * CARD_SCALE * userScale, cx, cy)
        bounds.setEmpty()
        val design = designOf(g)
        when (g.type) {
            GraphicType.CHART -> when (design) {
                1 -> lineChart(canvas, cx, cy, u, lt, g, alpha)
                2 -> candles(canvas, cx, cy, u, lt, g, alpha)
                else -> chart(canvas, cx, cy, u, lt, g, alpha)
            }
            GraphicType.COUNTER -> when (design) {
                1 -> bigNumber(canvas, cx, cy, u, lt, g, alpha)
                2 -> ticker(canvas, cx, cy, u, lt, g, alpha)
                else -> counter(canvas, cx, cy, u, lt, g, alpha)
            }
            GraphicType.PERCENT -> when (design) {
                1 -> percentBar(canvas, cx, cy, u, lt, g, alpha)
                2 -> gauge(canvas, cx, cy, u, lt, g, alpha)
                else -> percent(canvas, cx, cy, u, lt, g, alpha)
            }
            GraphicType.STEP -> when (design) {
                1 -> numeral(canvas, cx, cy, u, lt, g, alpha)
                2 -> checklist(canvas, cx, cy, u, lt, g, alpha)
                else -> step(canvas, cx, cy, u, lt, g, alpha)
            }
            GraphicType.CALLOUT -> when (design) {
                1 -> highlight(canvas, cx, cy, u, lt, g, alpha)
                2 -> bubble(canvas, cx, cy, u, lt, g, alpha)
                else -> callout(canvas, cx, cy, u, lt, g, alpha)
            }
            GraphicType.TEXT -> freeText(canvas, cx, cy, u, g, alpha, design)
        }
        canvas.restore()
        if (!bounds.isEmpty) lastBox = GraphicBox(g.id, cx, cy, RectF(bounds), CARD_SCALE * userScale, g.rotation)
    }

    /** Auto picks a look per project (seeded by its graphics) so videos don't all look the same. */
    private fun resolveLook(look: GraphicLook, list: List<RenderGraphic>): GraphicLook {
        if (look != GraphicLook.AUTO) return look
        val seed = abs((list.firstOrNull()?.g?.id ?: "").hashCode())
        return listOf(GraphicLook.DARK, GraphicLook.LIGHT, GraphicLook.COLOR)[seed % 3]
    }

    private fun designOf(g: Graphic): Int = if (g.design in 0..2) g.design else abs(g.id.hashCode() / 7) % 3

    private fun setLook(look: GraphicLook, accent: Int) {
        when (look) {
            GraphicLook.LIGHT -> { panelColor = 0xF7FFFFFF.toInt(); fg = 0xFF111114.toInt(); acc = accent }
            GraphicLook.COLOR -> { panelColor = withAlpha(accent, 0.97f); fg = contrastOn(accent); acc = contrastOn(accent) }
            else -> { panelColor = 0xF2151311.toInt(); fg = Color.WHITE; acc = accent }
        }
        onAcc = contrastOn(acc)
    }

    // ------------------------------------------------------------------ pieces

    private fun record(l: Float, t: Float, r: Float, b: Float) {
        if (bounds.isEmpty) bounds.set(l, t, r, b) else bounds.union(l, t, r, b)
    }

    private fun panel(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, u: Float, alpha: Float, radius: Float = 5f) {
        record(l, t, r, b)
        rect.set(l, t, r, b)
        card.color = withAlpha(panelColor, alpha)
        card.setShadowLayer(4 * u, 0f, 1.2f * u, withAlpha(Color.BLACK, 0.45f * alpha))
        canvas.drawRoundRect(rect, radius * u, radius * u, card)
        card.clearShadowLayer()
        border.strokeWidth = 0.35f * u
        border.color = withAlpha(fg, 0.12f * alpha)
        canvas.drawRoundRect(rect, radius * u, radius * u, border)
    }

    private fun label(canvas: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align = Paint.Align.LEFT, bold: Boolean = false, shadow: Boolean = false) {
        text.typeface = if (bold) fonts.hook else fonts.label
        text.textSize = size
        text.letterSpacing = if (bold) -0.02f else 0.08f
        text.textAlign = align
        text.color = color
        if (shadow) text.setShadowLayer(size * 0.12f, 0f, size * 0.05f, withAlpha(Color.BLACK, 0.6f * Color.alpha(color) / 255f))
        canvas.drawText(s, x, y, text)
        if (shadow) text.clearShadowLayer()
    }

    private fun measure(s: String, size: Float, bold: Boolean): Float {
        text.typeface = if (bold) fonts.hook else fonts.label
        text.letterSpacing = if (bold) -0.02f else 0.08f
        text.textSize = size
        return text.measureText(s)
    }

    private fun fit(s: String, size: Float, maxW: Float, bold: Boolean): Float {
        val m = measure(s, size, bold)
        return if (m <= maxW || m == 0f) size else size * maxW / m
    }

    private fun countUp(lt: Long, from: Double, to: Double, delay: Long = 160, dur: Long = 1000): Double {
        val k = easeOutCubic((lt - delay) / dur.toFloat())
        return from + (to - from) * k
    }

    /** Header shared by the chart designs: label, counting value and a growth badge. Returns the chart area top. */
    private fun chartHeader(c: Canvas, l: Float, t: Float, pw: Float, u: Float, lt: Long, g: Graphic, a: Float, badgeColor: Int?): Float {
        val pad = 5 * u
        label(c, g.label.ifBlank { "GROWTH" }, l + pad, t + pad + 3.4f * u, 3.4f * u, withAlpha(fg, 0.65f * a))
        val from = g.fromValue ?: 0.0
        val reveal = g.revealMs
        val shown = GraphicDetector.format(countUp(lt, from, g.value, delay = if (reveal > 0) reveal else 160), g.prefix, g.suffix)
        label(c, shown, l + pad, t + pad + 14f * u, fit(shown, 10.5f * u, pw * 0.6f, true), withAlpha(fg, a), bold = true)
        val badge = g.fromValue?.takeIf { it > 0 }?.let {
            val pct = (g.value - it) / it * 100
            (if (pct >= 0) "▲ " else "▼ ") + GraphicDetector.format(abs(pct)).replace(",", "") + "%"
        } ?: "▲"
        val bk = clamp01((lt - reveal - 700) / 250f)
        val bw = measure(badge, 3.6f * u, true) + 4 * u
        rect.set(l + pw - pad - bw, t + pad - 0.5f * u, l + pw - pad, t + pad + 5.5f * u)
        val bc = badgeColor ?: acc
        fill.color = withAlpha(bc, a * bk)
        c.drawRoundRect(rect, 3 * u, 3 * u, fill)
        label(c, badge, rect.centerX(), rect.bottom - 1.6f * u, 3.6f * u, withAlpha(contrastOn(bc), a * bk), Paint.Align.CENTER, bold = true)
        return t + 22 * u
    }

    /** Deterministic jagged series from the graphic's values, rising (or falling) to the end value. */
    private fun series(g: Graphic, n: Int): List<Float> {
        val up = g.fromValue == null || g.value >= g.fromValue
        val r0 = if (g.fromValue != null && g.value > 0 && g.fromValue > 0) {
            (if (up) g.fromValue / g.value else g.value / g.fromValue).toFloat().coerceIn(0.1f, 0.8f)
        } else 0.15f
        val seed = abs(g.id.hashCode())
        val pts = List(n) { i ->
            val k = i / (n - 1f)
            val base = r0 + (1f - r0) * k.pow(1.25f)
            val noise = if (i == 0 || i == n - 1) 0f else (((seed / (i + 3)) % 17) / 17f - 0.45f) * 0.16f
            (base + noise).coerceIn(0.04f, 1f)
        }
        return if (up) pts else pts.reversed()
    }

    // ------------------------------------------------------------------ CHART

    private fun chart(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val pw = 66 * u
        val ph = 50 * u
        val l = cx - pw / 2
        val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a)
        val pad = 5 * u
        val reveal = g.revealMs
        val areaTop = chartHeader(c, l, t, pw, u, lt, g, a, null)

        val heights: List<Float> = if (g.fromValue != null && g.value > 0 && g.fromValue > 0) {
            val up = g.value >= g.fromValue
            val r0 = (if (up) g.fromValue / g.value else g.value / g.fromValue).toFloat().coerceIn(0.14f, 0.85f)
            val rising = List(5) { i -> r0 + (1f - r0) * (i / 4f).pow(1.35f) }
            if (up) rising else rising.reversed()
        } else listOf(0.22f, 0.31f, 0.4f, 0.52f, 0.7f, 1f)
        val labelled = g.fromValue != null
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
            fill.color = if (i == n - 1) withAlpha(acc, a) else withAlpha(fg, (0.16f + 0.1f * i / n) * a)
            c.drawRoundRect(rect, 1.2f * u, 1.2f * u, fill)
            val topY = areaBottom - areaH * hFrac
            if (i == 0) path.moveTo(bl + barW / 2, topY - 2 * u) else path.lineTo(bl + barW / 2, topY - 2 * u)
            if (labelled && (i == 0 || i == n - 1)) {
                val v = if (i == 0) g.fromValue ?: 0.0 else g.value
                label(c, GraphicDetector.format(v, g.prefix, g.suffix), bl + barW / 2, areaBottom + 3.8f * u, 3.2f * u, withAlpha(fg, 0.7f * a * k), Paint.Align.CENTER)
            }
        }
        val tk = easeOutCubic((lt - (if (reveal > 0) reveal + 350 else 500)) / 700f)
        if (tk > 0f) {
            val pm = PathMeasure(path, false)
            partial.reset()
            pm.getSegment(0f, pm.length * tk, partial, true)
            line.strokeWidth = 0.9f * u
            line.shader = null
            line.color = withAlpha(fg, 0.9f * a)
            c.drawPath(partial, line)
            val pos = FloatArray(2)
            pm.getPosTan(pm.length * tk, pos, null)
            fill.color = withAlpha(fg, a)
            c.drawCircle(pos[0], pos[1], 1.4f * u, fill)
        }
    }

    /** Crypto-style area chart: jagged line with a gradient fill and a glowing tip. */
    private fun lineChart(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val pw = 70 * u
        val ph = 50 * u
        val l = cx - pw / 2
        val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a)
        val up = g.fromValue == null || g.value >= g.fromValue
        val trend = if (up) UP else DOWN
        val areaTop = chartHeader(c, l, t, pw, u, lt, g, a, trend)
        val pad = 5 * u
        val areaL = l + pad
        val areaR = l + pw - pad
        val areaB = t + ph - pad
        val areaH = areaB - areaTop
        // Grid
        line.shader = null
        line.strokeWidth = 0.25f * u
        line.color = withAlpha(fg, 0.1f * a)
        for (i in 0..3) {
            val y = areaTop + areaH * i / 3f
            c.drawLine(areaL, y, areaR, y, line)
        }
        val pts = series(g, 16)
        path.reset()
        pts.forEachIndexed { i, v ->
            val x = areaL + (areaR - areaL) * i / (pts.size - 1)
            val y = areaB - areaH * v
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        val k = easeOutCubic((lt - (if (g.revealMs > 0) g.revealMs else 200)) / 1300f).coerceAtLeast(0.02f)
        val pm = PathMeasure(path, false)
        partial.reset()
        pm.getSegment(0f, pm.length * k, partial, true)
        val pos = FloatArray(2)
        pm.getPosTan(pm.length * k, pos, null)
        // Area fill under the drawn part
        val area = Path(partial)
        area.lineTo(pos[0], areaB); area.lineTo(areaL, areaB); area.close()
        shade.shader = LinearGradient(0f, areaTop, 0f, areaB, withAlpha(trend, 0.38f * a), withAlpha(trend, 0f), Shader.TileMode.CLAMP)
        c.drawPath(area, shade)
        shade.shader = null
        line.strokeWidth = 0.9f * u
        line.color = withAlpha(trend, a)
        c.drawPath(partial, line)
        fill.color = withAlpha(trend, 0.25f * a)
        c.drawCircle(pos[0], pos[1], 3f * u, fill)
        fill.color = withAlpha(if (fg == Color.WHITE) Color.WHITE else trend, a)
        c.drawCircle(pos[0], pos[1], 1.3f * u, fill)
    }

    /** Candlestick chart that builds candle by candle. */
    private fun candles(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val pw = 70 * u
        val ph = 50 * u
        val l = cx - pw / 2
        val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a)
        val up = g.fromValue == null || g.value >= g.fromValue
        val areaTop = chartHeader(c, l, t, pw, u, lt, g, a, if (up) UP else DOWN)
        val pad = 5 * u
        val areaL = l + pad
        val areaR = l + pw - pad
        val areaB = t + ph - pad
        val areaH = areaB - areaTop
        val pts = series(g, 10)
        val n = pts.size - 1
        val slot = (areaR - areaL) / n
        val seed = abs(g.id.hashCode())
        for (i in 0 until n) {
            val k = easeOutCubic((lt - 200 - i * 90) / 260f)
            if (k <= 0f) continue
            val o = pts[i]; val cl = pts[i + 1]
            val rising = cl >= o
            val wick = 0.04f + ((seed / (i + 5)) % 7) / 100f
            val hi = max(o, cl) + wick
            val lo = min(o, cl) - wick * 0.8f
            val col = withAlpha(if (rising) UP else DOWN, a)
            val x = areaL + slot * (i + 0.5f)
            val mid = areaB - areaH * (o + cl) / 2f
            fun y(v: Float) = mid + (areaB - areaH * v - mid) * k
            line.shader = null
            line.strokeWidth = 0.45f * u
            line.color = col
            c.drawLine(x, y(hi.coerceAtMost(1.05f)), x, y(lo.coerceAtLeast(0f)), line)
            val top = y(max(o, cl)); val bot = y(min(o, cl))
            rect.set(x - slot * 0.3f, top, x + slot * 0.3f, max(bot, top + 0.8f * u))
            fill.color = col
            c.drawRoundRect(rect, 0.5f * u, 0.5f * u, fill)
        }
    }

    // ------------------------------------------------------------------ COUNTER

    private fun counter(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val range = g.fromValue?.let { GraphicDetector.format(it, g.prefix) + "–" }
        val final = (range ?: "") + GraphicDetector.format(g.value, g.prefix, g.suffix)
        val size = fit(final, 16 * u, 58 * u, true)
        val vw = measure(final, size, true)
        val lbl = g.label
        val lsize = if (lbl.isBlank()) 0f else fit(lbl, 4.2f * u, 58 * u, false)
        val lw = if (lbl.isBlank()) 0f else measure(lbl, lsize, false)
        val pw = max(vw, lw) + 12 * u
        val ph = size * 1.05f + (if (lbl.isBlank()) 0f else lsize * 2.2f) + 9 * u
        panel(c, cx - pw / 2, cy - ph / 2, cx + pw / 2, cy + ph / 2, u, a)
        val baseline = cy - ph / 2 + 4.5f * u + size * 0.86f
        label(c, counterText(lt, g, range, final), cx, baseline, size, withAlpha(fg, a), Paint.Align.CENTER, bold = true)
        val k = easeOutCubic((lt - 250) / 500f)
        rect.set(cx - vw / 2 * k, baseline + 1.6f * u, cx + vw / 2 * k, baseline + 2.6f * u)
        fill.color = withAlpha(acc, a)
        c.drawRoundRect(rect, u, u, fill)
        if (lbl.isNotBlank()) label(c, lbl, cx, baseline + 3.2f * u + lsize * 1.2f, lsize, withAlpha(fg, 0.7f * a), Paint.Align.CENTER)
    }

    private fun counterText(lt: Long, g: Graphic, range: String?, final: String): String =
        if (range != null) final
        else GraphicDetector.format(countUp(lt, 0.0, g.value, dur = 850).let { if (g.value % 1.0 == 0.0) kotlin.math.round(it) else it }, g.prefix, g.suffix)

    /** No card: a huge number straight on the video with a label pill underneath. */
    private fun bigNumber(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val range = g.fromValue?.let { GraphicDetector.format(it, g.prefix) + "–" }
        val final = (range ?: "") + GraphicDetector.format(g.value, g.prefix, g.suffix)
        val size = fit(final, 26 * u, 84 * u, true)
        val vw = measure(final, size, true)
        val baseline = cy + size * 0.3f
        record(cx - vw / 2 - 2 * u, baseline - size * 0.85f, cx + vw / 2 + 2 * u, baseline + 2 * u)
        label(c, counterText(lt, g, range, final), cx, baseline, size, withAlpha(Color.WHITE, a), Paint.Align.CENTER, bold = true, shadow = true)
        if (g.label.isNotBlank()) {
            val ls = fit(g.label, 4.6f * u, 70 * u, true)
            val lw = measure(g.label, ls, true)
            val k = easeOutCubic((lt - 220) / 380f)
            val top = baseline + 3 * u
            rect.set(cx - lw / 2 - 3 * u, top, cx + lw / 2 + 3 * u, top + ls + 3 * u)
            record(rect.left, rect.top, rect.right, rect.bottom)
            c.save()
            c.scale(k, 1f, cx, top)
            fill.color = withAlpha(if (acc == Color.WHITE) 0xFFE0301E.toInt() else acc, a)
            c.drawRoundRect(rect, 2 * u, 2 * u, fill)
            c.restore()
            label(c, g.label, cx, top + ls + 0.9f * u, ls, withAlpha(contrastOn(if (acc == Color.WHITE) 0xFFE0301E.toInt() else acc), a * k), Paint.Align.CENTER, bold = true)
        }
    }

    /** Slot-machine digits rolling into place. */
    private fun ticker(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val range = g.fromValue?.let { GraphicDetector.format(it, g.prefix) + "–" }
        val final = (range ?: "") + GraphicDetector.format(g.value, g.prefix, g.suffix)
        val size = fit(final, 15 * u, 60 * u, true)
        val vw = measure(final, size, true)
        val lbl = g.label
        val ls = if (lbl.isBlank()) 0f else fit(lbl, 3.8f * u, 60 * u, false)
        val pw = max(vw, if (lbl.isBlank()) 0f else measure(lbl, ls, false)) + 12 * u
        val ph = size * 1.15f + (if (lbl.isBlank()) 0f else ls * 2f) + 8 * u
        val top = cy - ph / 2
        panel(c, cx - pw / 2, top, cx + pw / 2, top + ph, u, a, radius = 7f)
        if (lbl.isNotBlank()) label(c, lbl, cx, top + 4 * u + ls, ls, withAlpha(fg, 0.7f * a), Paint.Align.CENTER)
        val rowTop = top + 4 * u + (if (lbl.isBlank()) 0f else ls * 2f)
        val baseline = rowTop + size * 0.92f
        // Clip to the digit row so rolling digits slide in from below.
        c.save()
        c.clipRect(cx - pw / 2, rowTop - u, cx + pw / 2, rowTop + size * 1.12f)
        measure(final, size, true)
        text.textAlign = Paint.Align.LEFT
        var x = cx - vw / 2
        final.forEachIndexed { i, ch ->
            val cw = text.measureText(ch.toString())
            if (ch.isDigit()) {
                val d = ch - '0'
                val k = easeOutCubic((lt - 120 - i * 80) / 800f)
                val rolled = (10 + d) * k
                val cur = rolled.toInt()
                val frac = rolled - cur
                val step = size * 1.05f
                for (j in 0..1) {
                    val digit = (cur + j) % 10
                    val y = baseline - frac * step + j * step
                    label(c, digit.toString(), x, y, size, withAlpha(acc, a), Paint.Align.LEFT, bold = true)
                }
            } else {
                label(c, ch.toString(), x, baseline, size, withAlpha(fg, a), Paint.Align.LEFT, bold = true)
            }
            measure(final, size, true)
            x += cw
        }
        c.restore()
    }

    // ------------------------------------------------------------------ PERCENT

    private fun percent(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val hasLabel = g.label.isNotBlank()
        val pw = 46 * u
        val ph = if (hasLabel) 52 * u else 46 * u
        val top = cy - ph / 2
        panel(c, cx - pw / 2, top, cx + pw / 2, top + ph, u, a)
        val rr = 15 * u
        val rcy = top + 6 * u + rr
        rect.set(cx - rr, rcy - rr, cx + rr, rcy + rr)
        line.shader = null
        line.strokeWidth = 3.4f * u
        line.color = withAlpha(fg, 0.14f * a)
        c.drawArc(rect, 0f, 360f, false, line)
        val k = easeOutCubic((lt - 150) / 1000f)
        line.color = withAlpha(acc, a)
        c.drawArc(rect, -90f, 360f * (g.value / 100.0).toFloat().coerceIn(0f, 1f) * k, false, line)
        val shown = GraphicDetector.format(kotlin.math.round(g.value * k), "", "%")
        label(c, shown, cx, rcy + 3.2f * u, fit(shown, 9 * u, rr * 1.5f, true), withAlpha(fg, a), Paint.Align.CENTER, bold = true)
        if (hasLabel) label(c, g.label, cx, top + ph - 4.5f * u, fit(g.label, 3.6f * u, pw - 8 * u, false), withAlpha(fg, 0.7f * a), Paint.Align.CENTER)
    }

    private fun percentBar(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val pw = 68 * u
        val ph = 24 * u
        val l = cx - pw / 2
        val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a)
        val pad = 5 * u
        val k = easeOutCubic((lt - 150) / 1000f)
        val p = (g.value / 100.0).toFloat().coerceIn(0f, 1f)
        val shown = GraphicDetector.format(kotlin.math.round(g.value * k), "", "%")
        label(c, g.label.ifBlank { "PROGRESS" }, l + pad, t + pad + 3.6f * u, fit(g.label.ifBlank { "PROGRESS" }, 3.6f * u, pw * 0.6f, false), withAlpha(fg, 0.7f * a))
        label(c, shown, l + pw - pad, t + pad + 6.5f * u, 8.5f * u, withAlpha(fg, a), Paint.Align.RIGHT, bold = true)
        val barT = t + ph - pad - 4.5f * u
        rect.set(l + pad, barT, l + pw - pad, barT + 4.5f * u)
        fill.color = withAlpha(fg, 0.14f * a)
        c.drawRoundRect(rect, 2.25f * u, 2.25f * u, fill)
        rect.right = rect.left + (rect.width()) * p * k
        fill.color = withAlpha(acc, a)
        if (rect.width() > 0.5f) c.drawRoundRect(rect, 2.25f * u, 2.25f * u, fill)
    }

    private fun gauge(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val pw = 52 * u
        val ph = 40 * u
        val top = cy - ph / 2
        panel(c, cx - pw / 2, top, cx + pw / 2, top + ph, u, a)
        val rr = 18 * u
        val gcy = top + 7 * u + rr
        rect.set(cx - rr, gcy - rr, cx + rr, gcy + rr)
        line.shader = null
        line.strokeWidth = 4f * u
        line.color = withAlpha(fg, 0.14f * a)
        c.drawArc(rect, 180f, 180f, false, line)
        val k = easeOutCubic((lt - 150) / 1100f)
        val p = (g.value / 100.0).toFloat().coerceIn(0f, 1f) * k
        line.color = withAlpha(acc, a)
        c.drawArc(rect, 180f, 180f * p, false, line)
        // Needle
        val ang = Math.toRadians(180.0 + 180.0 * p)
        line.strokeWidth = 1.1f * u
        line.color = withAlpha(fg, a)
        c.drawLine(cx, gcy, cx + (rr * 0.78f * cos(ang)).toFloat(), gcy + (rr * 0.78f * sin(ang)).toFloat(), line)
        fill.color = withAlpha(fg, a)
        c.drawCircle(cx, gcy, 1.8f * u, fill)
        val shown = GraphicDetector.format(kotlin.math.round(g.value * k), "", "%")
        label(c, shown, cx, gcy + 8.5f * u, 7.5f * u, withAlpha(fg, a), Paint.Align.CENTER, bold = true)
        if (g.label.isNotBlank()) label(c, g.label, cx, top + ph - 2.5f * u, fit(g.label, 3.2f * u, pw - 8 * u, false), withAlpha(fg, 0.7f * a), Paint.Align.CENTER)
    }

    // ------------------------------------------------------------------ STEP

    private fun step(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val num = g.value.toInt().toString().padStart(2, '0')
        val lbl = g.label.ifBlank { "STEP ${g.value.toInt()}" }
        val lsize = fit(lbl, 5 * u, 50 * u, true)
        val lw = measure(lbl, lsize, true)
        val box = 15 * u
        val pw = box + lw + 12 * u
        val ph = box + 5 * u
        val slide = (1f - easeOutCubic(lt / 320f)) * -10 * u
        val l = cx - pw / 2 + slide
        val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a)
        rect.set(l + 2.5f * u, t + 2.5f * u, l + 2.5f * u + box, t + 2.5f * u + box)
        fill.color = withAlpha(acc, a)
        c.drawRoundRect(rect, 3.4f * u, 3.4f * u, fill)
        label(c, num, rect.centerX(), rect.centerY() + 3f * u, 8 * u, withAlpha(onAcc, a), Paint.Align.CENTER, bold = true)
        val tk = clamp01((lt - 120) / 220f)
        label(c, lbl, rect.right + 4 * u, cy + lsize * 0.36f, lsize, withAlpha(fg, a * tk), bold = true)
    }

    /** Huge numeral straight on the video with the step name under it. */
    private fun numeral(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val num = g.value.toInt().toString().padStart(2, '0')
        val lbl = g.label.ifBlank { "STEP ${g.value.toInt()}" }
        val ns = 30 * u
        val nw = measure(num, ns, true)
        val k = easeOutCubic(lt / 380f)
        val base = cy + ns * 0.2f
        val numColor = if (acc == Color.WHITE || acc == 0xFF111114.toInt()) 0xFFE0301E.toInt() else acc
        c.save()
        c.translate(0f, (1f - k) * 6 * u)
        label(c, num, cx, base, ns, withAlpha(numColor, a), Paint.Align.CENTER, bold = true, shadow = true)
        c.restore()
        val ls = fit(lbl, 5.5f * u, 80 * u, true)
        val lw = measure(lbl, ls, true)
        val tk = clamp01((lt - 160) / 260f)
        label(c, lbl, cx, base + ls * 1.5f, ls, withAlpha(Color.WHITE, a * tk), Paint.Align.CENTER, bold = true, shadow = true)
        record(cx - max(nw, lw) / 2 - 2 * u, base - ns * 0.8f, cx + max(nw, lw) / 2 + 2 * u, base + ls * 1.9f)
    }

    /** A checkbox that ticks itself, then the step name. */
    private fun checklist(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val lbl = g.label.ifBlank { "STEP ${g.value.toInt()}" }
        val ls = fit(lbl, 5 * u, 54 * u, true)
        val lw = measure(lbl, ls, true)
        val box = 9 * u
        val pw = box + lw + 13 * u
        val ph = box + 7 * u
        val l = cx - pw / 2
        val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a, radius = 4f)
        val bx = l + 3.5f * u
        val by = cy - box / 2
        rect.set(bx, by, bx + box, by + box)
        val k = easeOutCubic((lt - 200) / 260f)
        fill.color = withAlpha(acc, a * k)
        c.drawRoundRect(rect, 2 * u, 2 * u, fill)
        border.strokeWidth = 0.6f * u
        border.color = withAlpha(fg, 0.5f * a * (1f - k))
        c.drawRoundRect(rect, 2 * u, 2 * u, border)
        val ck = easeOutCubic((lt - 380) / 300f)
        if (ck > 0f) {
            path.reset()
            path.moveTo(bx + box * 0.24f, by + box * 0.52f)
            path.lineTo(bx + box * 0.43f, by + box * 0.7f)
            path.lineTo(bx + box * 0.78f, by + box * 0.32f)
            val pm = PathMeasure(path, false)
            partial.reset()
            pm.getSegment(0f, pm.length * ck, partial, true)
            line.shader = null
            line.strokeWidth = 1.2f * u
            line.color = withAlpha(onAcc, a)
            c.drawPath(partial, line)
        }
        label(c, lbl, rect.right + 3.5f * u, cy + ls * 0.36f, ls, withAlpha(fg, a * clamp01((lt - 120) / 240f)), bold = true)
    }

    // ------------------------------------------------------------------ TEXT

    /** Free text: bold with a shadow, on a card, or outlined like a caption. Supports line breaks. */
    private fun freeText(c: Canvas, cx: Float, cy: Float, u: Float, g: Graphic, a: Float, design: Int) {
        val lines = g.label.ifBlank { "Text" }.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("Text") }
        val longest = lines.maxBy { measure(it, 9 * u, true) }
        val size = fit(longest, 12.5f * u, 86 * u, true)
        val lh = size * 1.18f
        val widths = lines.map { measure(it, size, true) }
        val maxW = widths.max()
        val totalH = lh * lines.size
        val top = cy - totalH / 2
        val padX = 4 * u
        val padY = 2 * u
        when (design) {
            1 -> panel(c, cx - maxW / 2 - padX, top - padY, cx + maxW / 2 + padX, top + totalH + padY, u, a, radius = 4f)
            else -> record(cx - maxW / 2 - padX, top - padY, cx + maxW / 2 + padX, top + totalH + padY)
        }
        lines.forEachIndexed { i, s ->
            val base = top + lh * i + size * 0.92f
            when (design) {
                1 -> label(c, s, cx, base, size, withAlpha(fg, a), Paint.Align.CENTER, bold = true)
                2 -> {
                    text.typeface = fonts.hook; text.textSize = size; text.letterSpacing = -0.02f; text.textAlign = Paint.Align.CENTER
                    text.style = Paint.Style.STROKE; text.strokeWidth = size * 0.16f; text.strokeJoin = Paint.Join.ROUND
                    text.color = withAlpha(Color.BLACK, a)
                    c.drawText(s, cx, base, text)
                    text.style = Paint.Style.FILL
                    text.color = withAlpha(Color.WHITE, a)
                    c.drawText(s, cx, base, text)
                }
                else -> label(c, s, cx, base, size, withAlpha(Color.WHITE, a), Paint.Align.CENTER, bold = true, shadow = true)
            }
        }
    }

    // ------------------------------------------------------------------ CALLOUT

    private fun callout(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val s = g.label.ifBlank { "IMPORTANT" }
        val size = fit(s, 7.5f * u, 66 * u, true)
        val tw = measure(s, size, true)
        val pulse = 1f + 0.035f * sin(lt / 90.0).toFloat() * (1f - clamp01(lt / 900f))
        val bg = if (acc == Color.WHITE || acc == 0xFF111114.toInt()) 0xFFE0301E.toInt() else acc
        c.save()
        c.rotate(-3f, cx, cy)
        c.scale(pulse, pulse, cx, cy)
        rect.set(cx - tw / 2 - 5 * u, cy - size * 0.75f, cx + tw / 2 + 5 * u, cy + size * 0.6f)
        record(rect.left, rect.top, rect.right, rect.bottom)
        fill.color = withAlpha(bg, a)
        fill.setShadowLayer(3 * u, 0f, u, withAlpha(Color.BLACK, 0.5f * a))
        c.drawRoundRect(rect, 3 * u, 3 * u, fill)
        fill.clearShadowLayer()
        label(c, s, cx, cy + size * 0.28f, size, withAlpha(contrastOn(bg), a), Paint.Align.CENTER, bold = true)
        c.restore()
    }

    /** Marker-pen sweep behind bold text. */
    private fun highlight(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val s = g.label.ifBlank { "IMPORTANT" }
        val size = fit(s, 9f * u, 80 * u, true)
        val tw = measure(s, size, true)
        val bg = if (acc == Color.WHITE || acc == 0xFF111114.toInt()) 0xFFFFD23F.toInt() else acc
        val k = easeOutCubic((lt - 60) / 420f)
        val l = cx - tw / 2 - 3 * u
        val r = cx + tw / 2 + 3 * u
        record(l, cy - size * 0.8f, r, cy + size * 0.5f)
        c.save()
        c.skew(-0.12f, 0f)
        c.translate(cy * 0.12f, 0f)
        rect.set(l, cy - size * 0.55f, l + (r - l) * k, cy + size * 0.35f)
        fill.color = withAlpha(bg, 0.95f * a)
        c.drawRect(rect, fill)
        c.restore()
        label(c, s, cx, cy + size * 0.22f, size, withAlpha(contrastOn(bg), a), Paint.Align.CENTER, bold = true)
    }

    /** Speech bubble with a tail. */
    private fun bubble(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val s = g.label.ifBlank { "IMPORTANT" }
        val size = fit(s, 7f * u, 64 * u, true)
        val tw = measure(s, size, true)
        val l = cx - tw / 2 - 6 * u
        val r = cx + tw / 2 + 6 * u
        val t = cy - size * 0.9f
        val b = cy + size * 0.75f
        panel(c, l, t, r, b, u, a, radius = 9f)
        // Tail
        path.reset()
        path.moveTo(l + (r - l) * 0.24f, b - 0.4f * u)
        path.lineTo(l + (r - l) * 0.18f, b + 5 * u)
        path.lineTo(l + (r - l) * 0.36f, b - 0.4f * u)
        path.close()
        card.color = withAlpha(panelColor, a)
        c.drawPath(path, card)
        record(l, t, r, b + 5 * u)
        val k = clamp01((lt - 100) / 220f)
        label(c, s, cx, cy + size * 0.26f, size, withAlpha(fg, a * k), Paint.Align.CENTER, bold = true)
    }
}
