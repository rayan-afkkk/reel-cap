package com.reelcap.app.caption

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.reelcap.app.caption.CaptionRenderer.Companion.clamp01
import com.reelcap.app.caption.CaptionRenderer.Companion.easeOutCubic
import com.reelcap.app.caption.CaptionRenderer.Companion.withAlpha
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.PopupDesign
import com.reelcap.app.data.PopupLayer
import com.reelcap.app.data.PopupLayout
import kotlin.math.max
import kotlin.math.sin

/** Draws a [PopupDesign] that came over the air. Not thread-safe (one per [GraphicRenderer]). */
class LivePopupRenderer(private val fonts: CaptionFonts) {
    /** The video's own colours, which a design can use by name. */
    class Colors(val accent: Int, val onAccent: Int, val card: Int, val ink: Int, val mark: Int, val onMark: Int)

    private val shape = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val rect = RectF()
    private val hex = HashMap<String, Int>()

    private data class Key(val d: PopupDesign, val label: String, val prefix: String, val suffix: String, val value: Double, val from: Double?)
    private val layouts = object : LinkedHashMap<Key, PopupLayout>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, PopupLayout>?) = size > 24
    }

    private fun face(font: String, s: String): Typeface = when {
        Transliterator.hasArabicScript(s) -> fonts.urdu
        Transliterator.hasDevanagari(s) -> fonts.devanagari
        font == "medium" -> fonts.label
        font == "light" -> fonts.body
        font == "tall" -> fonts.display
        else -> fonts.hook
    }

    // Measured at 100 px and scaled, so the layout doesn't depend on the frame's size.
    private fun layout(d: PopupDesign, g: Graphic): PopupLayout = layouts.getOrPut(Key(d, g.label, g.prefix, g.suffix, g.value, g.fromValue)) {
        PopupLayout.of(d, g) { s, font, size ->
            text.typeface = face(font, s); text.textSize = 100f
            text.measureText(s) * size / 100f
        }
    }

    private fun color(name: String, c: Colors): Int = when (name.trim().lowercase()) {
        "accent" -> c.accent
        "onaccent" -> c.onAccent
        "card" -> c.card
        "ink" -> c.ink
        "mark" -> c.mark
        "onmark" -> c.onMark
        else -> hex.getOrPut(name) {
            val h = name.trim().removePrefix("#")
            val v = h.toLongOrNull(16)
            when {
                v == null -> Color.WHITE
                h.length == 6 -> (0xFF000000L or v).toInt()
                h.length == 8 -> v.toInt()
                else -> Color.WHITE
            }
        }
    }

    /** [u] is a hundredth of the frame's width on this canvas; [record] is told the card's edges. */
    fun draw(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, d: PopupDesign, a: Float, blur: BlurMaskFilter?, colors: Colors, record: (Float, Float, Float, Float) -> Unit) {
        val lay = layout(d, g)
        val w = lay.width * u; val h = lay.height * u
        record(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
        val k = easeOutCubic(clamp01(lt / max(1f, d.enterMs.toFloat())))
        c.save()
        c.translate(cx, cy)
        when (d.enter) {
            "rise" -> c.translate(0f, (1f - k) * 8f * u)
            "drop" -> c.translate(0f, (k - 1f) * 8f * u)
            "left" -> c.translate((k - 1f) * 22f * u, 0f)
            "right" -> c.translate((1f - k) * 22f * u, 0f)
            "pop" -> (0.72f + 0.28f * k).let { c.scale(it, it) }
        }
        shape.maskFilter = blur; text.maskFilter = blur; icon.maskFilter = blur
        d.layers.forEachIndexed { li, l ->
            for (i in if (l.each) lay.items.indices else 0..0) layer(c, u, lt, g, d, lay, l, li, i, a, colors)
        }
        shape.maskFilter = null; text.maskFilter = null; icon.maskFilter = null
        c.restore()
    }

    private fun layer(c: Canvas, u: Float, lt: Long, g: Graphic, d: PopupDesign, lay: PopupLayout, l: PopupLayer, li: Int, i: Int, a: Float, colors: Colors) {
        val still = l.anim == "none"
        val raw = if (still) 1f else clamp01((lt - l.delay - i * STAGGER_MS) / l.ms.toFloat())
        if (raw <= 0f) return
        val k = easeOutCubic(raw)
        // Everything but typing and counting also fades in as it moves.
        val alpha = a * l.alpha * if (still || l.anim == "type" || l.anim == "count" || l.anim == "grow") 1f else k
        if (alpha <= 0.01f) return
        val fitted = lay.texts[li to i]
        val round = l.kind == "circle" || l.kind == "ring" || l.kind == "icon"
        val lw = when {
            l.kind == "text" -> fitted?.lines?.maxOf { line -> text.typeface = face(l.font, line); text.textSize = 100f; text.measureText(line) * fitted.size / 100f } ?: return
            l.w > 0f -> l.w
            round -> lay.height * 0.6f
            else -> lay.width
        }
        val lineH = (fitted?.size ?: 0f) * PopupLayout.LINE
        val lh = when {
            l.kind == "text" -> lineH * fitted!!.lines.size
            round -> lw
            l.h > 0f -> l.h
            else -> lay.height
        }
        val x = lay.x(l, lw) * u
        val y = lay.y(l, lh, i, d.row) * u
        c.save()
        c.translate(x, y)
        when (l.anim) {
            "rise" -> c.translate(0f, (1f - k) * 5f * u)
            "drop" -> c.translate(0f, (k - 1f) * 5f * u)
            "left" -> c.translate((k - 1f) * 10f * u, 0f)
            "right" -> c.translate((1f - k) * 10f * u, 0f)
            "pop" -> (0.5f + 0.5f * k).let { c.scale(it, it) }
        }
        val t = lt / 1000f
        when (l.loop) {
            "pulse" -> (1f + 0.05f * sin(t * 5f)).let { c.scale(it, it) }
            "bob" -> c.translate(0f, sin(t * 3f) * 0.8f * u)
            "spin" -> c.rotate(t * 90f)
        }
        if (l.tilt != 0f) c.rotate(l.tilt)
        val col = color(l.color, colors)
        val paint = when (l.kind) { "text" -> text; "icon" -> icon; else -> shape }
        paint.color = withAlpha(col, alpha)
        l.colorTo?.let { to ->
            paint.shader = LinearGradient(-lw * u / 2, 0f, lw * u / 2, 0f, withAlpha(col, alpha), withAlpha(color(to, colors), alpha), Shader.TileMode.CLAMP)
            paint.alpha = 255
        }
        if (l.shadow > 0f) paint.setShadowLayer(l.shadow * u, 0f, l.shadow * 0.3f * u, color(l.shadowColor, colors).let { withAlpha(it, alpha * Color.alpha(it) / 255f) })
        when (l.kind) {
            "text" -> {
                paint.textSize = fitted!!.size * u
                val full = if (l.anim == "count") PopupLayout.words(l, g, lay.items, i, k).let { listOf(it) } else fitted.lines
                var left = if (l.anim == "type") (full.sumOf { it.length } * raw).toInt().coerceAtLeast(1) else Int.MAX_VALUE
                full.forEachIndexed { n, line ->
                    if (left <= 0) return@forEachIndexed
                    val shown = line.take(left); left -= line.length
                    paint.typeface = face(l.font, line)
                    val by = (n - (full.size - 1) / 2f) * lineH * u + paint.textSize * 0.355f
                    // Typed words and lines from an edge keep their start in place.
                    val start = when { l.from == "right" -> lw * u / 2 - paint.measureText(line); l.from == "center" -> -paint.measureText(line) / 2; else -> -lw * u / 2 }
                    paint.textAlign = Paint.Align.LEFT
                    c.drawText(shown, start, by, paint)
                }
            }
            "icon" -> {
                paint.strokeWidth = (if (l.stroke > 0f) l.stroke else lw * 0.09f) * u
                TopicIcons.draw(c, l.icon.ifBlank { g.suffix.ifBlank { "lightbulb" } }, 0f, 0f, lw * u, paint)
            }
            "circle", "ring" -> {
                val ring = l.kind == "ring" || l.stroke > 0f
                val sw = (if (l.stroke > 0f) l.stroke else lw * 0.1f) * u
                paint.style = if (ring) Paint.Style.STROKE else Paint.Style.FILL
                paint.strokeWidth = sw
                val r = lw * u / 2 - if (ring) sw / 2 else 0f
                val part = (if (l.meter) PopupLayout.share(g) else 1f) * if (l.anim == "grow") k else 1f
                if (ring && part < 0.999f) { rect.set(-r, -r, r, r); c.drawArc(rect, -90f, 360f * part, false, paint) } else c.drawCircle(0f, 0f, r, paint)
                paint.style = Paint.Style.FILL
            }
            else -> {
                val part = (if (l.meter) PopupLayout.share(g) else 1f) * if (l.anim == "grow") k else 1f
                val hw = lw * u / 2; val hh = lh * u / 2
                // Bars grow from their start; centred ones grow both ways.
                if (l.from == "center" && !l.meter) rect.set(-hw * part, -hh, hw * part, hh) else rect.set(-hw, -hh, -hw + 2 * hw * part, hh)
                paint.style = if (l.stroke > 0f) Paint.Style.STROKE else Paint.Style.FILL
                paint.strokeWidth = l.stroke * u
                val r = (l.radius * u).coerceAtMost(minOf(hw, hh))
                c.drawRoundRect(rect, r, r, paint)
                paint.style = Paint.Style.FILL
            }
        }
        paint.clearShadowLayer()
        paint.shader = null
        c.restore()
    }

    private companion object { const val STAGGER_MS = 220L }
}
