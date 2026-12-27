package com.reelcap.app.caption

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.reelcap.app.caption.CaptionRenderer.Companion.clamp01
import com.reelcap.app.caption.CaptionRenderer.Companion.contrastOn
import com.reelcap.app.caption.CaptionRenderer.Companion.easeOutCubic
import com.reelcap.app.caption.CaptionRenderer.Companion.lerp
import com.reelcap.app.caption.CaptionRenderer.Companion.withAlpha
import com.reelcap.app.data.CaptionFont
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.TitleKind
import com.reelcap.app.data.TitleMark
import com.reelcap.app.data.TitleRow
import kotlin.math.max
import kotlin.math.min

/**
 * Draws titles: a short stack of words, labels, tags and icons in the space above the speaker. Every
 * row fades and rises in within a few frames on the word it belongs to, and the whole stack leaves
 * at once when the next one starts, so the picture keeps up with the talking without moving the camera.
 * Rows are laid out once for the finished stack, so nothing shifts when a later row arrives.
 */
class TitleRenderer(private val fonts: CaptionFonts) {

    companion object {
        const val ENTER_MS = 150f
        const val STAMP_MS = 170f
        const val MARK_MS = 230f
        const val EXIT_MS = 120f
        private const val INK = 0xFF16130F.toInt()
        private const val DARK = 0xF0141519.toInt()
        private const val RED = 0xFFE8392F.toInt()
        private const val GREEN = 0xFF2FBF71.toInt()
        private const val STAR_OFF = 0xFFD5D6DA.toInt()
        private const val STAR_ON = 0xFFF5A623.toInt()
        /** Widest a title gets, in hundredths of the frame's width. */
        private const val WIDEST = 86f
        private const val NOTE_TEXT = 4.5f

        /** When each row and its mark come in, counted from the start of the title: row, mark, row, mark... */
        fun beats(rows: List<TitleRow>): List<Long> = rows.flatMap { listOf(it.atMs, it.markMs) }
    }

    /** One row where it ends up, sized in hundredths of the frame's width; [x], [y] is its centre, from the top centre of the stack. */
    private class Box(
        val row: TitleRow, val index: Int, val lines: List<String>, val size: Float, val w: Float, val h: Float,
        /** How wide its words are, for the lines drawn under or through them. */
        val textW: Float, val face: Typeface,
    ) {
        var x = 0f
        var y = 0f
        var gradient: LinearGradient? = null
        var gradientFor = 0
    }

    private class Stack(val boxes: List<Box>, val w: Float, val h: Float)

    private data class Key(val g: Graphic, val clean: Boolean)
    private val stacks = object : LinkedHashMap<Key, Stack>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Stack>?) = size > 24
    }

    // Laid out in small units and drawn much bigger: letter widths mustn't be rounded to whole units.
    private val textFlags = Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG
    private val text = Paint(textFlags).apply { textAlign = Paint.Align.CENTER; hinting = Paint.HINTING_OFF }
    private val edge = Paint(textFlags).apply {
        textAlign = Paint.Align.CENTER; hinting = Paint.HINTING_OFF; style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val path = Path()
    private val part = Path()
    private val measure = PathMeasure()

    /** How tall the finished stack is, in hundredths of the frame's width. */
    fun height(g: Graphic): Float = stack(g).h

    /**
     * Draws the title [lt] ms after it started. [top] is where the stack begins and [u] a hundredth of the frame's
     * width, in pixels; [fit] shrinks it. [out] fades it away. Returns the area of the finished stack.
     */
    fun draw(c: Canvas, cx: Float, top: Float, u: Float, fit: Float, lt: Long, g: Graphic, beats: List<Long>, accent: Int, out: Float): RectF {
        val s = stack(g)
        val k = u * fit
        val area = RectF(cx - s.w * k / 2, top, cx + s.w * k / 2, top + s.h * k)
        if (out <= 0.01f) return area
        val speed = g.animSpeed.coerceIn(0.25f, 4f)
        c.save()
        c.translate(cx, top)
        c.scale(k, k)
        for (b in s.boxes) {
            val since = lt - (beats.getOrNull(b.index * 2) ?: b.row.atMs)
            if (since < 0) continue
            val stamp = b.row.kind == TitleKind.STAMP
            val e = clamp01(since * speed / if (stamp) STAMP_MS else ENTER_MS)
            // The first frame already shows something, so a title never lags its word.
            val alpha = clamp01(0.25f + e * 1.1f) * out
            val eased = easeOutCubic(e)
            c.save()
            c.translate(b.x, b.y + if (stamp) 0f else (1f - eased) * 2.6f)
            when (b.row.kind) {
                TitleKind.STAMP -> { val z = 1.55f - 0.55f * eased; c.scale(z, z); c.rotate(-4f - 10f * (1f - eased)) }
                TitleKind.ICON -> { val z = lerp(0.72f, 1f, CaptionRenderer.springIn(since)); c.scale(z, z) }
                TitleKind.BIG, TitleKind.TO -> { val z = lerp(0.93f, 1f, eased); c.scale(z, z) }
                else -> Unit
            }
            row(c, b, g.design == 1, since, alpha, accent)
            c.restore()
            if (b.row.mark != TitleMark.NONE) {
                val m = lt - (beats.getOrNull(b.index * 2 + 1) ?: b.row.markMs)
                if (m >= 0) mark(c, b, clamp01(m * speed / MARK_MS), out, accent)
            }
        }
        c.restore()
        return area
    }

    // ------------------------------------------------------------------ layout

    private fun stack(g: Graphic): Stack = stacks.getOrPut(Key(g.copy(atMs = 0, durationMs = 0, x = 0f, y = 0f, scale = 1f, rotation = 0f), g.design == 1)) {
        val boxes = g.rows.mapIndexed { i, r -> box(r, i, g.design == 1) }
        // Rows next to each other share a line, until the frame is full.
        val lines = mutableListOf<MutableList<Box>>()
        for (b in boxes) {
            val last = lines.lastOrNull()
            if (b.row.beside && last != null && last.sumOf { (it.w + gap(it, b)).toDouble() } + b.w <= WIDEST) last += b else lines += mutableListOf(b)
        }
        var y = 0f
        var widest = 0f
        lines.forEachIndexed { i, l ->
            val tall = l.maxOf { it.h }
            if (i > 0) y += space(lines[i - 1], l)
            val total = l.sumOf { it.w.toDouble() }.toFloat() + l.zipWithNext { a, b -> gap(a, b) }.sum()
            var x = -total / 2
            l.forEachIndexed { j, b ->
                if (j > 0) x += gap(l[j - 1], b)
                b.x = x + b.w / 2
                b.y = y + tall / 2
                x += b.w
            }
            widest = max(widest, total)
            y += tall
        }
        Stack(boxes, widest, y)
    }

    private fun gap(a: Box, b: Box): Float = when {
        a.row.kind == TitleKind.ICON && b.row.kind == TitleKind.ICON -> 5.5f
        a.row.kind.display && b.row.kind.display -> 2.6f
        else -> 2f
    }

    /** Capitals carry their own air, plates need a little more. */
    private fun space(above: List<Box>, below: List<Box>): Float =
        if (above.all { it.row.kind.display && it.row.kind != TitleKind.STAMP } && below.all { it.row.kind.display && it.row.kind != TitleKind.STAMP }) 1.7f else 2.3f

    private fun sizeOf(kind: TitleKind, clean: Boolean): Float = when (kind) {
        TitleKind.BIG, TitleKind.TO -> 10.4f
        TitleKind.LINE -> 8.6f
        TitleKind.SMALL -> 5.9f
        TitleKind.STAMP -> 8.8f
        TitleKind.CHIP -> 3.5f
        TitleKind.CARD -> 4.8f
        TitleKind.ICON -> 4.8f
        else -> 4.4f
    } * if (clean && kind.display) 0.82f else 1f

    private fun face(kind: TitleKind, words: String, clean: Boolean): Typeface = when {
        kind.display || kind == TitleKind.ICON || kind == TitleKind.STARS -> if (clean) fonts.forText(CaptionFont.GEIST_BLACK, words) else fonts.forText(CaptionFont.ANTON, words)
        kind == TitleKind.CHIP || kind == TitleKind.CARD || kind == TitleKind.DOTS -> fonts.forText(CaptionFont.GEIST, words).let { if (it === fonts.label) fonts.watermark else it }
        else -> fonts.forText(CaptionFont.GEIST, words)
    }

    private fun shown(r: TitleRow, clean: Boolean): String {
        val t = r.text.trim()
        return if (r.kind.display && !clean || r.kind == TitleKind.CHIP || r.kind == TitleKind.ICON) t.uppercase() else t
    }

    private fun width(s: String): Float = text.measureText(s)

    private fun use(face: Typeface, size: Float, spacing: Float = 0f) {
        text.typeface = face; text.textSize = size; text.letterSpacing = spacing
        edge.typeface = face; edge.textSize = size; edge.letterSpacing = spacing
    }

    private fun spacing(kind: TitleKind, clean: Boolean) = when { kind == TitleKind.CHIP -> 0.03f; clean && kind.display -> -0.03f; kind == TitleKind.SMALL -> 0.02f; kind.display -> 0.008f; else -> 0f }

    private fun box(r: TitleRow, i: Int, clean: Boolean): Box {
        val words = shown(r, clean)
        val f = face(r.kind, words, clean)
        var size = sizeOf(r.kind, clean)
        use(f, size, spacing(r.kind, clean))
        var lines = listOf(words)
        var w = width(words)
        val room = WIDEST - when (r.kind) { TitleKind.STAMP -> 8f; TitleKind.TO -> 12f; TitleKind.PILL, TitleKind.NO, TitleKind.YES, TitleKind.CARD, TitleKind.CHIP -> 12f; else -> 0f }
        if (r.kind.display && w > room) {
            // A little too long gets smaller; much too long goes on two lines.
            val less = room / w
            if (less >= 0.74f || ' ' !in words) size *= less
            else {
                val parts = words.split(' ')
                val cut = (1 until parts.size).minBy { k -> kotlin.math.abs(width(parts.take(k).joinToString(" ")) - width(parts.drop(k).joinToString(" "))) }
                lines = listOf(parts.take(cut).joinToString(" "), parts.drop(cut).joinToString(" "))
                val longest = lines.maxOf { width(it) }
                if (longest > room) size *= room / longest
            }
            text.textSize = size
            w = lines.maxOf { width(it) }
        } else if (!r.kind.display && r.kind != TitleKind.NOTE && w > room) {
            size *= room / w
            text.textSize = size
            w = width(words)
        }
        val cap = size * capOf(f)
        val (bw, bh) = when (r.kind) {
            TitleKind.LINE, TitleKind.BIG, TitleKind.SMALL -> w to cap * lines.size + size * 0.28f * (lines.size - 1)
            TitleKind.TO -> w + size * 1.05f to cap * lines.size + size * 0.28f * (lines.size - 1)
            TitleKind.STAMP -> w + size * 0.72f to cap + size * 0.62f
            TitleKind.CHIP -> w + size * 1.25f to size * 1.75f
            TitleKind.PILL -> w + (if (r.icon.isEmpty()) 0f else size * 1.55f) + size * 1.5f to size * 2.05f
            TitleKind.NO, TitleKind.YES -> w + size * 1.45f + size * 1.4f to size * 2.05f
            TitleKind.CARD -> w + (if (r.icon.isEmpty()) 0f else size * 1.75f) + size * 1.6f to size * 2.3f
            TitleKind.ICON -> if (words.isEmpty()) ICON_ALONE to ICON_ALONE else max(ICON, w) to ICON + 1.6f + cap
            TitleKind.STARS -> 43f to 9.4f
            TitleKind.BAR -> 46f to 1.5f
            TitleKind.DOTS -> { val n = dots(r.text).second; n * 6.2f + (n - 1) * 2.2f to 6.2f }
            TitleKind.NOTE -> 74f to if (noteLines(words, f).size > 1) 20.4f else 15f
        }
        return Box(r, i, lines, size, bw, bh, w, f)
    }

    private val caps = HashMap<Typeface, Float>()
    /** How tall capitals are in this face, for one unit of text size. */
    private fun capOf(f: Typeface): Float = caps.getOrPut(f) {
        val r = android.graphics.Rect()
        val p = Paint().apply { typeface = f; textSize = 200f }
        p.getTextBounds("H", 0, 1, r)
        if (r.height() > 0) r.height() / 200f else 0.72f
    }

    private fun dots(s: String): Pair<Int, Int> {
        val p = s.split('/')
        val n = (p.getOrNull(1)?.trim()?.toIntOrNull() ?: p[0].trim().toIntOrNull() ?: 3).coerceIn(1, 7)
        return (if (p.size > 1) p[0].trim().toIntOrNull() ?: 0 else 0) to n
    }

    // ------------------------------------------------------------------ rows

    private fun row(c: Canvas, b: Box, clean: Boolean, since: Long, a: Float, accent: Int) {
        val r = b.row
        use(b.face, b.size, spacing(r.kind, clean))
        when (r.kind) {
            TitleKind.LINE, TitleKind.SMALL -> words(c, b, 0f, Color.WHITE, a, clean)
            TitleKind.BIG -> words(c, b, 0f, accent, a, clean)
            TitleKind.TO -> {
                val tip = -b.w / 2 + b.size * 0.72f
                arrow(c, -b.w / 2 + b.size * 0.08f, tip, b.size, a, accent)
                words(c, b, (b.w - b.textW) / 2, accent, a, clean)
            }
            TitleKind.STAMP -> stamp(c, b, a, accent)
            TitleKind.CHIP -> {
                plate(c, b.w, b.h, b.size * 0.42f, accent, a, edge = 0.34f)
                text.color = withAlpha(contrastOn(accent), a)
                center(c, b.lines[0], 0f, 0f)
            }
            TitleKind.PILL, TitleKind.NO, TitleKind.YES -> pill(c, b, a, accent)
            TitleKind.CARD -> card(c, b, a)
            TitleKind.ICON -> icon(c, b, a, accent, clean)
            TitleKind.STARS -> stars(c, b, a, since)
            TitleKind.BAR -> bar(c, b, a, accent, since)
            TitleKind.DOTS -> dotRow(c, b, a, accent, since)
            TitleKind.NOTE -> note(c, b, a, accent)
        }
    }

    private fun center(c: Canvas, s: String, x: Float, y: Float) = c.drawText(s, x, y + text.textSize * capOf(text.typeface) / 2, text)

    /** Tall capitals with a dark edge and a hard drop shadow, so they read on any picture. */
    private fun words(c: Canvas, b: Box, x: Float, color: Int, a: Float, clean: Boolean) {
        val size = b.size
        val cap = size * capOf(b.face)
        val step = cap + size * 0.28f
        var y = -b.h / 2 + cap
        val shader = b.gradient?.takeIf { b.gradientFor == color } ?: LinearGradient(
            0f, -b.h / 2, 0f, b.h / 2, color or OPAQUE, shade(color, if (color == Color.WHITE) 0.94f else 0.93f), Shader.TileMode.CLAMP,
        ).also { b.gradient = it; b.gradientFor = color }
        for (l in b.lines) {
            if (clean) {
                text.color = withAlpha(color, a)
                text.setShadowLayer(size * 0.16f, 0f, size * 0.05f, withAlpha(Color.BLACK, 0.6f * a))
                c.drawText(l, x, y, text)
                text.clearShadowLayer()
            } else {
                edge.color = withAlpha(INK, a)
                edge.strokeWidth = size * if (b.row.kind == TitleKind.SMALL) 0.14f else 0.12f
                edge.setShadowLayer(size * 0.14f, 0f, size * 0.07f, withAlpha(Color.BLACK, 0.4f * a))
                c.drawText(l, x, y + size * 0.05f, edge)
                edge.clearShadowLayer()
                c.drawText(l, x, y, edge)
                text.color = Color.WHITE
                text.shader = shader
                text.alpha = (255 * a).toInt()
                c.drawText(l, x, y, text)
                text.shader = null
            }
            y += step
        }
    }

    private fun shade(c: Int, k: Float): Int = Color.rgb((Color.red(c) * k).toInt(), (Color.green(c) * k).toInt(), (Color.blue(c) * k).toInt())

    /** A plate with a thin hard edge under it, as if it were cut out. */
    private fun plate(c: Canvas, w: Float, h: Float, r: Float, color: Int, a: Float, edge: Float = 0f, soft: Boolean = false) {
        if (edge > 0f) {
            rect.set(-w / 2 - edge * 0.5f, -h / 2 - edge * 0.5f, w / 2 + edge * 0.5f, h / 2 + edge * 1.7f)
            fill.color = withAlpha(INK, a)
            c.drawRoundRect(rect, r + edge * 0.5f, r + edge * 0.5f, fill)
        }
        rect.set(-w / 2, -h / 2, w / 2, h / 2)
        fill.color = withAlpha(color, a)
        if (soft) fill.setShadowLayer(2.4f, 0f, 0.8f, withAlpha(Color.BLACK, 0.4f * a))
        c.drawRoundRect(rect, r, r, fill)
        fill.clearShadowLayer()
    }

    private fun stamp(c: Canvas, b: Box, a: Float, accent: Int) {
        plate(c, b.w, b.h, b.size * 0.16f, accent, a, edge = 0.62f)
        text.color = withAlpha(contrastOn(accent), a)
        center(c, b.lines[0], 0f, 0f)
    }

    private fun arrow(c: Canvas, from: Float, to: Float, size: Float, a: Float, color: Int) {
        val head = size * 0.2f
        path.reset()
        path.moveTo(from, 0f); path.lineTo(to, 0f)
        path.moveTo(to - head, -head); path.lineTo(to, 0f); path.lineTo(to - head, head)
        line.strokeWidth = size * 0.24f; line.color = withAlpha(INK, a); c.drawPath(path, line)
        line.strokeWidth = size * 0.1f; line.color = withAlpha(color, a); c.drawPath(path, line)
    }

    private fun pill(c: Canvas, b: Box, a: Float, accent: Int) {
        plate(c, b.w, b.h, b.size * 0.5f, DARK, a, soft = true)
        // A hair of light around it, so it doesn't sink into dark clothes.
        line.strokeWidth = 0.22f; line.color = withAlpha(0x30FFFFFF, a)
        c.drawRoundRect(rect, b.size * 0.5f, b.size * 0.5f, line)
        val s = b.size
        var x = -b.w / 2 + s * 0.75f
        val sign = when (b.row.kind) { TitleKind.NO -> RED; TitleKind.YES -> GREEN; else -> accent }
        line.color = withAlpha(sign, a)
        when {
            b.row.kind == TitleKind.NO -> {
                line.strokeWidth = s * 0.18f
                val m = x + s * 0.42f; val d = s * 0.32f
                c.drawLine(m - d, -d, m + d, d, line); c.drawLine(m + d, -d, m - d, d, line)
                x += s * 1.35f
            }
            b.row.kind == TitleKind.YES -> {
                line.strokeWidth = s * 0.18f
                val m = x + s * 0.42f
                path.reset(); path.moveTo(m - s * 0.38f, 0f); path.lineTo(m - s * 0.1f, s * 0.28f); path.lineTo(m + s * 0.4f, -s * 0.3f)
                c.drawPath(path, line)
                x += s * 1.35f
            }
            b.row.icon.isNotEmpty() -> {
                line.strokeWidth = s * 0.12f
                TopicIcons.draw(c, b.row.icon, x + s * 0.55f, 0f, s * 1.2f, line)
                x += s * 1.55f
            }
        }
        text.color = withAlpha(Color.WHITE, a)
        center(c, b.lines[0], x + b.textW / 2, 0f)
    }

    private fun card(c: Canvas, b: Box, a: Float) {
        plate(c, b.w, b.h, b.size * 0.55f, 0xFFFBFBFC.toInt(), a, soft = true)
        val s = b.size
        var x = -b.w / 2 + s * 0.8f
        if (b.row.icon.isNotEmpty()) {
            line.strokeWidth = s * 0.13f
            line.color = withAlpha(INK, a)
            TopicIcons.draw(c, b.row.icon, x + s * 0.62f, 0f, s * 1.35f, line)
            x += s * 1.75f
        }
        text.color = withAlpha(INK, a)
        center(c, b.lines[0], x + b.textW / 2, 0f)
    }

    private fun icon(c: Canvas, b: Box, a: Float, accent: Int, clean: Boolean) {
        val alone = b.lines[0].isEmpty()
        val side = if (alone) ICON_ALONE else ICON
        c.save()
        c.translate(0f, -b.h / 2 + side / 2)
        plate(c, side, side, side * 0.27f, 0xFFFBFBFC.toInt(), a, edge = 0.5f)
        line.strokeWidth = side * 0.062f
        line.color = withAlpha(INK, a)
        TopicIcons.draw(c, b.row.icon.ifEmpty { "sparkles" }, 0f, 0f, side * 0.6f, line)
        c.restore()
        if (alone) return
        val cap = b.size * capOf(b.face)
        val y = b.h / 2
        if (!clean) {
            edge.color = withAlpha(INK, a); edge.strokeWidth = b.size * 0.17f
            c.drawText(b.lines[0], 0f, y + b.size * 0.04f, edge)
        }
        text.color = withAlpha(accent, a)
        if (clean) text.setShadowLayer(b.size * 0.16f, 0f, b.size * 0.05f, withAlpha(Color.BLACK, 0.6f * a))
        c.drawText(b.lines[0], 0f, y, text)
        text.clearShadowLayer()
        // Keeps the baseline on the bottom edge of the row.
        if (cap <= 0f) return
    }

    private fun star(cx: Float, cy: Float, r: Float) {
        path.reset()
        for (i in 0 until 10) {
            val rr = if (i % 2 == 0) r else r * 0.46f
            val t = Math.PI * i / 5 - Math.PI / 2
            val x = cx + (rr * Math.cos(t)).toFloat(); val y = cy + (rr * Math.sin(t)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
    }

    /** The score and its stars, filling one after another. */
    private fun stars(c: Canvas, b: Box, a: Float, since: Long) {
        plate(c, b.w, b.h, 2.2f, 0xFFFBFBFC.toInt(), a, soft = true)
        val score = b.row.text.trim().substringBefore('/').replace(',', '.').toFloatOrNull()?.coerceIn(0f, 5f) ?: 5f
        use(b.face, 6f)
        text.color = withAlpha(INK, a)
        val num = if (score % 1f == 0f) score.toInt().toString() else score.toString().take(3)
        center(c, num, -b.w / 2 + 6.4f, 0f)
        val on = if (score <= 2f) RED else STAR_ON
        line.strokeWidth = 0.7f
        for (i in 0 until 5) {
            val x = -b.w / 2 + 15f + i * 5.7f
            star(x, 0f, 2.55f)
            fill.color = withAlpha(STAR_OFF, a)
            line.color = fill.color
            c.drawPath(path, fill); c.drawPath(path, line)
            val part = clamp01(score - i)
            if (part <= 0f || since < 90 + i * 70) continue
            c.save()
            c.clipRect(x - 3.2f, -3.4f, x - 3.2f + 6.4f * part, 3.4f)
            fill.color = withAlpha(on, a); line.color = fill.color
            c.drawPath(path, fill); c.drawPath(path, line)
            c.restore()
        }
    }

    /** A bar in parts that light up one after another, the last in the highlight colour. */
    private fun bar(c: Canvas, b: Box, a: Float, accent: Int, since: Long) {
        val n = (b.row.text.filter { it.isDigit() }.toIntOrNull() ?: 5).coerceIn(2, 12)
        rect.set(-b.w / 2 - 0.7f, -b.h / 2 - 0.7f, b.w / 2 + 0.7f, b.h / 2 + 0.7f)
        fill.color = withAlpha(0xA0141519.toInt(), a)
        c.drawRoundRect(rect, b.h / 2 + 0.7f, b.h / 2 + 0.7f, fill)
        val gap = 1f
        val w = (b.w - gap * (n - 1)) / n
        for (i in 0 until n) {
            val x = -b.w / 2 + i * (w + gap)
            rect.set(x, -b.h / 2, x + w, b.h / 2)
            fill.color = withAlpha(0x66FFFFFF, a)
            c.drawRoundRect(rect, b.h / 2, b.h / 2, fill)
            val k = clamp01((since - i * 90) / 110f)
            if (k <= 0f) continue
            rect.right = x + w * k
            fill.color = withAlpha(if (i == n - 1) accent else Color.WHITE, a)
            c.drawRoundRect(rect, b.h / 2, b.h / 2, fill)
        }
    }

    private fun dotRow(c: Canvas, b: Box, a: Float, accent: Int, since: Long) {
        val (at, n) = dots(b.row.text)
        use(b.face, 3.7f)
        for (i in 0 until n) {
            val k = if (at > 0) 1f else CaptionRenderer.springIn((since - i * 70).coerceAtLeast(0))
            if (at == 0 && since < i * 70) continue
            val x = -b.w / 2 + 3.1f + i * 8.4f
            c.save()
            c.translate(x, 0f); c.scale(k, k)
            val color = if (i + 1 == at || (at == 0 && i == 0)) accent else Color.WHITE
            fill.color = withAlpha(INK, a); c.drawCircle(0f, 0.25f, 3.5f, fill)
            fill.color = withAlpha(color, a); c.drawCircle(0f, 0f, 3.05f, fill)
            text.color = withAlpha(contrastOn(color), a)
            center(c, (i + 1).toString(), 0f, 0f)
            c.restore()
        }
    }

    /** What somebody said, as a message arriving on a phone. */
    private fun note(c: Canvas, b: Box, a: Float, accent: Int) {
        plate(c, b.w, b.h, 4f, 0xF7FBFBFC.toInt(), a, soft = true)
        val said = b.lines[0]
        val split = said.indexOf(':').takeIf { it in 1..24 } ?: -1
        val who = if (split > 0) said.take(split).trim() else ""
        val body = said.substring(split + 1).trim()
        val l = -b.w / 2
        c.save(); c.translate(l + 7.8f, 0f)
        plate(c, 9.6f, 9.6f, 2.9f, accent, a)
        line.strokeWidth = 0.62f; line.color = withAlpha(contrastOn(accent), a)
        TopicIcons.draw(c, b.row.icon.ifEmpty { "message-circle" }, 0f, 0f, 5.6f, line)
        c.restore()
        text.textAlign = Paint.Align.LEFT
        val left = l + 15.2f
        val room = b.w - 15.2f - 4f
        if (who.isNotEmpty()) {
            val y = 5.6f - b.h / 2
            use(fonts.label, 3.3f); text.color = withAlpha(0xFF6B6C73.toInt(), a)
            c.drawText(who, left, y, text)
            text.textAlign = Paint.Align.RIGHT
            use(fonts.body, 2.9f); c.drawText("now", b.w / 2 - 4f, y, text)
            text.textAlign = Paint.Align.LEFT
        }
        val shown = noteLines(said, b.face)
        use(b.face, NOTE_TEXT)
        text.color = withAlpha(INK, a)
        val first = when { who.isEmpty() -> 1.7f - (shown.size - 1) * 2.7f; shown.size > 1 -> 0.9f; else -> 3.9f }
        shown.forEachIndexed { i, s -> c.drawText(s, left, first + i * 5.4f, text) }
        text.textAlign = Paint.Align.CENTER
    }

    /** What was said, on one line or two. */
    private fun noteLines(said: String, face: Typeface): List<String> {
        use(face, NOTE_TEXT)
        val room = 74f - 15.2f - 4f
        val words = said.substring((said.indexOf(':').takeIf { it in 1..24 } ?: -1) + 1).trim().split(' ')
        val body = words.joinToString(" ")
        if (width(body) <= room) return listOf(body)
        val cut = (words.size - 1 downTo 1).firstOrNull { width(words.take(it).joinToString(" ")) <= room } ?: 1
        var rest = words.drop(cut).joinToString(" ")
        if (width(rest) > room) { while (rest.isNotEmpty() && width("$rest…") > room) rest = rest.dropLast(1); rest = rest.trimEnd() + "…" }
        return listOf(words.take(cut).joinToString(" "), rest).filter { it.isNotEmpty() }
    }

    // ------------------------------------------------------------------ marks

    /** A quick stroke of a pen: under the words, or through them. */
    private fun mark(c: Canvas, b: Box, k: Float, a: Float, accent: Int) {
        if (k <= 0f) return
        val w = min(b.textW, b.w)
        val e = easeOutCubic(k)
        c.save()
        c.translate(b.x, b.y)
        if (b.row.mark == TitleMark.STRIKE) {
            line.strokeWidth = b.size * 0.13f
            line.color = withAlpha(RED, a)
            val from = -w / 2 - b.size * 0.22f; val to = w / 2 + b.size * 0.26f
            path.reset(); path.moveTo(from, b.size * 0.1f); path.quadTo(0f, -b.size * 0.02f, to, -b.size * 0.09f)
            stroke(c, e)
        } else {
            line.strokeWidth = b.size * 0.095f
            line.color = withAlpha(if (b.row.kind == TitleKind.BIG || b.row.kind == TitleKind.TO) Color.WHITE else accent, a)
            val y = b.h / 2 + b.size * 0.22f
            path.reset(); path.moveTo(-w * 0.46f, y + b.size * 0.05f); path.cubicTo(-w * 0.15f, y - b.size * 0.06f, w * 0.2f, y - b.size * 0.07f, w * 0.48f, y - b.size * 0.02f)
            stroke(c, clamp01(e / 0.65f), edged = true)
            if (e > 0.6f) {
                path.reset(); path.moveTo(w * 0.36f, y + b.size * 0.11f); path.cubicTo(w * 0.1f, y + b.size * 0.09f, -w * 0.12f, y + b.size * 0.12f, -w * 0.3f, y + b.size * 0.19f)
                stroke(c, (e - 0.6f) / 0.4f, edged = true)
            }
        }
        c.restore()
    }

    /** [edged] keeps a light line visible on a bright picture. */
    private fun stroke(c: Canvas, k: Float, edged: Boolean = false) {
        if (edged) {
            val color = line.color; val wide = line.strokeWidth
            line.color = withAlpha(INK, 0.75f * Color.alpha(color) / 255f); line.strokeWidth = wide * 1.7f
            stroke(c, k)
            line.color = color; line.strokeWidth = wide
        }
        if (k >= 1f) { c.drawPath(path, line); return }
        measure.setPath(path, false)
        part.reset()
        measure.getSegment(0f, measure.length * k, part, true)
        c.drawPath(part, line)
    }
}

private const val ICON = 13.5f
/** Without a name under it, next to the words. */
private const val ICON_ALONE = 10.5f
private const val OPAQUE = 0xFF000000.toInt()
