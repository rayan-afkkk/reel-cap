package com.reelcap.app.caption

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.reelcap.app.caption.CaptionRenderer.Companion.clamp01
import com.reelcap.app.caption.CaptionRenderer.Companion.contrastOn
import com.reelcap.app.caption.CaptionRenderer.Companion.easeOutCubic
import com.reelcap.app.caption.CaptionRenderer.Companion.withAlpha
import com.reelcap.app.data.CaptionStyle
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicLook
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * A phone notification over the video, as if the viewer's own phone got it: it drops in from the top edge,
 * its icon rings once, and it slides back up. [Graphic.prefix] is the app's name, [Graphic.suffix] its icon,
 * the first line of [Graphic.label] the title and the rest the message.
 *
 * It has its own layer above everything else, like the real thing, so it never has to wait for room.
 */
class NoticeRenderer(private val fonts: CaptionFonts) {
    private companion object {
        const val IN_MS = 520f
        const val OUT_MS = 300f
        /** Where its top edge rests, as a fraction of the frame, below the buttons the video apps draw. */
        const val TOP = 0.07f
        // Layout, in hundredths of the frame's width.
        const val WIDTH = 92f
        const val PAD = 4f
        const val TILE = 13f
        const val TEXT_LEFT = PAD + TILE + 3.6f
        const val APP = 3.5f
        const val TITLE = 4.7f
        const val BODY = 4.2f
    }

    private val card = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tile = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()

    private class Words(val title: String, val body: List<String>)

    private var wordsFor: Pair<String, Float>? = null
    private var words = Words("", emptyList())

    /** The title and the message in lines that fit; sizes scale with the card, so one layout does for every size. */
    private fun words(g: Graphic, u: Float): Words {
        val key = g.label to u
        if (wordsFor == key) return words
        val lines = g.label.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        val room = (WIDTH - TEXT_LEFT - PAD) * u
        val title = wrap(lines.firstOrNull() ?: "New message", fonts.watermark, TITLE * u, room, 1).first()
        words = Words(title, wrap(lines.drop(1).joinToString(" "), fonts.body, BODY * u, room, 2))
        wordsFor = key
        return words
    }

    private fun wrap(s: String, face: Typeface, size: Float, room: Float, max: Int): List<String> {
        text.typeface = face; text.textSize = size; text.letterSpacing = 0f
        val out = mutableListOf<String>()
        var cur = ""
        for (w in s.split(' ').filter { it.isNotEmpty() }) {
            val next = if (cur.isEmpty()) w else "$cur $w"
            if (cur.isEmpty() || text.measureText(next) <= room) cur = next else { out += cur; cur = w }
        }
        if (cur.isNotEmpty()) out += cur
        // Cut like a phone does it: as much as fits, then dots.
        fun cut(t: String): String {
            var k = t
            while (k.length > 1 && text.measureText("$k…") > room) k = k.dropLast(1)
            return k.trimEnd(' ', ',', '.') + "…"
        }
        if (out.size > max) return out.take(max - 1) + cut(out[max - 1] + " " + out[max])
        return out.map { if (text.measureText(it) <= room) it else cut(it) }
    }

    private fun unit(w: Int, h: Int) = min(w, h * 9 / 16) / 100f

    private fun height(g: Graphic, u: Float): Float = max(PAD * 2 + TILE, 3.8f + APP * 1.35f + TITLE * 1.3f + words(g, u).body.size * BODY * 1.3f + 3.8f) * u

    /** Where it rests once it's in. */
    fun area(r: RenderGraphic, w: Int, h: Int, style: CaptionStyle): RectF {
        val g = r.g
        val u = unit(w, h)
        val size = g.scale.coerceIn(0.3f, 4f)
        val hw = WIDTH * u * size / 2; val hh = height(g, u) * size / 2
        val cx = if (g.x >= 0f) g.x * w else w / 2f
        // Captions at the top of the video keep their place: it comes in under them.
        val top = if (style.basePlace.y < 0.34f) style.basePlace.y + PopupSpot.CAPTION_HALF else TOP
        val cy = if (g.y >= 0f) g.y * h else top * h + hh
        return RectF(cx - hw, cy - hh, cx + hw, cy + hh)
    }

    /** How much it has taken over its part of the screen at [t], 0 to 1. */
    fun presence(r: RenderGraphic, t: Long): Float = min(clamp01((t - r.startMs) / 180f), clamp01((r.endMs - t) / 180f))

    fun draw(c: Canvas, w: Int, h: Int, t: Long, r: RenderGraphic, style: CaptionStyle, look: GraphicLook): GraphicBox {
        val g = r.g
        val u = unit(w, h)
        val size = g.scale.coerceIn(0.3f, 4f)
        val on = area(r, w, h, style)
        val cx = on.centerX(); val cy = on.centerY()
        val sp = g.animSpeed.coerceIn(0.25f, 4f)
        val lt = (t - r.startMs) * sp
        // In past its place by a hair and back; out faster, the way it came.
        val k = clamp01(lt / IN_MS) - 1f
        val into = 1f + 1.9f * k * k * k + 0.9f * k * k
        val away = clamp01(1f - (r.endMs - t) * sp / OUT_MS).let { it * it }
        val shift = -(on.bottom + 6 * u) * (1f - into + away)
        val ph = height(g, u); val pw = WIDTH * u
        val l = cx - pw / 2; val top = cy - ph / 2
        rect.set(l, top, l + pw, top + ph)

        val dark = look == GraphicLook.DARK
        val ink = if (dark) Color.WHITE else 0xFF141210.toInt()
        val brand = style.highlightColor or 0xFF000000.toInt()

        c.save()
        c.translate(0f, shift)
        c.rotate(g.rotation, cx, cy)
        c.scale(size, size, cx, cy)
        val round = 6.6f * u
        card.color = if (dark) 0xF01B1A19.toInt() else 0xF5F8F6F3.toInt()
        card.setShadowLayer(4.5f * u, 0f, 1.6f * u, withAlpha(Color.BLACK, 0.38f))
        c.drawRoundRect(rect, round, round, card)
        card.clearShadowLayer()
        edge.strokeWidth = 0.25f * u
        edge.color = withAlpha(if (dark) Color.WHITE else Color.BLACK, if (dark) 0.14f else 0.06f)
        c.drawRoundRect(rect, round, round, edge)

        // The app's icon, which rings as it lands.
        val ix = l + (PAD + TILE / 2) * u; val iy = cy
        val half = TILE * u / 2
        tile.shader = LinearGradient(ix, iy - half, ix, iy + half, mix(brand, Color.WHITE, 0.16f), mix(brand, Color.BLACK, 0.1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(ix - half, iy - half, ix + half, iy + half, 3.6f * u, 3.6f * u, tile)
        tile.shader = null
        val since = lt - IN_MS * 0.7f
        val ring = if (since <= 0f) 0f else 13f * exp(-since / 260f) * sin(since / 46f)
        icon.color = contrastOn(brand); icon.strokeWidth = TILE * 0.56f * u * 0.085f
        c.save()
        c.rotate(ring, ix, iy - half * 0.4f)
        TopicIcons.draw(c, g.suffix.takeIf { TopicIcons.has(it) } ?: "bell", ix, iy, TILE * 0.56f * u, icon)
        c.restore()

        val says = words(g, u)
        val x = l + TEXT_LEFT * u
        // Centred when the message is short; the icon stays in the middle either way.
        val tall = (APP * 1.35f + TITLE * 1.3f + says.body.size * BODY * 1.3f) * u
        var y = cy - tall / 2 + APP * u
        line(c, "now", l + pw - PAD * u, y, fonts.body, APP * 0.94f * u, withAlpha(ink, 0.5f), Paint.Align.RIGHT)
        val app = wrap(g.prefix.ifBlank { "Notification" }, fonts.label, APP * u, (WIDTH - TEXT_LEFT - PAD - 10) * u, 1).first()
        line(c, app, x, y, fonts.label, APP * u, withAlpha(ink, 0.55f))
        y += (APP * 0.35f + TITLE * 1.12f) * u
        line(c, says.title, x, y, fonts.watermark, TITLE * u, ink)
        y += (TITLE * 0.18f + BODY * 1.12f) * u
        for (b in says.body) {
            line(c, b, x, y, fonts.body, BODY * u, withAlpha(ink, 0.82f))
            y += BODY * 1.3f * u
        }
        c.restore()
        return GraphicBox(g.id, cx, cy + shift, RectF(rect.left, rect.top + shift, rect.right, rect.bottom + shift), size, g.rotation)
    }

    private fun line(c: Canvas, s: String, x: Float, y: Float, face: Typeface, size: Float, color: Int, align: Paint.Align = Paint.Align.LEFT) {
        text.typeface = face; text.textSize = size; text.letterSpacing = 0f; text.color = color; text.textAlign = align
        c.drawText(s, x, y, text)
        text.textAlign = Paint.Align.LEFT
    }

    private fun mix(a: Int, b: Int, k: Float): Int {
        fun m(x: Int, y: Int) = (x + (y - x) * k).toInt()
        return Color.rgb(m(Color.red(a), Color.red(b)), m(Color.green(a), Color.green(b)), m(Color.blue(a), Color.blue(b)))
    }
}
