package com.reelcap.app.caption

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.reelcap.app.caption.CaptionRenderer.Companion.clamp01
import com.reelcap.app.caption.CaptionRenderer.Companion.easeOutCubic
import com.reelcap.app.caption.CaptionRenderer.Companion.lerp
import com.reelcap.app.caption.CaptionRenderer.Companion.withAlpha
import com.reelcap.app.data.CaptionFont
import com.reelcap.app.data.CaptionStyle
import com.reelcap.app.data.CardColors
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicLook
import com.reelcap.app.data.SceneKind
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The speaker cut out of one moment of the video. [bitmap] is the [box] part of the filmed picture (fractions of it), whose
 * shape is [aspect]; [body] is what they take up over the whole scene, so they don't slide about as they move.
 */
class SpeakerCut(val bitmap: Bitmap, val box: SceneRect, val body: SceneRect, val aspect: Float, val flip: Boolean = false, val filter: ColorFilter? = null)

/**
 * Draws full-screen scenes: for a couple of seconds the whole picture turns into moving type, a number,
 * a chart, a list, two sides or a quote, while the voice goes on. The "with you" scene leaves a rounded
 * window where the speaker's picture (moved there by [Scenes.aim]) shows through.
 *
 * Like the rest of the drawing here it's a pure function of time, so the export matches the preview.
 * Not thread-safe (one per [CaptionRenderer]).
 */
class SceneRenderer(private val fonts: CaptionFonts) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val back = Paint()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val box = RectF()
    private val path = Path()
    private val area = Path()
    private val part = Path()
    private val measure = PathMeasure()
    private val pos = FloatArray(2)

    // Colours of the scene being drawn.
    private var bg = 0
    private var ink = 0
    private var hot = 0
    private var onHot = 0

    // The scene being drawn: frame size, one hundredth of its width, its clock and the parts' landing times.
    private var w = 0f
    private var h = 0f
    private var u = 0f
    private var lt = 0f
    private var beats: List<Long> = emptyList()
    private var speed = 1f
    private var wide = false
    /** The speaker stands in front of it, so its words keep to the room over their head. */
    private var front = false

    /**
     * Draws [r] at [t]. [caption] is the line being said, shown small under scenes that don't already spell it out. [person]
     * is the speaker, for a scene that has them in front of it; null while they are still being cut out.
     */
    fun draw(c: Canvas, width: Int, height: Int, t: Long, r: RenderGraphic, style: CaptionStyle, look: GraphicLook, caption: RenderGroup? = null, person: SpeakerCut? = null) {
        val k = Scenes.cover(r, t)
        if (k <= 0.001f) return
        val g = r.g
        val kind = Scenes.kind(g)
        w = width.toFloat(); h = height.toFloat()
        u = min(w, h * 9f / 16f) / 100f
        wide = w > h * 0.95f
        front = Scenes.inFront(g)
        speed = g.animSpeed.coerceIn(0.25f, 4f)
        lt = (t - r.startMs) * speed
        beats = r.beats
        colours(g, kind, style, look)
        if (front) {
            if (wide) box.set(w * 0.05f, h * 0.14f, w * 0.47f, h * 0.80f) else box.set(w * 0.08f, h * 0.095f, w * 0.92f, h * (Scenes.HEAD_TALL - 0.025f))
        } else if (wide) box.set(w * 0.10f, h * 0.12f, w * 0.90f, h * 0.80f) else box.set(w * 0.08f, h * 0.13f, w * 0.92f, h * 0.75f)

        if (kind == SceneKind.DRAWN) {
            Scenes.art(g)?.let { drawn(c, it, r, t, k, caption, person) }
            return
        }
        if (kind == SceneKind.WITH_YOU) {
            withYou(c, g, Scenes.card(r, t), style, caption?.takeUnless { r.spoken }, t)
            return
        }
        c.save()
        val leaving = r.endMs - t < t - r.startMs
        if (k < 1f && kind != SceneKind.VERSUS) opening(c, kind, k, leaving)
        if (kind != SceneKind.VERSUS) paper(c)
        // Everything on the scene keeps drifting closer, so it never sits still.
        val push = (1.05f - 0.05f * k) * (1f + 0.035f * clamp01((t - r.startMs) / (r.endMs - r.startMs).toFloat()))
        val push1 = if (kind == SceneKind.VERSUS) 1f else push
        c.save()
        if (front) c.scale(push1, push1, box.centerX(), box.centerY()) else c.scale(push1, push1, w / 2f, h / 2f)
        when (kind) {
            SceneKind.NUMBER -> number(c, g)
            SceneKind.CHART -> chart(c, g)
            SceneKind.LIST -> list(c, g, style)
            SceneKind.VERSUS -> versus(c, g, k)
            SceneKind.QUOTE -> quote(c, g)
            SceneKind.ICON -> icon(c, g, style)
            else -> words(c, g, style)
        }
        c.restore()
        if (front) {
            // The two sides close over the video without a wipe: the speaker comes only once they have.
            if (person != null) speaker(c, person, k, leaving, if (kind == SceneKind.VERSUS) clamp01((k - 0.6f) / 0.3f) else 1f, sheet = kind == SceneKind.WORDS || kind == SceneKind.CHART || kind == SceneKind.LIST)
            if (caption != null && !r.spoken) overSpeaker(c, caption, t, if (person == null) ink else Color.WHITE, k)
        } else if (caption != null && !r.spoken) captionLine(c, caption, t, if (wide) h * 0.89f else h * 0.815f, if (kind == SceneKind.VERSUS) onHot else ink, k)
        c.restore()
    }

    // ------------------------------------------------------------------ the speaker in front of it

    private val cutPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val ground = Paint()

    /** The speaker, standing on the lower edge. They come up with the scene and leave the way it does: up with a [sheet], down with the others. */
    private fun speaker(c: Canvas, p: SpeakerCut, k: Float, leaving: Boolean, alpha: Float = 1f, sheet: Boolean = false) {
        if (alpha <= 0f) return
        val body = if (p.flip) SceneRect(1f - p.body.r, p.body.t, 1f - p.body.l, p.body.b) else p.body
        val spot = Scenes.spot(w / h, body, p.aspect)
        val rise = (1f - k) * h * if (!leaving) 0.16f else if (sheet) -0.38f else 0.10f
        // A shade on the page around them, or they look like a sticker on it.
        val cx = (spot.l + spot.w * body.cx) * w
        val rad = h * 0.36f
        ground.shader = RadialGradient(
            cx, h * 0.80f + rise, rad, intArrayOf(withAlpha(Color.BLACK, 0.26f * k * alpha), withAlpha(Color.BLACK, 0.12f * k * alpha), withAlpha(Color.BLACK, 0f)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, w, h, ground)
        val l = if (p.flip) 1f - p.box.r else p.box.l
        rect.set((spot.l + l * spot.w) * w, (spot.t + p.box.t * spot.h) * h + rise, (spot.l + (l + p.box.w) * spot.w) * w, (spot.t + p.box.b * spot.h) * h + rise)
        cutPaint.colorFilter = p.filter
        cutPaint.alpha = (alpha * 255).roundToInt()
        c.save()
        if (p.flip) c.scale(-1f, 1f, rect.centerX(), rect.centerY())
        c.drawBitmap(p.bitmap, null, rect, cutPaint)
        c.restore()
    }

    /** The words being said, low over the speaker. */
    private fun overSpeaker(c: Canvas, caption: RenderGroup, t: Long, color: Int, a: Float) {
        if (color == Color.WHITE) text.setShadowLayer(2.4f * u, 0f, 0.4f * u, withAlpha(Color.BLACK, 0.85f))
        captionLine(c, caption, t, if (wide) h * 0.90f else h * 0.815f, color, a, w * (if (wide) 0.80f else 0.84f), w / 2f)
        text.clearShadowLayer()
    }

    // ------------------------------------------------------------------ drawn by Spark

    private val artist = ArtRenderer(fonts)

    /** A scene Spark drew: its background fills the frame, the drawing sits in the middle of it. */
    private fun drawn(c: Canvas, art: SceneArt, r: RenderGraphic, t: Long, k: Float, caption: RenderGroup?, person: SpeakerCut?) {
        val you = art.you
        // With the speaker in front of it the drawing is smaller, over their head or beside them.
        val fit = min(w / art.width, h / art.height) * if (!front) 1f else if (wide) 0.62f else 0.66f
        val ox = if (front && wide) w * 0.26f - art.width * fit / 2f else (w - art.width * fit) / 2f
        val oy = if (front && !wide) h * 0.02f else (h - art.height * fit) / 2f
        val leaving = r.endMs - t < t - r.startMs
        fun picture(alpha: Float, behind: Boolean?) {
            c.save()
            c.translate(ox, oy)
            c.scale(fit, fit)
            artist.draw(c, art, lt, alpha, behind)
            c.restore()
        }
        c.save()
        if (you == null) {
            if (k < 1f) opening(c, when (art.enter) { "circle" -> SceneKind.NUMBER; "doors" -> SceneKind.QUOTE; else -> SceneKind.WORDS }, k, leaving)
            sheet(c, art)
            val push = (1.04f - 0.04f * k) * (1f + 0.025f * clamp01((t - r.startMs) / (r.endMs - r.startMs).toFloat()))
            c.save()
            c.scale(push, push, w / 2f, h / 2f)
            picture(1f, null)
            c.restore()
            if (front) {
                if (person != null) speaker(c, person, k, leaving, sheet = art.enter != "circle" && art.enter != "doors")
                if (caption != null && !r.spoken) overSpeaker(c, caption, t, Color.WHITE, clamp01(k * 2f - 1f))
                c.restore()
                return
            }
        } else {
            // The speaker shrinks into the window; everything drawn before it stays behind them.
            val m = Scenes.card(r, t)
            if (m <= 0.001f) { c.restore(); return }
            val card = Scenes.cardAt(w / h, m, Scenes.cardRect(r.g, w / h))
            rect.set(card.l * w, card.t * h, card.r * w, card.b * h)
            val rad = you.radius * fit * m
            val shown = clamp01((m - 0.35f) / 0.5f)
            c.save()
            path.reset()
            path.addRoundRect(rect, rad, rad, Path.Direction.CW)
            c.clipOutPath(path)
            sheet(c, art)
            picture(shown, true)
            c.restore()
            picture(shown, false)
        }
        // On a plate of its own, since anything can be behind it.
        if (caption != null && !r.spoken) {
            val y = oy + fit * art.captionY(((if (wide) h * 0.89f else h * 0.82f) - oy) / fit, 6.4f * u / fit, 3f * u / fit)
            val a = clamp01(k * 2f - 1f)
            val lineW = captionWidth(caption, box.width())
            fill.shader = null; fill.color = withAlpha(INK, 0.62f * a)
            rect.set(w / 2f - lineW / 2 - 3.2f * u, y - 6.4f * u, w / 2f + lineW / 2 + 3.2f * u, y + 3f * u)
            c.drawRoundRect(rect, 3f * u, 3f * u, fill)
            captionLine(c, caption, t, y, Color.WHITE, a)
        }
        c.restore()
    }

    private var sheetFor: SceneArt? = null
    private var sheetH = 0f
    private var sheetShader: LinearGradient? = null

    private fun sheet(c: Canvas, art: SceneArt) {
        if (sheetFor !== art || sheetH != h) {
            sheetFor = art; sheetH = h
            sheetShader = LinearGradient(0f, 0f, 0f, h, art.bg or OPAQUE, art.bg2 or OPAQUE, Shader.TileMode.CLAMP)
        }
        fill.shader = sheetShader; fill.color = Color.BLACK
        c.drawRect(0f, 0f, w, h, fill)
        fill.shader = null
    }

    /** How wide [captionLine] sets [g] in [room]. */
    private fun captionWidth(g: RenderGroup, room: Float): Float {
        text.letterSpacing = 0f; text.textSize = 5.4f * u
        var full = 5.4f * u * 0.28f * (g.words.size - 1)
        for (word in g.words) { text.typeface = small(word.text); full += text.measureText(word.text) }
        return min(full, room)
    }

    // ------------------------------------------------------------------ looks

    private fun colours(g: Graphic, kind: Int, style: CaptionStyle, look: GraphicLook) {
        // The caption highlight is the video's accent; a white or grey one falls back to the app's red-orange.
        val accent = (style.highlightColor or OPAQUE).let { if (saturation(it) < 0.25f) ACCENT else it }
        bg = (g.tint?.let { it or OPAQUE }) ?: when (look) {
            GraphicLook.DARK -> NIGHT
            GraphicLook.LIGHT -> PAPER
            GraphicLook.COLOR -> accent
            GraphicLook.AUTO -> when (kind) {
                SceneKind.WORDS -> accent
                SceneKind.LIST, SceneKind.QUOTE -> PAPER
                // Topics come more than once in a video: they take turns between the two.
                SceneKind.ICON -> if (g.label.sumOf { it.code } % 2 == 0) accent else PAPER
                else -> NIGHT
            }
        }
        val light = CardColors.light(bg)
        ink = if (light) INK else Color.WHITE
        // An accent that would sink into the background turns into the ink colour.
        hot = if (distance(accent, bg) < 0.22f) ink else if (light && luma(bg) - luma(accent) < 0.3f) DEEP else accent
        onHot = if (CardColors.light(hot)) INK else Color.WHITE
    }

    private var paperKey = 0L

    /** The background: one colour with soft light falling from the top, so it has depth without a pattern. */
    private fun paper(c: Canvas) {
        val key = (bg.toLong() and 0xFFFFFF) or (w.toLong() shl 24) or (h.toLong() shl 40)
        if (key != paperKey) {
            paperKey = key
            val light = CardColors.light(bg)
            back.shader = RadialGradient(
                w * 0.5f, h * 0.12f, h * 0.95f,
                intArrayOf(mix(bg, Color.WHITE, if (light) 0.35f else 0.13f), bg, mix(bg, Color.BLACK, if (light) 0.05f else 0.18f)),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
            )
        }
        c.drawRect(0f, 0f, w, h, back)
    }

    /** How the scene takes over the picture: a sheet sliding through, a circle opening, or two doors closing. */
    private fun opening(c: Canvas, kind: Int, k: Float, leaving: Boolean) {
        path.reset()
        when (kind) {
            SceneKind.NUMBER, SceneKind.ICON -> path.addCircle(w / 2f, h * 0.44f, hypot(w, h) * 0.62f * k, Path.Direction.CW)
            SceneKind.QUOTE -> {
                path.addRect(0f, 0f, w, h * 0.5f * k + 0.5f, Path.Direction.CW)
                path.addRect(0f, h - h * 0.5f * k, w, h, Path.Direction.CW)
            }
            else -> {
                // In from below and out over the top, like a sheet of paper pushed past the camera.
                val rad = 9f * u * (1f - k).pow(0.4f)
                if (leaving) rect.set(0f, -rad * 2, w, h * k) else rect.set(0f, h * (1f - k), w, h + rad * 2)
                path.addRoundRect(rect, rad, rad, Path.Direction.CW)
            }
        }
        c.clipPath(path)
    }

    // ------------------------------------------------------------------ scenes

    /** Words that fill the frame, each rising out of its line as it's said; the strongest one stands out. */
    private fun words(c: Canvas, g: Graphic, style: CaptionStyle) {
        val list = Scenes.parts(g).ifEmpty { listOf("Big", "words") }.map { if (style.uppercase) it.uppercase() else it }
        val p = poster(list, box.width(), box.height() * 0.94f, 36 * u, 6)
        val top = box.centerY() - p.height / 2
        drawPoster(c, p, box.left, top, strongest(list)) { i -> beat(i, 130f + i * 110f) }
    }

    /** One huge number counting up inside a slow band of itself; a percentage fills a ring. */
    private fun number(c: Canvas, g: Graphic) {
        val unit = g.suffix.trim().takeIf { it.length > 2 }
        val suffix = if (unit != null) "" else g.suffix
        val end = GraphicDetector.format(g.value, g.prefix, suffix)
        val start = maxOf(170f, g.revealMs * speed - 700f)
        val k = 1f - (1f - clamp01((lt - start) / COUNT_MS)).pow(4)
        val from = g.fromValue ?: 0.0
        val now = if (k >= 1f) g.value else from + (g.value - from) * k
        val shown = counting(if (g.value % 1.0 == 0.0 && from % 1.0 == 0.0) now.roundToLongSafe().toDouble() else now, end, g.prefix, suffix)
        val ring = suffix.trim() == "%" && g.value in 0.0..100.0
        val cx = box.centerX()
        val below = listOfNotNull(unit, g.label.trim().takeIf { it.isNotEmpty() }).joinToString(" ")
        val rad = (if (front) 18f else 38f) * u
        val cy = when {
            front && ring -> if (below.isEmpty()) box.centerY() else box.top + rad + 1.5f * u
            front -> if (below.isEmpty()) box.centerY() else box.centerY() - 8 * u
            else -> if (below.isEmpty()) box.centerY() + 2 * u else box.centerY() - 5 * u
        }

        if (ring) {
            line.shader = null
            line.strokeWidth = (if (front) 3.4f else 5.2f) * u
            line.color = withAlpha(ink, 0.12f * easeOutCubic(lt / 420f))
            c.drawCircle(cx, cy, rad, line)
            line.color = hot
            rect.set(cx - rad, cy - rad, cx + rad, cy + rad)
            if (k > 0.002f) c.drawArc(rect, -90f, (360f * now / 100.0).toFloat().coerceIn(0f, 360f), false, line)
        } else band(c, end, cy)

        // As wide as the frame allows, without growing taller than half of it.
        val room = if (ring) rad * 1.42f else box.width()
        val w100 = widest(from, g.value, end, g.prefix, suffix)
        val size = min(room / w100 * 100f, if (ring) rad * 0.68f else if (front) 30 * u else if (wide) 44 * u else 58 * u)
        val land = lt - start - COUNT_MS * 0.62f
        val hit = if (land > 0f) 1f + 0.05f * exp(-land / 130f) else 1f
        val inK = easeOutCubic((lt - 60f) / 380f)
        c.save()
        c.scale(hit * (0.86f + 0.14f * inK), hit * (0.86f + 0.14f * inK), cx, cy)
        digits(c, shown, cx, cy + size * CAP / 2f, size, withAlpha(ink, inK))
        c.restore()

        if (below.isNotEmpty()) {
            val y0 = if (ring) cy + rad + (if (front) 6 else 13) * u else cy + size * CAP / 2f + (if (front) 5 else 7) * u
            val list = below.split(' ').filter { it.isNotEmpty() }.map { it.uppercase() }
            val p = poster(list, box.width() * 0.86f, (if (front) 14 else 26) * u, (if (front) 7.5f else 9.5f) * u, 2, even = true)
            drawPoster(c, p, cx, y0, -1, center = true, color = if (ring || hot == ink) ink else hot) { i -> start + 260f + i * 90f }
        }
    }

    /** Rows of the number in outline sliding past behind it, one way and the other. */
    private fun band(c: Canvas, s: String, cy: Float) {
        val size = 25 * u
        text.typeface = fonts.display; text.letterSpacing = 0.02f; text.textSize = size
        text.style = Paint.Style.STROKE; text.strokeWidth = 0.28f * u; text.textAlign = Paint.Align.LEFT
        text.color = withAlpha(ink, 0.10f * easeOutCubic(lt / 500f))
        val piece = "$s   "
        val step = text.measureText(piece).coerceAtLeast(u)
        val gap = size * 1.08f
        val rows = (h / gap / 2).toInt() + 1
        for (r in -rows..rows) {
            if (r == 0) continue
            val y = cy + r * gap + size * CAP / 2f
            if (y < -gap || y > h + gap) continue
            val dir = if (r % 2 == 0) 1f else -1f
            var x = -step + ((lt * 0.006f * u * dir + r * step * 0.37f) % step + step) % step - step * 0.5f
            while (x < w) { c.drawText(piece, x, y, text); x += step }
        }
        text.style = Paint.Style.FILL
    }

    /** What's being talked about: its icon draws itself line by line, then its name rises in under it. */
    private fun icon(c: Canvas, g: Graphic, style: CaptionStyle) {
        val name = g.suffix.trim().ifEmpty { "lightbulb" }
        val words = g.label.split(' ').filter { it.isNotBlank() }.map { if (style.uppercase) it.uppercase() else it }
        val p = if (words.isEmpty()) null else poster(words, box.width() * 0.94f, (if (front) 20 else 40) * u, (if (front) 14 else 25) * u, 2, even = true)
        val size = (if (front) 28 else if (wide) 44 else 54) * u
        val gap = (if (front) 6 else 11) * u
        val top = box.centerY() - (size + (p?.let { it.height + gap } ?: 0f)) / 2
        val cx = box.centerX()
        val cy = top + size / 2
        line.shader = null
        // The same icon, huge and barely there, turning slowly behind.
        c.save()
        c.rotate(-10f + lt * 0.0022f, cx, cy)
        line.strokeWidth = 0.5f * u
        line.color = withAlpha(ink, 0.10f * easeOutCubic(lt / 600f))
        TopicIcons.draw(c, name, cx, cy, size * 2.9f, line)
        c.restore()
        val k = clamp01((lt - 70f) / 780f)
        val land = lt - 800f
        // Two rings open as the last line closes.
        if (land in 0f..900f) for (i in 0..1) {
            val r = clamp01((land - i * 140f) / 700f)
            if (r <= 0f || r >= 1f) continue
            line.strokeWidth = 0.7f * u
            line.color = withAlpha(hot, 0.5f * (1f - r))
            c.drawCircle(cx, cy, size * (0.52f + 0.19f * easeOutCubic(r)), line)
        }
        val pop = if (land > 0f) 1f + 0.06f * exp(-land / 150f) else 0.94f + 0.06f * easeOutCubic(k)
        c.save()
        c.scale(pop, pop, cx, cy)
        line.strokeWidth = 3.6f * u
        line.color = hot
        TopicIcons.drawPart(c, name, cx, cy, size, line, 1f - (1f - k) * (1f - k))
        c.restore()
        if (p != null) drawPoster(c, p, cx, top + size + gap, -1, center = true) { i -> 300f + i * 110f }
    }

    /** A line that draws itself from the first amount to the second, with the number riding on it. */
    private fun chart(c: Canvas, g: Graphic) {
        val from = g.fromValue ?: 0.0
        val start = maxOf(260f, g.revealMs * speed - 500f)
        val raw = clamp01((lt - start) / 1250f)
        val k = CaptionTimeline.easeInOut(raw)
        val up = g.value >= from
        val inK = easeOutCubic(lt / 420f)

        // Title and the number, set like a headline.
        val titleTop = if (front) box.top else if (wide) h * 0.13f else h * 0.155f
        if (g.label.isNotBlank()) label(c, g.label.uppercase(), box.left, titleTop + 5 * u, 5.4f * u, withAlpha(ink, 0.62f * inK), room = box.width())
        val end = GraphicDetector.format(g.value, g.prefix, g.suffix)
        val now = if (k >= 1f) g.value else from + (g.value - from) * k
        val shown = counting(if (g.value % 1.0 == 0.0 && from % 1.0 == 0.0) now.roundToLongSafe().toDouble() else now, end, g.prefix, g.suffix)
        val size = min(box.width() * 0.92f / widest(from, g.value, end, g.prefix, g.suffix) * 100f, if (front) 19 * u else if (wide) 24 * u else 30 * u)
        digits(c, shown, box.left, titleTop + 10 * u + size * CAP, size, withAlpha(ink, inK), left = true)

        val top = titleTop + 10 * u + size * CAP + (if (front) 7 else 12) * u
        // With the speaker in front the line passes behind them and comes out over their shoulder.
        val bottom = if (wide) h * 0.80f else if (front) h * 0.62f else h * 0.74f
        val left = 0f
        val right = if (front && wide) box.right else w * 0.86f
        // Hairlines, drawn out one after another.
        line.shader = null
        line.strokeWidth = 0.3f * u
        for (i in 0..4) {
            val y = lerp(bottom, top, i / 4f)
            line.color = withAlpha(ink, 0.12f)
            val gk = easeOutCubic((lt - 80 - i * 45) / 480f)
            if (gk > 0f) c.drawLine(0f, y, w * gk, y, line)
        }
        // The path: a believable climb (or fall), ending on the exact spot.
        val ys = CURVE
        path.reset()
        val n = ys.size - 1
        fun px(i: Int) = lerp(left, right, i / n.toFloat())
        fun py(i: Int) = lerp(bottom, top, 0.08f + 0.88f * (if (up) ys[i] else 1f - ys[i]))
        path.moveTo(px(0), py(0))
        for (i in 1..n) {
            val mx = (px(i - 1) + px(i)) / 2f
            path.cubicTo(mx, py(i - 1), mx, py(i), px(i), py(i))
        }
        measure.setPath(path, false)
        val len = measure.length * k
        if (raw > 0f && measure.getPosTan(len, pos, null)) {
            part.reset()
            measure.getSegment(0f, len, part, true)
            area.reset(); area.set(part)
            area.lineTo(pos[0], bottom); area.lineTo(left, bottom); area.close()
            fill.shader = LinearGradient(0f, top, 0f, bottom, withAlpha(hot, 0.42f), withAlpha(hot, 0f), Shader.TileMode.CLAMP)
            fill.color = Color.BLACK
            c.drawPath(area, fill)
            fill.shader = null
            line.color = hot
            line.strokeWidth = 2.1f * u
            c.drawPath(part, line)
            // The point leading the line, with a ring that opens when it arrives.
            val done = clamp01((lt - start - 1250f) / 520f)
            if (raw >= 1f && done < 1f) {
                line.strokeWidth = 0.8f * u
                line.color = withAlpha(hot, 1f - done)
                c.drawCircle(pos[0], pos[1], (3f + 9f * easeOutCubic(done)) * u, line)
            }
            fill.color = hot
            c.drawCircle(pos[0], pos[1], 3.2f * u, fill)
            fill.color = bg
            c.drawCircle(pos[0], pos[1], 1.45f * u, fill)
        }
        // Where it started.
        if (g.fromValue != null) {
            val a = easeOutCubic((lt - 200f) / 380f)
            label(c, GraphicDetector.format(from, g.prefix, g.suffix), box.left, (if (up) py(0) + 8 * u else py(0) - 5 * u), 5 * u, withAlpha(ink, 0.6f * a), room = 40 * u)
        }
    }

    /** A title and its items, each big line arriving when it's named while the ones before it step back. */
    private fun list(c: Canvas, g: Graphic, style: CaptionStyle) {
        val items = Scenes.items(g.label, 5).ifEmpty { listOf("First", "Second", "Third") }
        var y = box.top
        val title = g.prefix.trim()
        if (title.isNotEmpty()) {
            val list = title.split(' ').filter { it.isNotEmpty() }.map { if (style.uppercase) it.uppercase() else it }
            val p = poster(list, box.width(), box.height() * 0.26f, 15 * u, 2, even = true)
            drawPoster(c, p, box.left, y, -1, color = hot) { i -> 110f + i * 70f }
            y += p.height + 7 * u
        }
        // With no title over them the items have the frame to themselves.
        val rowH = min((box.bottom - y) / items.size, (if (title.isEmpty()) 29 else 21) * u)
        if (title.isEmpty()) y = box.centerY() - rowH * items.size / 2
        else y += ((box.bottom - y) - rowH * items.size) * 0.28f
        rows(c, items, box.left, box.right, y, rowH, if (title.isEmpty()) 14 * u else 9.6f * u)
    }

    /** Numbered rows between hairlines, from [top] down. */
    private fun rows(c: Canvas, items: List<String>, l: Float, r: Float, top: Float, rowH: Float, most: Float = 9.6f * u) {
        val numSize = min(rowH * 0.62f, most * 1.25f)
        val numW = numSize * 0.92f
        var size = min(rowH * 0.48f, most)
        // One size for every item: the one the longest needs, over two lines if it must.
        val room = r - l - numW - 1 * u
        val lines = items.map { s ->
            var out = wrap(s, size, room)
            while (out.size > 2 && size > 4.4f * u) { size *= 0.93f; out = wrap(s, size, room) }
            out
        }.let { items.map { s -> wrap(s, size, room).take(2) } }
        val tight = if (lines.any { it.size > 1 }) min(size, rowH * 0.36f) else size
        items.indices.forEach { i ->
            val b = beat(i, 420f + i * 320f)
            val k = Scenes.glide((lt - b) / 460f)
            if (lt < b) return@forEach
            val next = if (i < items.lastIndex) beat(i + 1, 420f + (i + 1) * 320f) else Float.MAX_VALUE
            val dim = 1f - 0.5f * clamp01((lt - next) / 260f)
            val y = top + rowH * i
            line.shader = null; line.strokeWidth = 0.35f * u; line.color = withAlpha(ink, 0.18f)
            c.drawLine(l, y, l + (r - l) * k, y, line)
            c.save()
            c.clipRect(0f, y, w, y + rowH)
            val dy = (1f - k) * rowH * 0.9f
            val mid = y + rowH / 2f + dy
            digits(c, (i + 1).toString(), l, mid + numSize * CAP / 2f, numSize, withAlpha(hot, dim), left = true)
            val ls = lines[i]
            val lh = tight * 1.08f
            ls.forEachIndexed { j, s ->
                heavy(c, s, l + numW, mid + tight * CAP_HEAVY / 2f + (j - (ls.size - 1) / 2f) * lh, tight, withAlpha(ink, dim))
            }
            c.restore()
        }
    }

    /** Two halves slam shut from opposite sides; the bigger amount then pushes the other back. */
    private fun versus(c: Canvas, g: Graphic, k: Float) {
        val names = g.label.split('|').map { it.trim() }
        val a = names.getOrElse(0) { "" }
        val b = names.getOrElse(1) { "" }
        val from = g.fromValue
        val numbers = from != null && (from != 0.0 || g.value != 0.0)
        val sway = Scenes.glide((lt - 760f) / 700f)
        val split = when {
            !numbers || from == g.value -> 0.5f
            g.value > from!! -> lerp(0.5f, 0.41f, sway)
            else -> lerp(0.5f, 0.59f, sway)
        }
        val second = if (hot == ink) mix(bg, ink, 0.12f) else hot
        val onSecond = if (CardColors.light(second)) INK else Color.WHITE
        val slide = 1f - k
        // Side by side on a wide frame, and over the head of a speaker in front of them.
        val across = wide || front
        val room = if (front && wide) w * 0.5f else w
        val edge = if (across) room * split else h * split
        val t0 = if (front) box.top else if (wide) 0f else h * 0.07f
        val b0 = if (front) box.bottom else if (wide) h else h * 0.785f
        // First side: from the top (or the left).
        c.save()
        if (across) { c.translate(-edge * slide, 0f); c.clipRect(0f, 0f, edge + 1f, h) } else { c.translate(0f, -edge * slide); c.clipRect(0f, 0f, w, edge + 1f) }
        paper(c)
        if (across) rect.set(room * 0.05f, t0, edge - room * 0.05f, b0) else rect.set(box.left, t0, box.right, edge)
        side(c, rect, a.ifEmpty { "Before" }, from.takeIf { numbers }, g, ink, 240f)
        c.restore()
        c.save()
        if (across) { c.translate((w - edge) * slide, 0f); c.clipRect(edge, 0f, w, h) } else { c.translate(0f, (h - edge) * slide); c.clipRect(0f, edge, w, h) }
        fill.shader = null; fill.color = second
        c.drawRect(0f, 0f, w, h, fill)
        if (across) rect.set(edge + room * 0.05f, t0, room * 0.95f, b0) else rect.set(box.left, edge, box.right, b0)
        side(c, rect, b.ifEmpty { "After" }, g.value.takeIf { numbers }, g, onSecond, 420f)
        c.restore()
        onHot = onSecond
        // The badge that joins them.
        val vk = Scenes.glide((lt - 420f) / 420f) * clamp01(k * 1.6f - 0.6f)
        if (vk > 0f) {
            val cx = if (across) edge else w / 2f
            val cy = if (front) box.bottom - 5 * u else if (wide) h * 0.5f else edge
            val size = if (front) 6.5f * u else 9 * u
            c.save()
            c.scale(vk, vk, cx, cy)
            fill.color = ink
            c.drawCircle(cx, cy, size, fill)
            heavy(c, "VS", cx, cy + size * 0.78f * CAP_HEAVY / 2f, size * 0.78f, if (CardColors.light(ink)) INK else Color.WHITE, Paint.Align.CENTER)
            c.restore()
        }
    }

    private val sideBox = RectF()

    /** One side of a comparison: its amount big with the name over it, or just the name filling it. */
    private fun side(c: Canvas, r: RectF, name: String, value: Double?, g: Graphic, color: Int, at: Float) {
        sideBox.set(r)
        val list = name.split(' ').filter { it.isNotEmpty() }
        if (value == null) {
            val p = poster(list, sideBox.width(), sideBox.height() * 0.62f, 21 * u, 3)
            drawPoster(c, p, sideBox.centerX(), sideBox.centerY() - p.height / 2, -1, center = true, color = color) { i -> at + i * 90f }
            return
        }
        val end = GraphicDetector.format(value, g.prefix, g.suffix)
        val k = 1f - (1f - clamp01((lt - at) / 900f)).pow(4)
        val now = if (k >= 1f) value else value * k
        val shown = counting(if (value % 1.0 == 0.0) now.roundToLongSafe().toDouble() else now, end, g.prefix, g.suffix)
        val size = min(sideBox.width() * 0.9f / widest(0.0, value, end, g.prefix, g.suffix) * 100f, min(sideBox.height() * 0.55f, 34 * u))
        val nameSize = 6.2f * u
        val total = nameSize + 4.5f * u + size * CAP
        val top = sideBox.centerY() - total / 2
        val a = easeOutCubic((lt - at) / 360f)
        label(c, name.uppercase(), sideBox.centerX(), top + nameSize * 0.8f, nameSize, withAlpha(color, 0.72f * a), Paint.Align.CENTER, sideBox.width())
        digits(c, shown, sideBox.centerX(), top + total, size, withAlpha(color, a))
    }

    /** The quote, faint at first, filling in word by word as it's said. */
    private fun quote(c: Canvas, g: Graphic) {
        val list = Scenes.parts(g).ifEmpty { listOf("Your", "quote") }
        val name = g.prefix.trim()
        val markH = (if (front) 12 else 15) * u
        val p = poster(list, box.width(), box.height() * (if (name.isEmpty()) 0.72f else if (front) 0.5f else 0.62f), (if (front) 12f else 15.5f) * u, 8, even = true)
        val total = markH + p.height + if (name.isEmpty()) 0f else 13 * u
        val top = box.centerY() - total / 2
        // The mark is drawn, not typed, so it looks the same with every font.
        val mk = Scenes.glide((lt - 60f) / 460f)
        fill.shader = null; fill.color = withAlpha(hot, mk)
        c.save()
        c.translate(0f, (1f - mk) * 5 * u)
        mark(c, box.left + if (rtl(g.label)) box.width() - 17 * u else 0f, top, 7.4f * u)
        c.restore()
        for ((i, wd) in p.words.withIndex()) {
            val b = beat(i, 150f + i * 75f)
            val k = easeOutCubic((lt - b) / 260f)
            val a = (0.16f * easeOutCubic((lt - 80f) / 300f)).let { it + (1f - it) * k }
            drawWord(c, wd, p, wordX(p, wd, box.left, false), top + markH + wd.baseline - 0.7f * u * (1f - k), withAlpha(ink, a))
        }
        if (name.isNotEmpty()) {
            val nk = easeOutCubic((lt - 380f) / 420f)
            val y = top + markH + p.height + 8 * u
            line.shader = null; line.color = withAlpha(hot, nk); line.strokeWidth = 0.9f * u
            c.drawLine(box.left, y, box.left + 9 * u * nk, y, line)
            label(c, name, box.left + 13 * u, y + 5.4f * u * 0.35f, 5.4f * u, withAlpha(ink, 0.8f * nk), room = box.width() - 14 * u)
        }
    }

    /** Two heavy quotation marks, [s] tall each. */
    private fun mark(c: Canvas, x: Float, y: Float, s: Float) {
        for (i in 0..1) {
            val l = x + i * s * 1.12f
            path.reset()
            path.addRoundRect(l, y + s * 0.34f, l + s * 0.86f, y + s * 1.1f, s * 0.2f, s * 0.2f, Path.Direction.CW)
            c.drawPath(path, fill)
            path.reset()
            path.moveTo(l, y + s * 0.62f)
            path.quadTo(l + s * 0.02f, y + s * 0.08f, l + s * 0.62f, y)
            path.lineTo(l + s * 0.70f, y + s * 0.18f)
            path.quadTo(l + s * 0.42f, y + s * 0.26f, l + s * 0.40f, y + s * 0.5f)
            path.lineTo(l + s * 0.4f, y + s * 0.7f)
            path.close()
            c.drawPath(path, fill)
        }
    }

    /** The speaker in a card, with a title and up to three points in the space that opens up. */
    private fun withYou(c: Canvas, g: Graphic, k: Float, style: CaptionStyle, caption: RenderGroup?, t: Long) {
        if (k <= 0.001f) return
        val aspect = w / h
        val card = Scenes.cardAt(aspect, k)
        val rad = 5.5f * u * k
        rect.set(card.l * w, card.t * h, card.r * w, card.b * h)
        c.save()
        path.reset()
        path.addRoundRect(rect, rad, rad, Path.Direction.CW)
        c.clipOutPath(path)
        paper(c)
        // An accent sheet behind the card, turned a touch, so the picture looks laid on the page.
        val sheet = clamp01((k - 0.55f) / 0.45f)
        if (sheet > 0f) {
            c.save()
            c.rotate(-2.6f * sheet, rect.centerX(), rect.centerY())
            fill.shader = null; fill.color = withAlpha(if (hot == ink) mix(bg, ink, 0.3f) else hot, sheet)
            c.drawRoundRect(rect, rad, rad, fill)
            c.restore()
        }
        val gone = clamp01((k - 0.35f) / 0.5f)
        val end = Scenes.cardRect(aspect)
        val list = Scenes.items(g.label, 3)
        val title = g.prefix.trim().ifEmpty { if (list.isEmpty()) "Your idea" else "" }
        if (wide) box.set(w * 0.06f, h * 0.12f, end.l * w - w * 0.05f, h * 0.88f) else box.set(w * 0.08f, h * 0.085f, w * 0.92f, end.t * h - 6 * u)
        if (gone > 0f) {
            c.saveLayerAlpha(0f, 0f, w, h, (gone * 255).toInt())
            val words = title.split(' ').filter { it.isNotEmpty() }.map { if (style.uppercase) it.uppercase() else it }
            val room = if (list.isEmpty()) box.height() else box.height() * 0.42f
            val p = if (words.isEmpty()) null else poster(words, box.width(), room, if (list.isEmpty()) 21 * u else 13 * u, if (list.isEmpty()) 4 else 2, even = list.isNotEmpty())
            val rowH = if (list.isEmpty()) 0f else min((box.height() - (p?.height ?: 0f) - 4 * u) / list.size, 15 * u)
            val total = (p?.height ?: 0f) + (if (list.isEmpty()) 0f else rowH * list.size + if (p != null) 4 * u else 0f)
            var y = if (wide || list.isEmpty()) box.centerY() - total / 2 else box.bottom - total
            if (p != null) {
                drawPoster(c, p, box.left, y, if (list.isEmpty()) strongest(words) else -1) { i -> 260f + i * 85f }
                y += p.height + 4 * u
            }
            if (list.isNotEmpty()) rows(c, list, box.left, box.right, y, rowH)
            c.restore()
        }
        c.restore()
        // The words being said, on the card itself.
        if (caption != null && k > 0.6f) {
            text.setShadowLayer(2.2f * u, 0f, 0.4f * u, withAlpha(Color.BLACK, 0.85f))
            captionLine(c, caption, t, rect.bottom - 7 * u, Color.WHITE, clamp01((k - 0.6f) / 0.4f), rect.width() * 0.86f, rect.centerX())
            text.clearShadowLayer()
        }
    }

    // ------------------------------------------------------------------ the line being said

    /** The caption while a scene is up: one quiet line, the word being said at full strength. */
    private fun captionLine(c: Canvas, g: RenderGroup, t: Long, y: Float, color: Int, a: Float, room: Float = box.width(), cx: Float = w / 2f) {
        val words = g.words
        if (words.isEmpty()) return
        var size = 5.4f * u
        fun total(): Float { text.textSize = size; return words.sumOf { text.also { p -> p.typeface = small(it.text) }.measureText(it.text).toDouble() }.toFloat() + size * 0.28f * (words.size - 1) }
        text.letterSpacing = 0f
        var full = total()
        if (full > room) { size *= room / full; full = total() }
        val rtl = g.rtl
        var x = if (rtl) cx + full / 2 else cx - full / 2
        text.textAlign = Paint.Align.LEFT
        for (word in words) {
            text.typeface = small(word.text)
            val ww = text.measureText(word.text)
            if (rtl) x -= ww
            text.color = withAlpha(color, a * if (t >= word.startMs) 1f else 0.5f)
            c.drawText(word.text, x, y, text)
            x += if (rtl) -size * 0.28f else ww + size * 0.28f
        }
    }

    // ------------------------------------------------------------------ type

    private class PosterWord(val s: String, val x: Float, val width: Float, val baseline: Float, val size: Float, val line: Int)
    private class Poster(val words: List<PosterWord>, val lineWidths: List<Float>, val width: Float, val height: Float, val rtl: Boolean)
    private data class PosterKey(val words: List<String>, val w: Float, val h: Float, val max: Float, val lines: Int, val even: Boolean)

    private val posters = object : LinkedHashMap<PosterKey, Poster>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<PosterKey, Poster>?) = size > 32
    }

    /**
     * Sets [words] like a poster: broken into lines that each fill [bw], the sizes following from that
     * ([even] keeps one size). Picks the break that makes the smallest line as big as possible in [bh].
     */
    private fun poster(words: List<String>, bw: Float, bh: Float, maxSize: Float, maxLines: Int, even: Boolean = false): Poster =
        posters.getOrPut(PosterKey(words, bw, bh, maxSize, maxLines, even)) {
            val rtl = words.any { rtl(it) }
            text.letterSpacing = TIGHT; text.textSize = 100f
            val unit = words.map { text.typeface = face(it); text.letterSpacing = if (rtl(it)) 0f else TIGHT; text.measureText(it) / 100f }
            val lead = if (rtl) 1.75f else if (words.any { Transliterator.hasDevanagari(it) }) 1.28f else 0.98f
            fun lineWidth(a: Int, b: Int) = (a until b).sumOf { unit[it].toDouble() }.toFloat() + GAP * (b - a - 1)
            fun sizes(cuts: List<Int>): FloatArray {
                val s = FloatArray(cuts.size - 1) { min(bw / lineWidth(cuts[it], cuts[it + 1]).coerceAtLeast(0.01f), maxSize) }
                val low = s.min()
                // Lines may differ, but not so much that a short word shouts down the rest.
                for (i in s.indices) s[i] = if (even) low else min(s[i], low * 2.1f)
                val tall = s.sum() * lead
                if (tall > bh) for (i in s.indices) s[i] *= bh / tall
                return s
            }
            val n = words.size
            var best: List<Int> = listOf(0, n)
            var bestScore = -1f
            fun rate(cuts: List<Int>) {
                val s = sizes(cuts)
                val score = s.min() * 1.0f + s.sum() * lead / bh * 0.12f * maxSize - if (cuts.size > 2 && n > 3 && cuts[cuts.size - 1] - cuts[cuts.size - 2] == 1 && words.last().length < 4) maxSize * 0.05f else 0f
                if (score > bestScore) { bestScore = score; best = cuts }
            }
            if (n <= 10) {
                for (mask in 0 until (1 shl (n - 1).coerceAtLeast(0))) {
                    if (Integer.bitCount(mask) >= maxLines) continue
                    rate(buildList { add(0); for (i in 0 until n - 1) if (mask shr i and 1 == 1) add(i + 1); add(n) })
                }
            } else {
                // Long text: fill lines up to a target width, for a range of targets.
                val all = lineWidth(0, n)
                for (lines in 2..maxLines) for (slack in 0..4) {
                    val target = all / lines * (1f + slack * 0.07f)
                    val cuts = mutableListOf(0)
                    for (i in 1 until n) if (lineWidth(cuts.last(), i + 1) > target && cuts.last() < i) cuts += i
                    cuts += n
                    if (cuts.size - 1 <= maxLines) rate(cuts)
                }
                if (bestScore < 0f) best = List(maxLines + 1) { it * n / maxLines }
            }
            val s = sizes(best)
            val out = ArrayList<PosterWord>(n)
            val widths = ArrayList<Float>()
            var y = 0f
            for (l in s.indices) {
                val total = lineWidth(best[l], best[l + 1]) * s[l]
                widths += total
                val base = y + s[l] * (if (rtl) 1.15f else if (lead > 1.2f) 0.98f else 0.86f)
                var x = if (rtl) total else 0f
                for (i in best[l] until best[l + 1]) {
                    val ww = unit[i] * s[l]
                    if (rtl) x -= ww
                    out += PosterWord(words[i], x, ww, base, s[l], l)
                    x += if (rtl) -GAP * s[l] else ww + GAP * s[l]
                }
                y += s[l] * lead
            }
            Poster(out, widths, bw, y, rtl)
        }

    private fun wordX(p: Poster, wd: PosterWord, x: Float, center: Boolean): Float = when {
        center -> x - p.lineWidths[wd.line] / 2 + wd.x
        p.rtl -> x + p.width - p.lineWidths[wd.line] + wd.x
        else -> x + wd.x
    }

    /** Draws [p] with each word rising out of its line at [at]; the word [key] is set apart. */
    private inline fun drawPoster(c: Canvas, p: Poster, x: Float, top: Float, key: Int, center: Boolean = false, color: Int = ink, at: (Int) -> Float) {
        for ((i, wd) in p.words.withIndex()) {
            val since = lt - at(i)
            if (since < 0f) continue
            val k = Scenes.glide(since / 480f)
            val wx = wordX(p, wd, x, center)
            val base = top + wd.baseline
            val hi = i == key
            val plate = hi && hot == ink
            val up = wd.size * (if (p.rtl) 1.2f else 0.92f)
            val down = wd.size * (if (p.rtl) 0.65f else 0.26f)
            c.save()
            // The window it rises through; wide enough for letters that lean out.
            c.clipRect(wx - wd.size * 0.12f, base - up, wx + wd.width + wd.size * 0.12f, base + down)
            if (plate) {
                // On a background that already is the accent, the strong word sits on a bar that wipes in.
                fill.shader = null; fill.color = ink
                val r = wd.size * 0.12f
                rect.set(wx - wd.size * 0.07f, base - wd.size * 0.80f, wx - wd.size * 0.07f + (wd.width + wd.size * 0.14f) * Scenes.glide(since / 380f), base + wd.size * 0.13f)
                c.drawRoundRect(rect, r, r, fill)
            }
            val tint = if (plate) bg else if (hi) hot else color
            drawWord(c, wd, p, wx, base + (1f - k) * (up + down) * 0.9f, tint)
            c.restore()
        }
    }

    private fun drawWord(c: Canvas, wd: PosterWord, p: Poster, x: Float, y: Float, color: Int) {
        text.typeface = face(wd.s)
        text.letterSpacing = if (rtl(wd.s)) 0f else TIGHT
        text.textSize = wd.size
        text.textAlign = Paint.Align.LEFT
        text.color = color
        c.drawText(wd.s, x, y, text)
    }

    /** The word to set apart: an amount or a strong word if there is one, else the longest. */
    private fun strongest(words: List<String>): Int {
        if (words.size < 2) return -1
        val hit = words.indexOfFirst { ViralMotion.isImpact(it) }
        return if (hit >= 0) hit else words.indices.maxByOrNull { words[it].length } ?: -1
    }

    private fun heavy(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align = Paint.Align.LEFT) {
        text.typeface = face(s); text.letterSpacing = if (rtl(s)) 0f else TIGHT; text.textSize = size
        text.textAlign = align; text.color = color
        c.drawText(s, x, y, text)
    }

    /** Small semibold text, made smaller if it's wider than [room]. */
    private fun label(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align = Paint.Align.LEFT, room: Float = Float.MAX_VALUE) {
        text.typeface = small(s); text.letterSpacing = 0.01f; text.textSize = size
        val need = text.measureText(s)
        if (need > room) text.textSize = size * room / need
        text.textAlign = align; text.color = color
        c.drawText(s, x, y, text)
    }

    private fun wrap(s: String, size: Float, room: Float): List<String> {
        text.typeface = face(s); text.letterSpacing = if (rtl(s)) 0f else TIGHT; text.textSize = size
        val out = mutableListOf<String>()
        var cur = ""
        for (w in s.split(' ').filter { it.isNotEmpty() }) {
            val next = if (cur.isEmpty()) w else "$cur $w"
            if (cur.isEmpty() || text.measureText(next) <= room) cur = next else { out += cur; cur = w }
        }
        if (cur.isNotEmpty()) out += cur
        // A single word wider than the row still counts as too big.
        if (out.any { text.measureText(it) > room }) out += ""
        return if (out.size > 1 && out.last().isEmpty() && size <= 4.4f * u) out.dropLast(1) else out
    }

    // Digits all take the same width, so a number doesn't shiver while it counts.
    private fun digitsWidth(s: String, size: Float): Float {
        text.typeface = fonts.display; text.letterSpacing = 0f; text.textSize = size
        val cell = text.measureText("0")
        return s.sumOf { (if (it.isDigit()) cell else text.measureText(it.toString())).toDouble() }.toFloat()
    }

    /** The amount on its way to [end], without decimals the last one doesn't have ("$42K" before "$50K", not "$42.3K"). */
    private fun counting(now: Double, end: String, prefix: String, suffix: String): String {
        val s = GraphicDetector.format(now, prefix, suffix)
        return if ('.' in end) s else s.replace(DECIMALS, "")
    }

    /** The widest the amount gets while it counts, at size 100: "$850K" is wider than the "$1M" it ends on. */
    private fun widest(from: Double, to: Double, end: String, prefix: String, suffix: String): Float {
        var most = digitsWidth(end, 100f)
        for (i in 0..12) most = maxOf(most, digitsWidth(counting(from + (to - from) * i / 12.0, end, prefix, suffix), 100f))
        return most
    }

    private fun digits(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, left: Boolean = false) {
        val total = digitsWidth(s, size)
        val cell = text.measureText("0")
        text.color = color
        text.textAlign = Paint.Align.CENTER
        var at = if (left) x else x - total / 2
        for (ch in s) {
            val one = ch.toString()
            val cw = if (ch.isDigit()) cell else text.measureText(one)
            c.drawText(one, at + cw / 2, y, text)
            at += cw
        }
    }

    private fun beat(i: Int, usual: Float): Float = beats.getOrNull(i)?.let { it * speed } ?: usual

    private fun face(s: String): Typeface = when {
        Transliterator.hasArabicScript(s) || Transliterator.hasDevanagari(s) -> fonts.forText(CaptionFont.GEIST_BLACK, s)
        else -> fonts.hook
    }
    private fun small(s: String): Typeface = when {
        Transliterator.hasArabicScript(s) || Transliterator.hasDevanagari(s) -> fonts.forText(CaptionFont.GEIST_BLACK, s)
        else -> fonts.watermark
    }
    private fun rtl(s: String) = Transliterator.hasArabicScript(s)

    private fun Double.roundToLongSafe(): Long = if (isNaN()) 0L else Math.round(this)

    private fun luma(c: Int): Float = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
    private fun saturation(c: Int): Float {
        val hi = maxOf(Color.red(c), Color.green(c), Color.blue(c)); val lo = minOf(Color.red(c), Color.green(c), Color.blue(c))
        return if (hi == 0) 0f else (hi - lo) / hi.toFloat()
    }
    /** How far apart two colours look, 0 (same) to 1. */
    private fun distance(a: Int, b: Int): Float = maxOf(
        abs(luma(a) - luma(b)),
        (abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))) / 765f,
    )
    private fun mix(a: Int, b: Int, k: Float): Int {
        fun ch(x: Int, y: Int) = (x + (y - x) * k).roundToInt().coerceIn(0, 255)
        return Color.rgb(ch(Color.red(a), Color.red(b)), ch(Color.green(a), Color.green(b)), ch(Color.blue(a), Color.blue(b)))
    }

    private companion object {
        const val OPAQUE = 0xFF000000.toInt()
        const val NIGHT = 0xFF101013.toInt()
        const val PAPER = 0xFFF7F4EF.toInt()
        const val INK = 0xFF121215.toInt()
        const val ACCENT = 0xFFF04E23.toInt()
        /** Stands in for a pale accent on a light background. */
        const val DEEP = 0xFFE5361A.toInt()
        const val COUNT_MS = 1150f
        val DECIMALS = Regex("\\.\\d+")
        /** Height of a capital, in ems: the number face and the heavy one. */
        const val CAP = 0.86f
        const val CAP_HEAVY = 0.71f
        const val TIGHT = -0.035f
        /** Space between words, in ems. */
        const val GAP = 0.24f
        val CURVE = floatArrayOf(0f, 0.07f, 0.05f, 0.18f, 0.24f, 0.21f, 0.40f, 0.52f, 0.48f, 0.74f, 1f)
    }
}
