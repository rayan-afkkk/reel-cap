package com.reelcap.app.caption

import android.graphics.BlurMaskFilter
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
import com.reelcap.app.data.CaptionLook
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
data class RenderGraphic(
    val g: Graphic, val startMs: Long, val endMs: Long,
    /** Scenes: when each word or item lands, in ms after [startMs]. */
    val beats: List<Long> = emptyList(),
    /** Scenes: the words on it are the ones being said, so captions stay off it. */
    val spoken: Boolean = false,
)

/**
 * Where the last graphic was drawn, so the editor can hit-test and outline it.
 * [rect] is in the graphic's local layout space around ([cx], [cy]); screen = centre + rotate(scale * (p - centre)).
 * [fit] is how much smaller than its own size it was drawn to stay off the captions.
 */
class GraphicBox(val id: String, val cx: Float, val cy: Float, val rect: RectF, val scale: Float, val rotation: Float, val fit: Float = 1f) {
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

        // The pop-up motion: each one comes out of a soft blur while fading in and settling a touch
        // (no bounce, like a phone notification pulling into focus), and leaves by fading back into a blur.
        const val ENTER_MS = 320f
        const val FADE_MS = 200f
        const val EXIT_MS = 260f
        /** How soft a pop-up starts and ends, in layout units. */
        const val FOCUS_BLUR = 5f
        /** How soft each row of a list or stack starts as it comes in on its own beat. */
        const val ITEM_BLUR = 3.4f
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

    // Time left and total length of the graphic being drawn, for designs with their own exit.
    private var frameLeft = 0L
    private var frameDur = 0L

    // Colours for the current frame, from the project look.
    private var fg = Color.WHITE
    private var panelColor = 0xF2151311.toInt()
    private var acc = Color.WHITE
    private var onAcc = Color.BLACK

    /** The graphic drawn in the last [draw] call, or null. */
    var lastBox: GraphicBox? = null
        private set

    fun clear() { lastBox = null }

    private val titles by lazy { TitleRenderer(fonts) }

    // A phone notification on top at the moment, and how far it's in: what sits behind it steps aside.
    private var over: RectF? = null
    private var overK = 0f

    fun draw(
        canvas: Canvas, w: Int, h: Int, t: Long, list: List<RenderGraphic>, style: CaptionStyle, effects: com.reelcap.app.data.Effects,
        over: RectF? = null, overK: Float = 0f,
    ) {
        lastBox = null
        this.over = over; this.overK = overK
        val on = list.lastOrNull { t >= it.startMs && t < it.endMs && !it.g.isTitle }
        if (on != null) popUp(canvas, w, h, t, on, list, style, effects)
        val title = list.lastOrNull { t >= it.startMs && t < it.endMs && it.g.isTitle } ?: return
        val below = lastBox
        val box = title(canvas, w, h, t, title, style, effects, below?.let { b ->
            val (l, tp) = b.toScreen(b.rect.left, b.rect.top); val (rr, bt) = b.toScreen(b.rect.right, b.rect.bottom)
            RectF(min(l, rr), min(tp, bt), max(l, rr), max(tp, bt))
        })
        if (below == null) lastBox = box
    }

    /** Draws the words above the speaker, unless [taken] (a pop-up on at the same time) is already there. */
    private fun title(canvas: Canvas, w: Int, h: Int, t: Long, r: RenderGraphic, style: CaptionStyle, effects: com.reelcap.app.data.Effects, taken: RectF?): GraphicBox? {
        val g = r.g
        if (g.rows.isEmpty()) return null
        val u = min(w, h * 9 / 16) / 100f
        val userScale = g.scale.coerceIn(0.3f, 4f)
        val tall = titles.height(g) * u
        val (from, to) = PopupSpot.title(style.basePlace.y, effects.headTop, effects.headBottom, if (style.look?.word == CaptionLook.SPOKEN) PopupSpot.SMALL_CAPTION else PopupSpot.CAPTION_HALF)
        // Shrinks a little to stay off the face; further than that it gets hard to read.
        val fit = if (g.y >= 0f) 1f else ((to - from) * h / tall).coerceIn(PopupSpot.MIN_FIT, 1f)
        val size = fit * userScale
        val free = ((to - from) * h - tall * fit).coerceAtLeast(0f)
        // Every title starts at the same height, so the first row doesn't jump from one to the next.
        val top = if (g.y >= 0f) g.y * h - tall * size / 2 else from * h + min(free * 0.4f, 0.03f * h) - tall * fit * (userScale - 1f) / 2
        val cx = if (g.x >= 0f) g.x * w else w / 2f
        val cy = top + tall * size / 2
        val area = RectF(cx - 43 * u * size, top, cx + 43 * u * size, top + tall * size)
        val out = clamp01((r.endMs - t) / TitleRenderer.EXIT_MS) * aside(area)
        if (out <= 0f || taken != null && RectF.intersects(taken, area)) return null
        canvas.save()
        canvas.rotate(g.rotation, cx, cy)
        val drawn = titles.draw(canvas, cx, top, u, size, t - r.startMs, g, r.beats, g.tint ?: titleColor(style.highlightColor), out)
        canvas.restore()
        // The outline works from the size it would have at 1, around its centre.
        val halfW = drawn.width() / 2 / size; val halfH = drawn.height() / 2 / size
        return GraphicBox(g.id, cx, cy, RectF(cx - halfW, cy - halfH, cx + halfW, cy + halfH), size, g.rotation, fit)
    }

    /** How much of something in [area] still shows: all of it, unless a notification is on its way over it. */
    private fun aside(area: RectF): Float = if (over?.let { RectF.intersects(it, area) } == true) 1f - overK else 1f

    /** The captions' highlight colour, unless it's white too and the big row would look like the others. */
    private fun titleColor(highlight: Int): Int {
        val c = highlight or 0xFF000000.toInt()
        return if (min(Color.red(c), min(Color.green(c), Color.blue(c))) > 215) 0xFFFFD42E.toInt() else c
    }

    private fun popUp(canvas: Canvas, w: Int, h: Int, t: Long, r: RenderGraphic, list: List<RenderGraphic>, style: CaptionStyle, effects: com.reelcap.app.data.Effects) {
        // The animation clock runs at the graphic's own speed. A chart's second amount stays on its word.
        val sp = r.g.animSpeed.coerceIn(0.25f, 4f)
        val g = if (sp == 1f || r.g.revealMs <= 0) r.g else r.g.copy(revealMs = (r.g.revealMs * sp).toLong())
        val u = min(w, h * 9 / 16) / 100f
        val lt = ((t - r.startMs) * sp).toLong()
        val left = ((r.endMs - t) * sp).toLong()
        frameLeft = left
        frameDur = ((r.endMs - r.startMs) * sp).toLong()
        val design = designOf(g)
        // Glass pills pull their own focus pill by pill; every other design comes in and goes out as a whole.
        val calm = g.live == null && g.type == GraphicType.TOPIC && (design == 0 || design == 1)
        val inK = easeOutCubic(lt / ENTER_MS)
        val outK = clamp01(1f - left / EXIT_MS)
        val fadeIn = clamp01(lt / FADE_MS)
        val alpha = if (calm) 1f else min(1f - (1f - fadeIn) * (1f - fadeIn), 1f - outK)
        if (alpha <= 0.01f) return
        val pop = if (calm) 1f else (0.95f + 0.05f * inK) * (1f - 0.03f * outK)
        val rise = if (calm) 0f else ((1f - inK) * 2.5f - outK * 1.5f) * u
        sharp = hasEmoji(g.label)
        frameBlur = if (calm) 0f else max(1f - inK, outK) * FOCUS_BLUR * u

        // Graphics sit away from the captions.
        val defaultCy = PopupSpot.y(style.basePlace.y, effects.headTop, effects.headBottom)
        val cx = if (g.x >= 0f) g.x * w else w / 2f
        setLook(resolveLook(effects.graphicLook, list), style.highlightColor)
        if (g.live == null && g.type == GraphicType.TEXT && design == 4) {
            // A full-screen card covers the whole frame, so it skips the pop-up placement.
            fullCard(canvas, w, h, u, lt, left, g)
            lastBox = GraphicBox(g.id, w / 2f, h / 2f, RectF(0f, 0f, w.toFloat(), h.toFloat()), 1f, 0f)
            return
        }

        val userScale = g.scale.coerceIn(0.3f, 4f)
        var cy = g.y * h
        var fit = 1f
        // A stack of notes that would run over the speaker's face shows fewer of them.
        noteLimit = if (g.type == GraphicType.TOPIC && design == 1) 4 else 3
        if (g.live == null && g.type == GraphicType.TOPIC && (design == 1 || design == 6)) {
            while (noteLimit > 1) {
                val (above, below) = reach(g, w, h, u, design, CARD_SCALE)
                if (PopupSpot.hasRoom(defaultCy, (above + below) / h, style.basePlace.y, effects.headTop, effects.headBottom)) break
                noteLimit--
            }
        }
        if (g.y < 0f) {
            val (above, below) = reach(g, w, h, u, design, CARD_SCALE * userScale)
            val spot = PopupSpot.fit(defaultCy, above / h, below / h, style.basePlace.y, effects.headTop, effects.headBottom)
            cy = spot[0] * h
            fit = spot[1]
        }
        val size = CARD_SCALE * userScale * fit
        val seen = if (over == null || overK <= 0f) 1f else reach(g, w, h, u, design, size).let { (above, below) -> aside(RectF(cx - 1f, cy - above, cx + 1f, cy + below)) }
        // Glass pills have no see-through state of their own.
        if (seen <= 0f || calm && seen < 0.5f) return
        canvas.save()
        canvas.translate(0f, rise)
        canvas.rotate(g.rotation, cx, cy)
        canvas.scale(pop * size, pop * size, cx, cy)
        bounds.setEmpty()
        soften(frameBlur)
        paint(canvas, cx, cy, u, lt, g, design, alpha * seen)
        soften(0f)
        canvas.restore()
        if (!bounds.isEmpty) lastBox = GraphicBox(g.id, cx, cy, RectF(bounds), size, g.rotation, fit)
    }

    private val liveRenderer by lazy { LivePopupRenderer(fonts) }

    private fun paint(canvas: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, design: Int, alpha: Float) {
        g.live?.let { d ->
            // Its sizes are hundredths of the frame, so the card scale is taken back out.
            liveRenderer.draw(canvas, cx, cy, u / CARD_SCALE, lt, g, d, alpha, blurOf(frameBlur), LivePopupRenderer.Colors(brand, contrastOn(brand), panelColor, fg, acc, contrastOn(acc)), ::record)
            return
        }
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
                3 -> stepLabel(canvas, cx, cy, u, lt, g, alpha)
                else -> step(canvas, cx, cy, u, lt, g, alpha)
            }
            GraphicType.CALLOUT -> when (design) {
                1 -> highlight(canvas, cx, cy, u, lt, g, alpha)
                2 -> bubble(canvas, cx, cy, u, lt, g, alpha)
                else -> callout(canvas, cx, cy, u, lt, g, alpha)
            }
            GraphicType.TEXT -> when (design) {
                3 -> heading(canvas, cx, cy, u, lt, g, alpha)
                5 -> promptWindow(canvas, cx, cy, u, lt, g, alpha)
                com.reelcap.app.data.NOTICE_DESIGN -> Unit // drawn by NoticeRenderer
                com.reelcap.app.data.STICKER_DESIGN -> sticker(canvas, cx, cy, u, lt, g, alpha)
                else -> freeText(canvas, cx, cy, u, g, alpha, design)
            }
            GraphicType.COMPARE -> when (design) {
                1 -> beforeAfter(canvas, cx, cy, u, lt, g, alpha)
                2 -> compareBars(canvas, cx, cy, u, lt, g, alpha)
                else -> versus(canvas, cx, cy, u, lt, g, alpha)
            }
            GraphicType.RATING -> when (design) {
                1 -> score(canvas, cx, cy, u, lt, g, alpha)
                2 -> meter(canvas, cx, cy, u, lt, g, alpha)
                else -> stars(canvas, cx, cy, u, lt, g, alpha)
            }
            GraphicType.SOCIAL -> when (design) {
                1 -> likes(canvas, cx, cy, u, lt, g, alpha)
                2 -> views(canvas, cx, cy, u, lt, g, alpha)
                else -> followers(canvas, cx, cy, u, lt, g, alpha)
            }
            GraphicType.LIST -> when (design) {
                1 -> listPills(canvas, cx, cy, u, lt, g, alpha)
                2 -> listCard(canvas, cx, cy, u, lt, g, alpha, numbered = true)
                3 -> tickList(canvas, cx, cy, u, lt, g, alpha)
                else -> listCard(canvas, cx, cy, u, lt, g, alpha, numbered = false)
            }
            GraphicType.CTA -> when (design) {
                1 -> ctaSubscribe(canvas, cx, cy, u, lt, g, alpha)
                2 -> ctaSave(canvas, cx, cy, u, lt, g, alpha)
                else -> ctaFollow(canvas, cx, cy, u, lt, g, alpha)
            }
            GraphicType.QUOTE -> when (design) {
                1 -> quoteBig(canvas, cx, cy, u, lt, g, alpha)
                2 -> quotePost(canvas, cx, cy, u, lt, g, alpha)
                else -> quoteCard(canvas, cx, cy, u, lt, g, alpha)
            }
            GraphicType.TOPIC -> when (design) {
                1 -> topicBurst(canvas, cx, cy, u, lt, g)
                2 -> topicPop(canvas, cx, cy, u, lt, g, alpha)
                3 -> topicSticker(canvas, cx, cy, u, lt, g, alpha)
                4 -> topicTag(canvas, cx, cy, u, lt, g, alpha)
                5 -> topicCard(canvas, cx, cy, u, g, alpha)
                6 -> topicStack(canvas, cx, cy, u, lt, g, alpha)
                else -> topicGlass(canvas, cx, cy, u, lt, g)
            }
            // Scenes take the whole frame and are drawn by SceneRenderer; titles by TitleRenderer, photos by PictureRenderer.
            GraphicType.SCENE, GraphicType.TITLE, GraphicType.IMAGE -> Unit
        }
    }

    // How far a pop-up reaches above and below its centre, in frame pixels. Measured once, on a canvas nobody sees.
    private data class ReachKey(val g: Graphic, val w: Int, val h: Int, val scale: Float, val notes: Int)
    /** How many related notes a topic stack shows. */
    private var noteLimit = 4
    private val reaches = object : LinkedHashMap<ReachKey, FloatArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ReachKey, FloatArray>?) = size > 40
    }
    private val nowhere by lazy { Canvas(android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)) }

    private fun reach(g: Graphic, w: Int, h: Int, u: Float, design: Int, scale: Float): FloatArray = reaches.getOrPut(ReachKey(g, w, h, scale, noteLimit)) {
        val cy = h / 2f
        val left = frameLeft
        frameLeft = frameDur / 2
        bounds.setEmpty()
        nowhere.save()
        paint(nowhere, w / 2f, cy, u, frameDur / 2, g, design, 1f)
        nowhere.restore()
        frameLeft = left
        val out = if (bounds.isEmpty || bounds.top > cy || bounds.bottom < cy) floatArrayOf(0f, 0f) else floatArrayOf((cy - bounds.top) * scale, (bounds.bottom - cy) * scale)
        bounds.setEmpty()
        out
    }

    /** Auto picks a look per project (seeded by its graphics) so videos don't all look the same. */
    private fun resolveLook(look: GraphicLook, list: List<RenderGraphic>): GraphicLook {
        if (look != GraphicLook.AUTO) return look
        val seed = abs((list.firstOrNull()?.g?.id ?: "").hashCode())
        return listOf(GraphicLook.DARK, GraphicLook.LIGHT, GraphicLook.COLOR)[seed % 3]
    }

    private fun designOf(g: Graphic): Int {
        val n = g.type.designs.size
        return when {
            g.design in 0 until n -> g.design
            g.type == GraphicType.TOPIC -> TopicDetector.singleDesign(g.label)
            else -> abs(g.id.hashCode() / 7) % 3
        }
    }

    // The caption highlight colour as picked, for the white cards (which ignore the project look).
    private var brand = 0xFFE0301E.toInt()

    /** Accent tile on a white card: the caption highlight, or red when it's too pale to show on white. */
    private fun cardAccent(): Int {
        val luma = (0.299f * Color.red(brand) + 0.587f * Color.green(brand) + 0.114f * Color.blue(brand)) / 255f
        return if (luma > 0.85f) 0xFFE0301E.toInt() else brand
    }

    private fun setLook(look: GraphicLook, accent: Int) {
        brand = accent or 0xFF000000.toInt()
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

    // How soft the whole graphic is this frame (entering or leaving), in layout units.
    private var frameBlur = 0f
    /** This graphic has an emoji: a blurred one is drawn as a plain white shape, so it comes in sharp. */
    private var sharp = false

    private fun hasEmoji(s: String): Boolean {
        for (ch in s) if (ch.isSurrogate() || ch in '\u2600'..'\u27BF' || ch in '\u2B00'..'\u2BFF' || ch == '\uFE0F') return true
        return false
    }

    private val softPaints by lazy { arrayOf(card, border, fill, shade, text, line, iconPaint) }

    /** Blurs everything drawn with the shared paints by [px] (0 = sharp). Android 8 preview only fades. */
    private fun soften(px: Float) {
        val f = blurOf(px)
        for (p in softPaints) p.maskFilter = f
    }

    /**
     * One row of a list or stack coming in on its own beat: it sharpens out of a blur as [k] runs 0..1,
     * on top of whatever blur the whole graphic has this frame.
     */
    private inline fun focus(k: Float, u: Float, block: () -> Unit) {
        soften(max(frameBlur, (1f - clamp01(k)) * ITEM_BLUR * u))
        block()
        soften(frameBlur)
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
        text.typeface = if (bold) ownFace ?: fonts.hook else fonts.label
        text.textSize = size
        text.letterSpacing = if (bold) -0.02f else 0.08f
        text.textAlign = align
        text.color = color
        if (shadow) text.setShadowLayer(size * 0.12f, 0f, size * 0.05f, withAlpha(Color.BLACK, 0.6f * Color.alpha(color) / 255f))
        canvas.drawText(s, x, y, text)
        if (shadow) text.clearShadowLayer()
    }

    /** The typeface picked for the text being drawn, instead of the usual one. */
    private var ownFace: android.graphics.Typeface? = null

    private fun measure(s: String, size: Float, bold: Boolean): Float {
        text.typeface = if (bold) ownFace ?: fonts.hook else fonts.label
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
        ownFace = g.font?.let { fonts.forText(it, g.label) }
        val longest = lines.maxBy { measure(it, 9 * u, true) }
        val size = fit(longest, 12.5f * u, 86 * u, true)
        val lh = size * 1.18f
        val widths = lines.map { measure(it, size, true) }
        val maxW = widths.max()
        val totalH = lh * lines.size
        val top = cy - totalH / 2
        val padX = 4 * u
        val padY = 2 * u
        val box = g.tint?.or(0xFF000000.toInt())
        val color = g.ink ?: if (design == 1) box?.let(::contrastOn) ?: fg else Color.WHITE
        when (design) {
            1 -> {
                val usual = panelColor
                if (box != null) panelColor = box
                panel(c, cx - maxW / 2 - padX, top - padY, cx + maxW / 2 + padX, top + totalH + padY, u, a, radius = 4f)
                panelColor = usual
            }
            else -> record(cx - maxW / 2 - padX, top - padY, cx + maxW / 2 + padX, top + totalH + padY)
        }
        lines.forEachIndexed { i, s ->
            val base = top + lh * i + size * 0.92f
            when (design) {
                1 -> label(c, s, cx, base, size, withAlpha(color, a), Paint.Align.CENTER, bold = true)
                2 -> {
                    text.typeface = ownFace ?: fonts.hook; text.textSize = size; text.letterSpacing = -0.02f; text.textAlign = Paint.Align.CENTER
                    text.style = Paint.Style.STROKE; text.strokeWidth = size * 0.16f; text.strokeJoin = Paint.Join.ROUND
                    // The outline contrasts with the letters, so dark words get a white one.
                    text.color = withAlpha(if (contrastOn(color) == Color.WHITE) Color.WHITE else Color.BLACK, a)
                    c.drawText(s, cx, base, text)
                    text.style = Paint.Style.FILL
                    text.color = withAlpha(color, a)
                    c.drawText(s, cx, base, text)
                }
                else -> label(c, s, cx, base, size, withAlpha(color, a), Paint.Align.CENTER, bold = true, shadow = true)
            }
        }
        ownFace = null
    }

    /** An emoji on its own: it springs in and tips from side to side once as it settles. */
    private fun sticker(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val s = g.label.ifBlank { "⭐" }
        text.typeface = fonts.hook; text.letterSpacing = 0f; text.textAlign = Paint.Align.CENTER
        text.textSize = 26 * u
        val w = text.measureText(s)
        if (w > 88 * u) text.textSize *= 88 * u / w
        val size = text.textSize
        val half = min(w, 88 * u) / 2
        val m = text.fontMetrics
        val k = clamp01(lt / 520f)
        // Overshoots a little, then rests.
        val spring = if (k >= 1f) 1f else 1f - (Math.exp(-6.0 * k) * Math.cos(9.0 * k)).toFloat()
        val tip = if (k >= 1f) 0f else (Math.exp(-4.0 * k) * Math.sin(11.0 * k)).toFloat() * 14f
        c.save()
        c.scale(spring, spring, cx, cy)
        c.rotate(tip, cx, cy)
        text.color = withAlpha(Color.WHITE, a)
        c.drawText(s, cx, cy - (m.ascent + m.descent) / 2, text)
        c.restore()
        record(cx - half - u, cy - size * 0.6f, cx + half + u, cy + size * 0.6f)
    }

    // ------------------------------------------------------------------ explainer cards

    /** Paper and ink of the full-screen card, like a printed explainer slide. */
    private val paper = 0xFFF6F1E7.toInt()
    private val ink = 0xFF1C0D09.toInt()

    private fun displayMeasure(s: String, size: Float): Float {
        text.typeface = fonts.display; text.letterSpacing = 0.01f; text.textSize = size
        return text.measureText(s)
    }

    private fun display(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align = Paint.Align.CENTER, shadow: Boolean = false) {
        text.typeface = fonts.display; text.letterSpacing = 0.01f; text.textSize = size
        text.textAlign = align; text.color = color
        if (shadow) text.setShadowLayer(size * 0.1f, 0f, size * 0.04f, withAlpha(Color.BLACK, 0.55f * Color.alpha(color) / 255f))
        c.drawText(s, x, y, text)
        if (shadow) text.clearShadowLayer()
    }

    private fun displayWrap(s: String, size: Float, maxW: Float, maxLines: Int): List<String> {
        val out = mutableListOf<String>()
        var cur = ""
        for (w in s.split(' ', '\n').filter { it.isNotEmpty() }) {
            val next = if (cur.isEmpty()) w else "$cur $w"
            if (displayMeasure(next, size) <= maxW || cur.isEmpty()) cur = next else { out += cur; cur = w }
        }
        if (cur.isNotEmpty()) out += cur
        return if (out.size > maxLines) out.take(maxLines).toMutableList().also { it[maxLines - 1] = it[maxLines - 1] + "…" } else out
    }

    /** Small accent pill with spaced capitals, e.g. "STEP 02 / 06". Returns its height. */
    private fun eyebrow(c: Canvas, s: String, cx: Float, top: Float, u: Float, a: Float, color: Int = hot()): Float {
        val size = 3.3f * u
        text.typeface = fonts.label; text.letterSpacing = 0.18f; text.textSize = size
        val tw = text.measureText(s)
        val ph = size * 2.1f
        rect.set(cx - tw / 2 - 3 * u, top, cx + tw / 2 + 3 * u, top + ph)
        fill.color = withAlpha(color, a)
        c.drawRoundRect(rect, ph / 2, ph / 2, fill)
        text.textAlign = Paint.Align.CENTER; text.color = withAlpha(contrastOn(color), a)
        c.drawText(s, cx, top + ph / 2 + size * 0.36f, text)
        record(rect.left, rect.top, rect.right, rect.bottom)
        return ph
    }

    /** A section heading straight on the video: tall capitals that rise in word by word. */
    private fun heading(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val raw = g.label.ifBlank { "Heading" }.uppercase()
        val ink = g.ink ?: Color.WHITE
        var size = 17 * u
        var lines = displayWrap(raw, size, 84 * u, 3)
        while (lines.size > 2 && size > 11 * u) { size *= 0.9f; lines = displayWrap(raw, size, 84 * u, 3) }
        val lh = size * 1.02f
        val eb = g.prefix.isNotBlank()
        val total = lh * lines.size + if (eb) 9 * u else 0f
        var top = cy - total / 2
        if (eb) top += eyebrow(c, g.prefix.uppercase(), cx, top, u, a * clamp01(lt / 200f)) + 3 * u
        var word = 0
        lines.forEachIndexed { i, ln ->
            val base = top + lh * i + size * 0.88f
            // Each word comes in on its own beat, left to right.
            val words = ln.split(' ')
            val widths = words.map { displayMeasure(it, size) }
            val space = displayMeasure(" ", size)
            val lw = widths.sum() + space * (words.size - 1)
            var x = cx - lw / 2
            words.forEachIndexed { j, wd ->
                val k = easeOutCubic((lt - 80 - word * 70) / 300f)
                if (k > 0f) {
                    c.save()
                    c.translate(0f, (1f - k) * 3 * u)
                    display(c, wd, x, base, size, withAlpha(ink, a * k), Paint.Align.LEFT, shadow = true)
                    c.restore()
                }
                x += widths[j] + space
                word++
            }
            record(cx - lw / 2 - 2 * u, base - size * 0.9f, cx + lw / 2 + 2 * u, base + size * 0.15f)
        }
    }

    /** A full-screen paper card that slides over the video: an optional small line, then big words underlined. */
    private fun fullCard(c: Canvas, w: Int, h: Int, u: Float, lt: Long, left: Long, g: Graphic) {
        val inK = easeOutCubic(lt / 380f)
        val a = (1f - clamp01(1f - left / 260f)) * clamp01(lt / 140f)
        if (a <= 0.01f) return
        soften(0f)
        val dy = (1f - inK) * h * 0.06f
        c.save()
        c.translate(0f, dy)
        card.clearShadowLayer()
        card.color = withAlpha(paper, a)
        c.drawRect(0f, -dy, w.toFloat(), h.toFloat(), card)
        // A fine frame inset from the edge, like the cards in explainer videos.
        border.strokeWidth = 0.35f * u
        border.color = withAlpha(ink, 0.16f * a)
        rect.set(5 * u, 5 * u, w - 5 * u, h - 5 * u)
        c.drawRoundRect(rect, 3 * u, 3 * u, border)
        val cx = w / 2f
        val maxW = min(w.toFloat(), h * 9f / 16f) - 18 * u
        val raw = g.label.ifBlank { "One idea" }
        var size = 20 * u
        var lines = displayWrap(raw, size, maxW, 4)
        while (lines.size > 3 && size > 12 * u) { size *= 0.9f; lines = displayWrap(raw, size, maxW, 4) }
        val lh = size * 1.08f
        val eb = g.prefix.isNotBlank()
        val total = lh * lines.size + (if (eb) 10 * u else 0f) + 6 * u
        var top = h / 2f - total / 2
        if (eb) top += eyebrow(c, g.prefix.uppercase(), cx, top, u, a * clamp01((lt - 120) / 220f)) + 4 * u
        var lastW = 0f
        lines.forEachIndexed { i, ln ->
            val k = easeOutCubic((lt - 160 - i * 110) / 340f)
            if (k <= 0f) return@forEachIndexed
            val base = top + lh * i + size * 0.86f + (1f - k) * 3 * u
            display(c, ln, cx, base, size, withAlpha(ink, a * k))
            lastW = displayMeasure(ln, size)
        }
        // The accent underline draws itself under the last line.
        val uk = easeOutCubic((lt - 260 - lines.size * 110) / 420f)
        if (uk > 0f && lastW > 0f) {
            val y = top + lh * lines.size + 2.5f * u
            line.shader = null
            line.strokeWidth = 1.6f * u
            line.color = withAlpha(hot(), a)
            c.drawLine(cx - lastW / 2, y, cx - lastW / 2 + lastW * uk, y, line)
        }
        c.restore()
    }

    /** A chat window where the words type themselves out, then the send button lights up. */
    private fun promptWindow(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val msg = g.label.ifBlank { "Edit this video for me" }
        val pw = 82 * u
        val size = 4.6f * u
        val rows = wrap(msg, size, pw - 22 * u, false, 4)
        val lh = size * 1.4f
        val barH = 8 * u
        val boxH = lh * rows.size + 8 * u
        val ph = barH + 5 * u + (if (g.prefix.isNotBlank()) 7 * u else 0f) + boxH + 5 * u
        val l = cx - pw / 2; val t = cy - ph / 2
        // Always a white window, like a real app, whatever the project look.
        record(l, t, l + pw, t + ph)
        rect.set(l, t, l + pw, t + ph)
        card.color = withAlpha(Color.WHITE, a)
        card.setShadowLayer(4 * u, 0f, 1.2f * u, withAlpha(Color.BLACK, 0.4f * a))
        c.drawRoundRect(rect, 4.5f * u, 4.5f * u, card)
        card.clearShadowLayer()
        // Title bar: three dots and a hairline.
        for (i in 0 until 3) {
            fill.color = withAlpha(0xFFD5D2CC.toInt(), a)
            c.drawCircle(l + 5 * u + i * 3.6f * u, t + barH / 2 + 0.5f * u, 1.2f * u, fill)
        }
        line.shader = null; line.strokeWidth = 0.25f * u; line.color = withAlpha(0xFF1C0D09.toInt(), 0.08f * a)
        c.drawLine(l, t + barH, l + pw, t + barH, line)
        var y = t + barH + 5 * u
        if (g.prefix.isNotBlank()) {
            label(c, g.prefix, l + 6 * u, y + 3.2f * u, 3.8f * u, withAlpha(0xFF1C0D09.toInt(), 0.85f * a), bold = true)
            y += 7 * u
        }
        // The message box, with the text typing in.
        rect.set(l + 4 * u, y, l + pw - 4 * u, y + boxH)
        fill.color = withAlpha(0xFFF4F1EC.toInt(), a)
        c.drawRoundRect(rect, 3 * u, 3 * u, fill)
        val shown = ((lt - 300) / 32).toInt().coerceIn(0, msg.length)
        var left = shown
        rows.forEachIndexed { i, r ->
            if (left <= 0) return@forEachIndexed
            val part = r.take(left)
            left -= r.length + 1
            text.typeface = fonts.body; text.letterSpacing = 0f; text.textSize = size
            text.textAlign = Paint.Align.LEFT; text.color = withAlpha(0xFF1C0D09.toInt(), a)
            c.drawText(part, l + 7 * u, y + 4 * u + lh * i + size, text)
        }
        // Caret while typing.
        if (shown < msg.length && (lt / 300) % 2 == 0L) {
            val row = rows.indices.firstOrNull { i -> rows.take(i + 1).sumOf { it.length + 1 } >= shown } ?: rows.lastIndex
            val before = shown - rows.take(row).sumOf { it.length + 1 }
            text.typeface = fonts.body; text.textSize = size
            val x = l + 7 * u + text.measureText(rows[row].take(before.coerceAtLeast(0)))
            fill.color = withAlpha(hot(), a)
            c.drawRect(x + 0.3f * u, y + 4 * u + lh * row + size * 0.1f, x + 0.8f * u, y + 4 * u + lh * row + size * 1.15f, fill)
        }
        // Send button: grey while typing, accent once the message is in.
        val done = clamp01((lt - 300 - msg.length * 32L) / 200f)
        val bx = l + pw - 9 * u; val by = y + boxH - 5 * u
        val pulse = 1f + 0.12f * sin(clamp01((lt - 300 - msg.length * 32L - 200) / 360f) * Math.PI.toFloat())
        fill.color = withAlpha(if (done > 0.5f) hot() else 0xFFD5D2CC.toInt(), a)
        c.drawCircle(bx, by, 3.2f * u * pulse, fill)
        line.strokeWidth = 0.7f * u; line.color = withAlpha(Color.WHITE, a)
        c.drawLine(bx, by + 1.4f * u, bx, by - 1.4f * u, line)
        c.drawLine(bx - 1.2f * u, by - 0.2f * u, bx, by - 1.4f * u, line)
        c.drawLine(bx + 1.2f * u, by - 0.2f * u, bx, by - 1.4f * u, line)
    }

    /** A checklist whose boxes tick one after another; [Graphic.prefix] is an optional title. */
    private fun tickList(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val list = items(g)
        val size = list.minOf { fit(it, 5 * u, 54 * u, true) }
        val rowH = size * 2.1f
        val title = g.prefix.isNotBlank()
        val pw = 74 * u
        val ph = rowH * list.size + 7 * u + if (title) 9 * u else 0f
        val l = cx - pw / 2; val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a)
        var y0 = t + 3.5f * u
        if (title) {
            label(c, g.prefix, l + 6 * u, y0 + 4.2f * u, 4.4f * u, withAlpha(fg, a), bold = true)
            y0 += 9 * u
        }
        val each = ((g.durationMs - 700) / list.size.coerceAtLeast(1)).coerceIn(220L, 520L)
        list.forEachIndexed { i, s ->
            val k = easeOutCubic((lt - 120 - i * each) / 300f)
            if (k <= 0f) return@forEachIndexed
            val rowCy = y0 + rowH * i + rowH / 2
            val box = 5.2f * u
            val bx = l + 6 * u
            focus(k, u) {
                val tick = easeOutCubic((lt - 260 - i * each) / 260f)
                rect.set(bx, rowCy - box / 2, bx + box, rowCy + box / 2)
                fill.color = withAlpha(hot(), a * tick)
                c.drawRoundRect(rect, 1.4f * u, 1.4f * u, fill)
                border.strokeWidth = 0.5f * u
                border.color = withAlpha(fg, 0.45f * a * k * (1f - tick))
                c.drawRoundRect(rect, 1.4f * u, 1.4f * u, border)
                if (tick > 0f) checkMark(c, rect.centerX(), rect.centerY(), box * 0.62f, withAlpha(contrastOn(hot()), a), tick)
                label(c, s, bx + box + 3.5f * u, rowCy + size * 0.36f, size, withAlpha(fg, a * k * (1f - 0.35f * tick)), bold = true)
            }
        }
    }

    /** "STEP 02 / 06" in a pill with the step's name big under it. */
    private fun stepLabel(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val n = g.value.toInt().coerceAtLeast(1)
        val of = g.fromValue?.toInt()?.takeIf { it >= n }
        val tag = "STEP " + n.toString().padStart(2, '0') + (of?.let { " / " + it.toString().padStart(2, '0') } ?: "")
        val name = g.label.ifBlank { "" }.uppercase()
        val size = if (name.isEmpty()) 0f else min(13 * u, 13 * u * 80 * u / displayMeasure(name, 13 * u).coerceAtLeast(1f))
        val total = 7 * u + if (name.isEmpty()) 0f else 3 * u + size
        val top = cy - total / 2
        eyebrow(c, tag, cx, top, u, a * clamp01(lt / 200f))
        if (name.isNotEmpty()) {
            val k = easeOutCubic((lt - 140) / 320f)
            val base = top + 7 * u + 3 * u + size * 0.88f + (1f - k) * 3 * u
            display(c, name, cx, base, size, withAlpha(Color.WHITE, a * k), shadow = true)
            val nw = displayMeasure(name, size)
            record(cx - nw / 2 - 2 * u, base - size, cx + nw / 2 + 2 * u, base + size * 0.15f)
        }
    }

    // ------------------------------------------------------------------ CALLOUT

    private fun callout(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val s = g.label.ifBlank { "IMPORTANT" }
        val size = fit(s, 7.5f * u, 66 * u, true)
        val tw = measure(s, size, true)
        val bg = if (acc == Color.WHITE || acc == 0xFF111114.toInt()) 0xFFE0301E.toInt() else acc
        c.save()
        c.rotate(-3f, cx, cy)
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

    // ------------------------------------------------------------------ shared bits for the newer types

    /** A colour that pops on the current look (the accent, or brand red when the accent is plain white/ink). */
    private fun hot(): Int = if (acc == Color.WHITE || acc == 0xFF111114.toInt()) 0xFFE0301E.toInt() else acc

    private fun wrap(s: String, size: Float, maxW: Float, bold: Boolean, maxLines: Int): List<String> {
        val out = mutableListOf<String>()
        var cur = ""
        for (w in s.split(' ').filter { it.isNotEmpty() }) {
            val next = if (cur.isEmpty()) w else "$cur $w"
            if (measure(next, size, bold) <= maxW || cur.isEmpty()) cur = next else { out += cur; cur = w }
        }
        if (cur.isNotEmpty()) out += cur
        if (out.size > maxLines) {
            val kept = out.take(maxLines).toMutableList()
            kept[maxLines - 1] = kept[maxLines - 1].trimEnd('.', ',') + "…"
            return kept
        }
        return out
    }

    private fun starPath(p: Path, cx: Float, cy: Float, r: Float) {
        p.reset()
        for (i in 0 until 10) {
            val rr = if (i % 2 == 0) r else r * 0.45f
            val ang = Math.toRadians(-90.0 + i * 36.0)
            val x = cx + (rr * cos(ang)).toFloat(); val y = cy + (rr * sin(ang)).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
    }

    private fun heartPath(p: Path, cx: Float, cy: Float, s: Float) {
        p.reset()
        p.moveTo(cx, cy + s * 0.9f)
        p.cubicTo(cx - s * 1.3f, cy + s * 0.05f, cx - s * 0.95f, cy - s * 0.95f, cx, cy - s * 0.35f)
        p.cubicTo(cx + s * 0.95f, cy - s * 0.95f, cx + s * 1.3f, cy + s * 0.05f, cx, cy + s * 0.9f)
        p.close()
    }

    private fun checkMark(c: Canvas, x: Float, y: Float, s: Float, color: Int, k: Float = 1f) {
        path.reset()
        path.moveTo(x - s * 0.5f, y)
        path.lineTo(x - s * 0.12f, y + s * 0.38f)
        path.lineTo(x + s * 0.55f, y - s * 0.4f)
        val pm = PathMeasure(path, false)
        partial.reset()
        pm.getSegment(0f, pm.length * k, partial, true)
        line.shader = null
        line.strokeWidth = s * 0.22f
        line.color = color
        c.drawPath(partial, line)
    }

    private fun names(g: Graphic, a: String, b: String): Pair<String, String> {
        val parts = g.label.split('|').map { it.trim() }
        return (parts.getOrNull(0)?.takeIf { it.isNotEmpty() } ?: a) to (parts.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: b)
    }

    private fun fmt(v: Double?, g: Graphic): String = v?.let { GraphicDetector.format(it, g.prefix, g.suffix) } ?: ""

    // ------------------------------------------------------------------ COMPARE

    /** Two cards slide in from the sides with a "VS" badge between them. */
    private fun versus(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val (na, nb) = names(g, "THEM", "YOU")
        val cw = 34 * u; val ch = if (g.fromValue != null || g.value != 0.0) 26 * u else 18 * u
        val gap = 5 * u
        val k = easeOutCubic(lt / 380f)
        val off = (1f - k) * 14 * u
        val t = cy - ch / 2
        listOf(Triple(cx - gap / 2 - cw - off, na, g.fromValue), Triple(cx + gap / 2 + off, nb, g.value.takeIf { g.fromValue != null || it != 0.0 })).forEachIndexed { i, (l, name, v) ->
            panel(c, l, t, l + cw, t + ch, u, a)
            if (g.fromValue == null && g.value == 0.0) {
                // Names only: they fill their card, clear of the badge between them.
                val under = 4.5f * u
                val size = fit(name.uppercase(), 7 * u, cw - under - 5 * u, true)
                label(c, name.uppercase(), l + (cw + if (i == 0) -under else under) / 2, t + ch / 2 + size * 0.36f, size, withAlpha(if (i == 1) hot() else fg, a), Paint.Align.CENTER, bold = true)
                return@forEachIndexed
            }
            val nameSize = fit(name.uppercase(), 4.2f * u, cw - 6 * u, false)
            label(c, name.uppercase(), l + cw / 2, t + 7 * u, nameSize, withAlpha(fg, 0.7f * a), Paint.Align.CENTER)
            if (v != null) {
                val vs = fmt(countUp(lt, 0.0, v, delay = 250L + i * 200, dur = 800), g)
                label(c, vs, l + cw / 2, t + ch - 6 * u, fit(vs, 9 * u, cw - 6 * u, true), withAlpha(if (i == 1) hot() else fg, a), Paint.Align.CENTER, bold = true)
            }
        }
        val bk = easeOutCubic((lt - 260) / 300f)
        if (bk > 0f) {
            val r = 6.5f * u * (0.6f + 0.4f * bk)
            fill.color = withAlpha(hot(), a * bk)
            fill.setShadowLayer(2 * u, 0f, 0.6f * u, withAlpha(Color.BLACK, 0.4f * a))
            c.drawCircle(cx, cy, r, fill)
            fill.clearShadowLayer()
            label(c, "VS", cx, cy + 2 * u, 5.5f * u, withAlpha(contrastOn(hot()), a * bk), Paint.Align.CENTER, bold = true)
        }
    }

    /** Before → after on one card, the arrow drawing itself across. */
    private fun beforeAfter(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val (na, nb) = names(g, "BEFORE", "AFTER")
        val pw = 72 * u; val ph = 28 * u
        val l = cx - pw / 2; val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a)
        val colW = (pw - 16 * u) / 2
        val lc = l + 4 * u + colW / 2
        val rc = l + pw - 4 * u - colW / 2
        label(c, na.uppercase(), lc, t + 8 * u, fit(na.uppercase(), 3.6f * u, colW, false), withAlpha(fg, 0.6f * a), Paint.Align.CENTER)
        label(c, nb.uppercase(), rc, t + 8 * u, fit(nb.uppercase(), 3.6f * u, colW, false), withAlpha(hot(), a), Paint.Align.CENTER)
        val va = fmt(g.fromValue, g).ifEmpty { "—" }
        val vb = fmt(countUp(lt, g.fromValue ?: 0.0, g.value, delay = 650, dur = 800), g).ifEmpty { "—" }
        label(c, va, lc, t + ph - 6 * u, fit(va, 8 * u, colW, true), withAlpha(fg, 0.55f * a), Paint.Align.CENTER, bold = true)
        val bk = clamp01((lt - 600) / 200f)
        label(c, vb, rc, t + ph - 6 * u, fit(vb, 9.5f * u, colW, true), withAlpha(fg, a * bk), Paint.Align.CENTER, bold = true)
        // Arrow
        val ak = easeOutCubic((lt - 250) / 420f)
        val ax0 = cx - 4 * u; val ax1 = cx - 4 * u + 8 * u * ak
        line.shader = null; line.strokeWidth = 1.1f * u; line.color = withAlpha(hot(), a)
        c.drawLine(ax0, cy, ax1, cy, line)
        if (ak > 0.9f) {
            c.drawLine(ax1, cy, ax1 - 2.4f * u, cy - 2.4f * u, line)
            c.drawLine(ax1, cy, ax1 - 2.4f * u, cy + 2.4f * u, line)
        }
    }

    /** Two horizontal bars sized by the amounts; the bigger one in the accent. */
    private fun compareBars(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val (na, nb) = names(g, "BEFORE", "AFTER")
        val va = g.fromValue ?: 0.0; val vb = g.value
        val mx = max(max(va, vb), 1e-9)
        val pw = 68 * u; val ph = 32 * u
        val l = cx - pw / 2; val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a)
        val nameW = 20 * u
        listOf(Triple(na, va, 0), Triple(nb, vb, 1)).forEach { (name, v, i) ->
            val rowY = t + 6 * u + i * 12 * u
            label(c, name.uppercase(), l + 5 * u, rowY + 5.5f * u, fit(name.uppercase(), 3.6f * u, nameW - 2 * u, false), withAlpha(fg, 0.75f * a))
            val k = easeOutCubic((lt - 150 - i * 180) / 650f)
            val barL = l + 5 * u + nameW
            val full = pw - 10 * u - nameW - 14 * u
            val bw = max(full * (v / mx).toFloat() * k, 1.5f * u)
            rect.set(barL, rowY + 1.2f * u, barL + bw, rowY + 7.2f * u)
            fill.color = withAlpha(if (v >= mx) hot() else fg, (if (v >= mx) 1f else 0.3f) * a)
            c.drawRoundRect(rect, 3 * u, 3 * u, fill)
            val vs = fmt(v * k, g)
            label(c, vs, rect.right + 2 * u, rowY + 5.8f * u, fit(vs, 4.2f * u, 14 * u, true), withAlpha(fg, a), bold = true)
        }
    }

    // ------------------------------------------------------------------ RATING

    private fun ratingMax(g: Graphic): Double = g.fromValue?.takeIf { it > 0 } ?: if (g.value <= 5.0) 5.0 else 10.0

    /** Five stars filling one by one with the score beside them. */
    private fun stars(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val mx = ratingMax(g)
        val score = (g.value / mx * 5).toFloat().coerceIn(0f, 5f)
        val pw = 70 * u; val ph = if (g.label.isNotBlank()) 26 * u else 19 * u
        val l = cx - pw / 2; val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a)
        val r = 4.2f * u
        val rowY = t + 9.5f * u
        val gold = 0xFFFFC23D.toInt()
        for (i in 0 until 5) {
            val sx = l + 7 * u + i * 9.6f * u
            starPath(path, sx, rowY, r)
            fill.color = withAlpha(fg, 0.16f * a)
            c.drawPath(path, fill)
            val k = easeOutCubic((lt - 150 - i * 120) / 260f)
            val part = (score - i).coerceIn(0f, 1f) * k
            if (part > 0f) {
                c.save()
                c.clipRect(sx - r, rowY - r, sx - r + 2 * r * part, rowY + r)
                fill.color = withAlpha(gold, a)
                c.drawPath(path, fill)
                c.restore()
            }
        }
        val shown = GraphicDetector.format(countUp(lt, 0.0, g.value, delay = 150, dur = 700))
        label(c, shown, l + pw - 5 * u, rowY + 3 * u, 8 * u, withAlpha(fg, a), Paint.Align.RIGHT, bold = true)
        if (g.label.isNotBlank()) label(c, g.label.uppercase(), l + 7 * u - r, t + ph - 4 * u, fit(g.label.uppercase(), 3.4f * u, pw - 10 * u, false), withAlpha(fg, 0.65f * a))
    }

    /** Big "9/10" score. */
    private fun score(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val mx = ratingMax(g)
        val v = GraphicDetector.format(countUp(lt, 0.0, g.value, delay = 120, dur = 700))
        val tail = "/" + GraphicDetector.format(mx)
        val vs = 18 * u; val ts = 8 * u
        val vw = measure(v, vs, true); val tw = measure(tail, ts, true)
        val pw = max(vw + tw + 12 * u, 40 * u)
        val ph = if (g.label.isNotBlank()) 34 * u else 26 * u
        val l = cx - pw / 2; val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a, radius = 7f)
        val x0 = cx - (vw + tw) / 2
        val base = t + 6 * u + vs * 0.78f
        label(c, v, x0, base, vs, withAlpha(hot(), a), bold = true)
        label(c, tail, x0 + vw + 0.5f * u, base, ts, withAlpha(fg, 0.55f * a), bold = true)
        if (g.label.isNotBlank()) label(c, g.label.uppercase(), cx, t + ph - 4.5f * u, fit(g.label.uppercase(), 3.6f * u, pw - 8 * u, false), withAlpha(fg, 0.7f * a), Paint.Align.CENTER)
    }

    /** Ten segments lighting up to the score. */
    private fun meter(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val mx = ratingMax(g)
        val lit = (g.value / mx * 10).toFloat().coerceIn(0f, 10f)
        val pw = 70 * u; val ph = 24 * u
        val l = cx - pw / 2; val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a)
        label(c, g.label.ifBlank { "RATING" }.uppercase(), l + 5 * u, t + 7.5f * u, fit(g.label.ifBlank { "RATING" }.uppercase(), 3.6f * u, pw * 0.6f, false), withAlpha(fg, 0.7f * a))
        val shown = GraphicDetector.format(g.value) + "/" + GraphicDetector.format(mx)
        label(c, shown, l + pw - 5 * u, t + 8 * u, 5 * u, withAlpha(fg, a), Paint.Align.RIGHT, bold = true)
        val segW = (pw - 10 * u - 9 * 1.2f * u) / 10
        for (i in 0 until 10) {
            val sl = l + 5 * u + i * (segW + 1.2f * u)
            rect.set(sl, t + ph - 10 * u, sl + segW, t + ph - 5 * u)
            val k = clamp01((lt - 150 - i * 70) / 160f)
            val on = (lit - i).coerceIn(0f, 1f) * k
            fill.color = withAlpha(fg, 0.14f * a); c.drawRoundRect(rect, 1.2f * u, 1.2f * u, fill)
            if (on > 0f) {
                fill.color = withAlpha(hot(), a * on)
                c.drawRoundRect(rect, 1.2f * u, 1.2f * u, fill)
            }
        }
    }

    // ------------------------------------------------------------------ SOCIAL

    /** Profile chip: avatar, handle, follower count and a Follow button that flips to Following. */
    private fun followers(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val handle = g.label.ifBlank { "@yourname" }
        val pw = 76 * u; val ph = 22 * u
        val l = cx - pw / 2; val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a, radius = 11f)
        val ar = 7 * u
        val acx = l + 4 * u + ar
        fill.color = withAlpha(hot(), a); c.drawCircle(acx, cy, ar, fill)
        val initial = handle.trimStart('@').take(1).uppercase().ifEmpty { "R" }
        label(c, initial, acx, cy + 2.4f * u, 7 * u, withAlpha(contrastOn(hot()), a), Paint.Align.CENTER, bold = true)
        val tx = acx + ar + 3.5f * u
        label(c, handle, tx, cy - 1.2f * u, fit(handle, 4.4f * u, 30 * u, true), withAlpha(fg, a), bold = true)
        val n = GraphicDetector.format(countUp(lt, g.value * 0.6, g.value, delay = 200, dur = 1100)) + " followers"
        label(c, n, tx, cy + 5 * u, fit(n, 3.4f * u, 30 * u, false), withAlpha(fg, 0.65f * a))
        val followed = lt > 1100
        val bw = 20 * u
        rect.set(l + pw - 4 * u - bw, cy - 4.5f * u, l + pw - 4 * u, cy + 4.5f * u)
        val press = if (lt in 950L..1150L) 0.92f else 1f
        c.save(); c.scale(press, press, rect.centerX(), rect.centerY())
        fill.color = withAlpha(if (followed) fg else hot(), (if (followed) 0.16f else 1f) * a)
        c.drawRoundRect(rect, 4.5f * u, 4.5f * u, fill)
        label(c, if (followed) "Following" else "Follow", rect.centerX(), cy + 1.5f * u, fit("Following", 3.6f * u, bw - 3 * u, true), withAlpha(if (followed) fg else contrastOn(hot()), a), Paint.Align.CENTER, bold = true)
        c.restore()
    }

    /** A heart that pops, little hearts floating up, and the like count. */
    private fun likes(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val n = GraphicDetector.format(countUp(lt, g.value * 0.5, g.value, delay = 150, dur = 1100))
        val ns = 9 * u
        val nw = measure(n, ns, true)
        val pw = nw + 26 * u; val ph = 20 * u
        val l = cx - pw / 2; val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a, radius = 10f)
        val hk = CaptionRenderer.popCurve(lt)
        val hx = l + 10 * u
        heartPath(path, hx, cy, 5 * u * hk)
        fill.color = withAlpha(0xFFFF3B5C.toInt(), a)
        c.drawPath(path, fill)
        for (i in 0 until 3) {
            val st = 300L + i * 260
            val p = clamp01((lt - st) / 900f)
            if (p <= 0f || p >= 1f) continue
            heartPath(path, hx + (i - 1) * 3 * u + sin(p * 6f + i) * 1.5f * u, cy - 4 * u - p * 14 * u, 2.2f * u)
            fill.color = withAlpha(0xFFFF3B5C.toInt(), a * (1f - p))
            c.drawPath(path, fill)
        }
        record(l, cy - 20 * u, l + pw, t + ph)
        label(c, n, hx + 7 * u, cy + ns * 0.36f, ns, withAlpha(fg, a), bold = true)
        if (g.label.isNotBlank()) label(c, g.label.uppercase(), cx, t + ph + 5 * u, fit(g.label.uppercase(), 3.6f * u, 70 * u, false), withAlpha(Color.WHITE, a), Paint.Align.CENTER, shadow = true)
    }

    /** Eye icon, view count and a rising arrow. */
    private fun views(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val n = GraphicDetector.format(countUp(lt, 0.0, g.value, delay = 150, dur = 1200))
        val lbl = g.label.ifBlank { "views" }
        val ns = 10 * u
        val nw = measure(n, ns, true)
        val pw = max(nw + 30 * u, 54 * u); val ph = 24 * u
        val l = cx - pw / 2; val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a)
        // Eye
        val ex = l + 9 * u
        path.reset()
        path.moveTo(ex - 5 * u, cy)
        path.quadTo(ex, cy - 5.5f * u, ex + 5 * u, cy)
        path.quadTo(ex, cy + 5.5f * u, ex - 5 * u, cy)
        line.shader = null; line.strokeWidth = 0.9f * u; line.color = withAlpha(fg, a)
        c.drawPath(path, line)
        fill.color = withAlpha(hot(), a); c.drawCircle(ex, cy, 1.9f * u, fill)
        label(c, n, ex + 8 * u, cy + 1 * u, ns, withAlpha(fg, a), bold = true)
        label(c, lbl.lowercase(), ex + 8 * u, cy + 7 * u, fit(lbl.lowercase(), 3.4f * u, pw - 20 * u, false), withAlpha(fg, 0.6f * a))
        // Trend arrow
        val k = easeOutCubic((lt - 500) / 400f)
        if (k > 0f) {
            val ax = l + pw - 6 * u; val ay = cy - 3 * u
            line.color = withAlpha(UP, a * k); line.strokeWidth = 1.1f * u
            c.drawLine(ax - 5 * u, ay + 5 * u, ax, ay, line)
            c.drawLine(ax, ay, ax - 2.6f * u, ay, line)
            c.drawLine(ax, ay, ax, ay + 2.6f * u, line)
        }
    }

    // ------------------------------------------------------------------ LIST

    private fun items(g: Graphic): List<String> =
        g.label.split('\n', ';').map { it.trim() }.filter { it.isNotEmpty() }.take(5).ifEmpty { listOf("First point", "Second point", "Third point") }

    /** Items revealed one after another, with accent dots or numbers. */
    private fun listCard(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float, numbered: Boolean) {
        val list = items(g)
        val size = list.minOf { fit(it, 5 * u, 56 * u, true) }
        val rowH = size * 1.9f
        val pw = 72 * u
        val ph = rowH * list.size + 6 * u
        val l = cx - pw / 2; val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a)
        val each = ((g.durationMs - 600) / list.size.coerceAtLeast(1)).coerceIn(180L, 450L)
        list.forEachIndexed { i, s ->
            val k = easeOutCubic((lt - 120 - i * each) / 320f)
            if (k <= 0f) return@forEachIndexed
            val rowCy = t + 3 * u + rowH * i + rowH / 2 + (1f - k) * 1.5f * u
            val x0 = l + 5 * u
            focus(k, u) {
                if (numbered) {
                    fill.color = withAlpha(hot(), a * k); c.drawCircle(x0 + 3 * u, rowCy, 3 * u, fill)
                    label(c, "${i + 1}", x0 + 3 * u, rowCy + 1.4f * u, 3.8f * u, withAlpha(contrastOn(hot()), a * k), Paint.Align.CENTER, bold = true)
                } else {
                    fill.color = withAlpha(hot(), a * k); c.drawCircle(x0 + 1.6f * u, rowCy, 1.6f * u, fill)
                }
                label(c, s, x0 + (if (numbered) 9 else 6) * u, rowCy + size * 0.36f, size, withAlpha(fg, a * k), bold = true)
            }
        }
    }

    /** Each item on its own pill, sliding in from the left. */
    private fun listPills(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val list = items(g)
        val size = list.minOf { fit(it, 5 * u, 60 * u, true) }
        val rowH = size * 2.2f
        val gap = 2 * u
        val total = list.size * rowH + (list.size - 1) * gap
        val each = ((g.durationMs - 600) / list.size.coerceAtLeast(1)).coerceIn(180L, 450L)
        list.forEachIndexed { i, s ->
            val k = easeOutCubic((lt - 100 - i * each) / 320f)
            if (k <= 0f) return@forEachIndexed
            val tw = measure(s, size, true)
            val top0 = cy - total / 2 + i * (rowH + gap)
            if (i == list.lastIndex || i == 0) record(cx - 40 * u, top0, cx + 40 * u, top0 + rowH)
            val top = top0 + (1f - k) * 2 * u
            val l = cx - tw / 2 - 5 * u
            rect.set(l, top, l + tw + 10 * u, top + rowH)
            focus(k, u) {
                fill.color = withAlpha(if (i % 2 == 0) panelColor else hot(), a * k)
                fill.setShadowLayer(2 * u, 0f, 0.6f * u, withAlpha(Color.BLACK, 0.35f * a * k))
                c.drawRoundRect(rect, rowH / 2, rowH / 2, fill)
                fill.clearShadowLayer()
                label(c, s, rect.centerX(), top + rowH / 2 + size * 0.36f, size, withAlpha(if (i % 2 == 0) fg else contrastOn(hot()), a * k), Paint.Align.CENTER, bold = true)
            }
        }
    }

    // ------------------------------------------------------------------ CTA

    private fun ctaText(g: Graphic, def: String) = g.label.ifBlank { def }

    /** A Follow pill that gets tapped and turns into Following. */
    private fun ctaFollow(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val tapped = lt > 900
        val s = if (tapped) "Following" else ctaText(g, "Follow for more")
        val size = 6 * u
        val tw = measure(s, size, true)
        val pw = tw + 18 * u; val ph = 15 * u
        val press = if (lt in 780L..960L) 0.9f else 1f
        c.save(); c.scale(press, press, cx, cy)
        rect.set(cx - pw / 2, cy - ph / 2, cx + pw / 2, cy + ph / 2)
        record(rect.left, rect.top, rect.right, rect.bottom + 6 * u)
        fill.color = withAlpha(if (tapped) panelColor else hot(), a)
        fill.setShadowLayer(3 * u, 0f, u, withAlpha(Color.BLACK, 0.45f * a))
        c.drawRoundRect(rect, ph / 2, ph / 2, fill)
        fill.clearShadowLayer()
        val ink = if (tapped) fg else contrastOn(hot())
        val ix = rect.left + 7 * u
        if (tapped) checkMark(c, ix, cy, 4 * u, withAlpha(ink, a), easeOutCubic((lt - 900) / 250f))
        else { line.shader = null; line.strokeWidth = 1.1f * u; line.color = withAlpha(ink, a); c.drawLine(ix - 2.2f * u, cy, ix + 2.2f * u, cy, line); c.drawLine(ix, cy - 2.2f * u, ix, cy + 2.2f * u, line) }
        label(c, s, ix + 5 * u, cy + size * 0.36f, size, withAlpha(ink, a), bold = true)
        c.restore()
        // A fingertip taps it.
        val fk = clamp01((lt - 400) / 400f)
        if (lt < 1300 && fk > 0f) {
            val fx = cx + pw * 0.3f + (1f - fk) * 10 * u
            val fy = cy + ph * 0.4f + (1f - fk) * 10 * u
            fill.color = withAlpha(Color.WHITE, 0.9f * a * (1f - clamp01((lt - 1100) / 200f)))
            fill.setShadowLayer(2 * u, 0f, 0.6f * u, withAlpha(Color.BLACK, 0.5f * a))
            c.drawCircle(fx, fy, 3.2f * u, fill)
            fill.clearShadowLayer()
            if (lt in 800L..1100L) {
                border.strokeWidth = 0.6f * u; border.color = withAlpha(Color.WHITE, a * (1f - (lt - 800) / 300f))
                c.drawCircle(fx, fy, 3.2f * u + (lt - 800) / 300f * 5 * u, border)
            }
        }
    }

    /** Subscribe pill with a ringing bell, then Subscribed. */
    private fun ctaSubscribe(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val done = lt > 1000
        val s = if (done) "SUBSCRIBED" else ctaText(g, "SUBSCRIBE").uppercase()
        val size = 5.8f * u
        val tw = measure(s, size, true)
        val pw = tw + 22 * u; val ph = 15 * u
        rect.set(cx - pw / 2, cy - ph / 2, cx + pw / 2, cy + ph / 2)
        record(rect.left, rect.top, rect.right, rect.bottom)
        fill.color = withAlpha(if (done) 0xFF2A2A30.toInt() else 0xFFE0301E.toInt(), a)
        fill.setShadowLayer(3 * u, 0f, u, withAlpha(Color.BLACK, 0.45f * a))
        c.drawRoundRect(rect, 3.5f * u, 3.5f * u, fill)
        fill.clearShadowLayer()
        label(c, s, rect.left + 7 * u, cy + size * 0.36f, size, withAlpha(Color.WHITE, a), bold = true)
        // Bell, swinging
        val bx = rect.right - 7 * u
        c.save()
        c.rotate(18f * sin(lt / 55.0).toFloat() * (1f - clamp01(lt / 1400f)), bx, cy - 3.5f * u)
        path.reset()
        path.moveTo(bx - 3 * u, cy + 2 * u)
        path.quadTo(bx - 3 * u, cy - 3.5f * u, bx, cy - 3.5f * u)
        path.quadTo(bx + 3 * u, cy - 3.5f * u, bx + 3 * u, cy + 2 * u)
        path.close()
        fill.color = withAlpha(Color.WHITE, a); c.drawPath(path, fill)
        c.drawCircle(bx, cy + 3 * u, 1 * u, fill)
        c.restore()
    }

    /** A bookmark that fills in, with "Save this" text. */
    private fun ctaSave(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val s = ctaText(g, "Save this for later")
        val size = fit(s, 5.5f * u, 52 * u, true)
        val tw = measure(s, size, true)
        val pw = tw + 22 * u; val ph = 18 * u
        val l = cx - pw / 2; val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a, radius = 9f)
        val bx = l + 8 * u
        path.reset()
        path.moveTo(bx - 3 * u, cy - 4.5f * u)
        path.lineTo(bx + 3 * u, cy - 4.5f * u)
        path.lineTo(bx + 3 * u, cy + 4.5f * u)
        path.lineTo(bx, cy + 2 * u)
        path.lineTo(bx - 3 * u, cy + 4.5f * u)
        path.close()
        val k = easeOutCubic((lt - 500) / 300f)
        val sc = if (lt in 500L..800L) 1f + 0.25f * sin((lt - 500) / 300f * Math.PI).toFloat() else 1f
        c.save(); c.scale(sc, sc, bx, cy)
        line.shader = null; line.strokeWidth = 0.9f * u; line.color = withAlpha(fg, a)
        c.drawPath(path, line)
        fill.color = withAlpha(hot(), a * k); c.drawPath(path, fill)
        c.restore()
        label(c, s, bx + 6 * u, cy + size * 0.36f, size, withAlpha(fg, a), bold = true)
    }

    // ------------------------------------------------------------------ QUOTE

    /** Quote on a card with big accent quote marks and the name under it. */
    private fun quoteCard(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val q = g.label.ifBlank { "Your quote here" }
        val size = 5.4f * u
        val lines = wrap(q, size, 62 * u, true, 4)
        val lh = size * 1.3f
        val pw = 74 * u
        val ph = lines.size * lh + (if (g.prefix.isNotBlank()) 22 else 16) * u
        val l = cx - pw / 2; val t = cy - ph / 2
        panel(c, l, t, l + pw, t + ph, u, a)
        label(c, "“", l + 5 * u, t + 12 * u, 14 * u, withAlpha(hot(), a), bold = true)
        lines.forEachIndexed { i, s ->
            val k = easeOutCubic((lt - 150 - i * 160) / 300f)
            focus(k, u) { label(c, s, l + 6 * u, t + 13 * u + lh * i, size, withAlpha(fg, a * k), bold = true) }
        }
        if (g.prefix.isNotBlank()) {
            val who = "— " + g.prefix
            label(c, who, l + 6 * u, t + ph - 4.5f * u, fit(who, 3.8f * u, pw - 12 * u, false), withAlpha(fg, 0.65f * a * clamp01((lt - 600) / 260f)))
        }
    }

    /** Huge quote straight on the video. */
    private fun quoteBig(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val q = g.label.ifBlank { "Your quote here" }
        val size = 8 * u
        val lines = wrap(q, size, 80 * u, true, 4)
        val lh = size * 1.18f
        val total = lines.size * lh
        val top = cy - total / 2
        record(cx - 42 * u, top - 12 * u, cx + 42 * u, top + total + (if (g.prefix.isNotBlank()) 8 else 2) * u)
        label(c, "“", cx, top - 0.5f * u, 18 * u, withAlpha(hot(), a), Paint.Align.CENTER, bold = true, shadow = true)
        lines.forEachIndexed { i, s ->
            val k = easeOutCubic((lt - 100 - i * 140) / 320f)
            c.save(); c.translate(0f, (1f - k) * 2 * u)
            focus(k, u) { label(c, s, cx, top + lh * i + size * 0.9f, size, withAlpha(Color.WHITE, a * k), Paint.Align.CENTER, bold = true, shadow = true) }
            c.restore()
        }
        if (g.prefix.isNotBlank()) label(c, "— " + g.prefix.uppercase(), cx, top + total + 6 * u, 4 * u, withAlpha(Color.WHITE, 0.85f * a), Paint.Align.CENTER, shadow = true)
    }

    /** Social-post style card: avatar, name, handle line and the text. No logos. */
    private fun quotePost(c: Canvas, cx: Float, cy: Float, u: Float, lt: Long, g: Graphic, a: Float) {
        val q = g.label.ifBlank { "Your quote here" }
        val name = g.prefix.ifBlank { "You" }
        val size = 4.8f * u
        val lines = wrap(q, size, 64 * u, false, 4)
        val lh = size * 1.35f
        val pw = 76 * u
        val ph = 18 * u + lines.size * lh + 10 * u
        val l = cx - pw / 2; val t = cy - ph / 2
        val light = 0xFAFFFFFF.toInt()
        record(l, t, l + pw, t + ph)
        rect.set(l, t, l + pw, t + ph)
        card.color = withAlpha(light, a)
        card.setShadowLayer(4 * u, 0f, 1.2f * u, withAlpha(Color.BLACK, 0.4f * a))
        c.drawRoundRect(rect, 5 * u, 5 * u, card)
        card.clearShadowLayer()
        val ink = 0xFF111114.toInt()
        val ar = 5 * u
        fill.color = withAlpha(hot(), a); c.drawCircle(l + 5 * u + ar, t + 5 * u + ar, ar, fill)
        label(c, name.take(1).uppercase(), l + 5 * u + ar, t + 5 * u + ar + 1.8f * u, 5 * u, withAlpha(contrastOn(hot()), a), Paint.Align.CENTER, bold = true)
        label(c, name, l + 13 * u + ar, t + 9 * u, fit(name, 4.4f * u, 40 * u, true), withAlpha(ink, a), bold = true)
        label(c, "@" + name.lowercase().replace(" ", "") + " · now", l + 13 * u + ar, t + 14 * u, 3.2f * u, withAlpha(ink, 0.5f * a))
        // Verified tick
        val vx = l + 13 * u + ar + measure(name, fit(name, 4.4f * u, 40 * u, true), true) + 3.5f * u
        fill.color = withAlpha(0xFF2F6BFF.toInt(), a); c.drawCircle(vx, t + 7.6f * u, 2 * u, fill)
        checkMark(c, vx, t + 7.6f * u, 2.2f * u, withAlpha(Color.WHITE, a))
        lines.forEachIndexed { i, s ->
            val k = easeOutCubic((lt - 200 - i * 140) / 300f)
            focus(k, u) { label(c, s, l + 5 * u, t + 22 * u + lh * i, size, withAlpha(ink, a * k)) }
        }
        // Like count ticks up in the corner.
        val likes = GraphicDetector.format(countUp(lt, 0.0, 2400.0, delay = 400, dur = 1400))
        heartPath(path, l + pw - 16 * u, t + ph - 5 * u, 2 * u)
        fill.color = withAlpha(0xFFFF3B5C.toInt(), a); c.drawPath(path, fill)
        label(c, likes, l + pw - 12.5f * u, t + ph - 3.6f * u, 3.2f * u, withAlpha(ink, 0.6f * a))
    }

    // ------------------------------------------------------------------ TOPIC · glass notification pills

    private val glassFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glassEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glassText = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val glassDot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blurs = HashMap<Int, BlurMaskFilter>()
    private val pastels = intArrayOf(
        0xFFC9C3F5.toInt(), 0xFFF5C6CF.toInt(), 0xFFBFE8D6.toInt(),
        0xFFF7D2B3.toInt(), 0xFFBFD9F5.toInt(), 0xFFF3E3A6.toInt(),
    )

    /** Soft-focus filter for the blur-in / blur-out; cached per whole pixel. Ignored on Android 8 hardware canvases. */
    private fun blurOf(px: Float): BlurMaskFilter? {
        if (sharp) return null
        val r = px.toInt()
        if (r < 1) return null
        return blurs.getOrPut(r) { BlurMaskFilter(r.toFloat(), BlurMaskFilter.Blur.NORMAL) }
    }

    private fun pastelFor(icon: String) = pastels[abs(icon.hashCode()) % pastels.size]

    /**
     * One frosted notification pill: pastel icon dot, the text, an optional red count.
     * [enter] and [exit] run 0..1; it sharpens out of a blur while rising, and blurs away on exit.
     */
    private fun glassPill(
        c: Canvas, x: Float, y: Float, s: Float, text: String, icon: String, badge: String?,
        enter: Float, exit: Float, drift: Float, keepInside: Float, atX: Float = 0f, atY: Float = 0f,
    ) {
        val vis = clamp01(enter) * (1f - clamp01(exit))
        if (vis <= 0.01f) return
        val e = easeOutCubic(enter); val x2 = clamp01(exit)
        val ph = 11f * s
        val ts = 4.5f * s
        glassText.typeface = fonts.body; glassText.textSize = ts; glassText.letterSpacing = 0f
        val tw = glassText.measureText(text)
        glassText.typeface = fonts.label; glassText.textSize = ts * 0.78f
        val bw = badge?.let { glassText.measureText(it) + 3.4f * s } ?: 0f
        val dot = ph - 3.6f * s
        val pw = 1.8f * s + dot + 3f * s + tw + (if (badge != null) 2.6f * s + bw else 0f) + 4f * s
        // Keep the pill inside the frame horizontally.
        val half = pw / 2
        val px = when {
            keepInside <= 0f -> x
            keepInside > half -> x.coerceIn(-keepInside + half, keepInside - half)
            else -> 0f
        }
        val py = y + (1f - e) * 5f * s - x2 * 3f * s - drift * 1.6f * s
        val l = px - half; val t = py - ph / 2
        // [atX] and [atY]: where the canvas was moved to, so the outline lands on the pill.
        record(atX + px - half, atY + y - ph / 2, atX + px + half, atY + y + ph / 2)

        val blur = blurOf(((1f - e) * 3.2f + x2 * 3.2f) * s)
        val k = 0.93f + 0.07f * e + 0.03f * x2
        c.save(); c.scale(k, k, px, py)
        rect.set(l, t, l + pw, t + ph)
        glassFill.maskFilter = blur
        glassFill.color = withAlpha(0xE6141317.toInt(), vis)
        if (blur == null) glassFill.setShadowLayer(3.5f * s, 0f, 1.2f * s, withAlpha(Color.BLACK, 0.5f * vis))
        c.drawRoundRect(rect, ph / 2, ph / 2, glassFill)
        glassFill.clearShadowLayer()
        glassEdge.maskFilter = blur
        glassEdge.strokeWidth = 0.3f * s
        glassEdge.color = withAlpha(Color.WHITE, 0.10f * vis)
        c.drawRoundRect(rect, ph / 2, ph / 2, glassEdge)

        val dx = l + 1.8f * s + dot / 2
        glassDot.maskFilter = blur
        glassDot.color = withAlpha(pastelFor(icon), vis)
        c.drawCircle(dx, py, dot / 2, glassDot)
        iconPaint.maskFilter = blur
        iconPaint.color = withAlpha(0xFF2A2730.toInt(), vis); iconPaint.strokeWidth = 0.75f * s
        TopicIcons.draw(c, icon, dx, py, dot * 0.58f, iconPaint)
        iconPaint.maskFilter = null

        glassText.maskFilter = blur
        glassText.typeface = fonts.body; glassText.textSize = ts; glassText.textAlign = Paint.Align.LEFT
        glassText.color = withAlpha(0xFFEDEBE8.toInt(), vis)
        val tx = dx + dot / 2 + 3f * s
        c.drawText(text, tx, py + ts * 0.36f, glassText)
        if (badge != null) {
            val bl = tx + tw + 2.6f * s; val bh = ph * 0.52f
            rect.set(bl, py - bh / 2, bl + bw, py + bh / 2)
            glassDot.color = withAlpha(0xFFE5484D.toInt(), vis)
            c.drawRoundRect(rect, bh / 2, bh / 2, glassDot)
            glassText.typeface = fonts.label; glassText.textSize = ts * 0.78f; glassText.textAlign = Paint.Align.CENTER
            glassText.color = withAlpha(Color.WHITE, vis)
            c.drawText(badge, bl + bw / 2, py + ts * 0.28f, glassText)
            glassText.textAlign = Paint.Align.LEFT
        }
        glassText.maskFilter = null; glassDot.maskFilter = null; glassFill.maskFilter = null; glassEdge.maskFilter = null
        c.restore()
    }

    /** Glass pills are text-only, so they get a little extra size to read at a glance. */
    private val GLASS_SCALE = 1.2f

    private fun pillEnter(lt: Long, delay: Long) = clamp01((lt - delay) / 460f)
    private fun pillExit(leftMs: Long, lead: Long) = clamp01(1f - (leftMs - lead) / 340f)

    /** A single frosted notification pill for the topic, like a phone notification sliding into focus. */
    private fun topicGlass(c: Canvas, cx: Float, cy: Float, u0: Float, lt: Long, g: Graphic) {
        val s = u0 * TOPIC_SCALE * GLASS_SCALE
        val drift = clamp01(lt / frameDur.coerceAtLeast(1).toFloat())
        glassPill(
            c, cx, cy, s, g.label.ifBlank { "Topic" }, g.suffix.ifBlank { "lightbulb" }, null,
            pillEnter(lt, 0), pillExit(frameLeft, 0), drift, 0f,
        )
    }

    /**
     * The topic plus a cluster of related notifications around it ("New order", "Payment received"…),
     * each blurring in a beat after the last and blurring out in reverse.
     */
    private fun topicBurst(c: Canvas, cx: Float, cy0: Float, u0: Float, lt: Long, g: Graphic) {
        val s = u0 * TOPIC_SCALE * GLASS_SCALE
        // Sit the cluster a little lower so the top notification never touches the top edge.
        val cy = cy0 + 6f * s
        val drift = clamp01(lt / frameDur.coerceAtLeast(1).toFloat())
        // Half the frame width in this canvas's units (it is scaled by CARD_SCALE), so chips stay on screen.
        val half = 48f * u0 / CARD_SCALE
        // Notifications saved in prefix come first; otherwise use the built-in set for the topic.
        val chips = (if (g.prefix.isNotBlank()) TopicDetector.notes(g.prefix) else TopicDetector.related(g.label)).take(noteLimit.coerceAtMost(4))
        // Scattered above and below the main pill, alternating sides.
        val spots = if (chips.size == 4) floatArrayOf(-12f, -27f, 13f, -14f, -13f, 14f, 11f, 27f) else floatArrayOf(13f, -14f, -13f, 14f, 11f, 27f)
        chips.forEachIndexed { i, chip ->
            val ox = spots[i * 2] * s; val oy = spots[i * 2 + 1] * s
            c.save(); c.translate(cx, cy)
            glassPill(
                c, ox, oy, s * 0.82f, chip.text, chip.icon, chip.badge,
                pillEnter(lt, 160L + i * 130L), pillExit(frameLeft, (chips.size - i) * 70L), drift, half, cx, cy,
            )
            c.restore()
        }
        glassPill(
            c, cx, cy, s, g.label.ifBlank { "Topic" }, g.suffix.ifBlank { "lightbulb" }, null,
            pillEnter(lt, 0), pillExit(frameLeft, 0), drift, 0f,
        )
    }

    // ------------------------------------------------------------------ TOPIC

    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    /** Settles without overshoot: pop-ups glide into place instead of bouncing. */
    private fun backOut(x: Float): Float = easeOutCubic(x)

    private fun topicIcon(c: Canvas, g: Graphic, cx: Float, cy: Float, size: Float, color: Int, stroke: Float) {
        iconPaint.color = color; iconPaint.strokeWidth = stroke
        TopicIcons.draw(c, g.suffix.ifBlank { "lightbulb" }, cx, cy, size, iconPaint)
    }

    /** Topic pop-ups are drawn larger than other graphics so the label reads at a glance on a phone. */
    private val TOPIC_SCALE = 1.55f

    /** A bouncing accent circle with the icon, the topic in a pill underneath. */
    private fun topicPop(c: Canvas, cx: Float, cy: Float, u0: Float, lt: Long, g: Graphic, a: Float) {
        val u = u0 * TOPIC_SCALE
        val r = 11 * u
        val k = backOut(lt / 380f)
        val s = g.label.ifBlank { "Topic" }
        val size = fit(s, 5.2f * u, 70 * u, true)
        val tw = measure(s, size, true)
        val pw = tw + 12 * u; val ph = 11 * u
        val py = cy + r + 4 * u
        record(cx - maxOf(r, pw / 2), cy - r, cx + maxOf(r, pw / 2), py + ph)
        c.save(); c.scale(0.9f + 0.1f * k, 0.9f + 0.1f * k, cx, cy)
        fill.color = withAlpha(hot(), a)
        fill.setShadowLayer(4 * u, 0f, 1.4f * u, withAlpha(Color.BLACK, 0.45f * a))
        c.drawCircle(cx, cy, r, fill)
        fill.clearShadowLayer()
        topicIcon(c, g, cx, cy, 12.5f * u, withAlpha(contrastOn(hot()), a), 1.25f * u)
        c.restore()
        val lk = easeOutCubic((lt - 180) / 320f)
        if (lk > 0f) {
            c.save(); c.translate(0f, (1f - lk) * 4 * u)
            panel(c, cx - pw / 2, py, cx + pw / 2, py + ph, u, a * lk, radius = 5.5f)
            label(c, s, cx, py + ph / 2 + size * 0.36f, size, withAlpha(fg, a * lk), Paint.Align.CENTER, bold = true)
            c.restore()
        }
    }

    /** A tilted white sticker with the icon and the topic, slapped on with a bounce. */
    private fun topicSticker(c: Canvas, cx: Float, cy: Float, u0: Float, lt: Long, g: Graphic, a: Float) {
        val u = u0 * TOPIC_SCALE
        val s = g.label.ifBlank { "Topic" }
        val size = fit(s, 4.6f * u, 40 * u, true)
        val w = maxOf(32 * u, measure(s, size, true) + 10 * u); val h = 34 * u
        val k = backOut(lt / 420f)
        c.save(); c.rotate(-7f, cx, cy); c.scale(0.92f + 0.08f * k, 0.92f + 0.08f * k, cx, cy)
        rect.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
        record(rect.left, rect.top, rect.right, rect.bottom)
        card.color = withAlpha(Color.WHITE, a)
        card.setShadowLayer(4 * u, 0.8f * u, 1.6f * u, withAlpha(Color.BLACK, 0.4f * a))
        c.drawRoundRect(rect, 6 * u, 6 * u, card)
        card.clearShadowLayer()
        topicIcon(c, g, cx, cy - 4.5f * u, 15 * u, withAlpha(hot(), a), 1.5f * u)
        label(c, s, cx, cy + 12 * u, size, withAlpha(0xFF111114.toInt(), a), Paint.Align.CENTER, bold = true)
        c.restore()
    }

    /** A pill sliding in from the left: accent icon badge, then the topic. */
    private fun topicTag(c: Canvas, cx: Float, cy: Float, u0: Float, lt: Long, g: Graphic, a: Float) {
        val u = u0 * TOPIC_SCALE
        val s = g.label.ifBlank { "Topic" }
        val size = fit(s, 5.6f * u, 60 * u, true)
        val ph = 16 * u
        val pw = ph + 4 * u + measure(s, size, true) + 7 * u
        val k = easeOutCubic(lt / 360f)
        val l = cx - pw / 2 - (1f - k) * 14 * u
        rect.set(l, cy - ph / 2, l + pw, cy + ph / 2)
        record(cx - pw / 2, rect.top, cx + pw / 2, rect.bottom)
        panel(c, rect.left, rect.top, rect.right, rect.bottom, u, a * k, radius = 8f)
        val bx = rect.left + ph / 2; val br = ph / 2 - 2 * u
        val bk = backOut((lt - 120) / 360f)
        fill.color = withAlpha(hot(), a * k)
        c.drawCircle(bx, cy, br * bk, fill)
        if (bk > 0.2f) topicIcon(c, g, bx, cy, 8.5f * u * bk, withAlpha(contrastOn(hot()), a * k), 1.0f * u)
        label(c, s, bx + br + 4 * u, cy + size * 0.36f, size, withAlpha(fg, a * k), bold = true)
    }

    // ------------------------------------------------------------------ TOPIC · white cards

    private fun rowText(size: Float, header: Boolean) {
        text.typeface = if (header) fonts.hook else fonts.body
        text.textSize = size
        text.letterSpacing = if (header) -0.01f else 0f
        text.textAlign = Paint.Align.LEFT
    }

    /** Width of one white row: icon tile, text, optional red count. */
    private fun rowWidth(s: Float, label: String, badge: String?, header: Boolean, maxText: Float): Float {
        val ph = (if (header) 10f else 8.4f) * s
        val tile = ph - 3.2f * s
        rowText((if (header) 4.3f else 3.7f) * s, header)
        val tw = min(text.measureText(label), maxText)
        rowText(2.9f * s, true)
        val bw = badge?.let { text.measureText(it) + 2.8f * s + 2.2f * s } ?: 0f
        return 1.6f * s + tile + 2.6f * s + tw + bw + 3.6f * s
    }

    /**
     * One white row from the left edge [l]: a rounded card, an icon on a tile (accent for the header,
     * pastel for the rest), the text and an optional red count.
     */
    private fun whiteRow(c: Canvas, l: Float, y: Float, s: Float, label: String, icon: String, badge: String?, a: Float, header: Boolean, maxText: Float) {
        val ph = (if (header) 10f else 8.4f) * s
        val w = rowWidth(s, label, badge, header, maxText)
        rect.set(l, y - ph / 2, l + w, y + ph / 2)
        card.color = withAlpha(Color.WHITE, a)
        card.setShadowLayer(3f * s, 0f, 0.9f * s, withAlpha(Color.BLACK, 0.26f * a))
        c.drawRoundRect(rect, ph * 0.3f, ph * 0.3f, card)
        card.clearShadowLayer()
        val tile = ph - 3.2f * s
        val tl = l + 1.6f * s
        rect.set(tl, y - tile / 2, tl + tile, y + tile / 2)
        val tileColor = if (header) cardAccent() else pastelFor(icon)
        fill.color = withAlpha(tileColor, a)
        c.drawRoundRect(rect, tile * 0.3f, tile * 0.3f, fill)
        iconPaint.color = withAlpha(if (header) contrastOn(tileColor) else 0xFF2A2730.toInt(), a)
        // Lucide's own weight (about 2.4 of 24), so small icons stay crisp instead of blobby.
        iconPaint.strokeWidth = tile * 0.6f * 0.1f
        TopicIcons.draw(c, icon, tl + tile / 2, y, tile * 0.6f, iconPaint)
        val size = (if (header) 4.3f else 3.7f) * s
        rowText(size, header)
        val fitted = if (text.measureText(label) > maxText) size * maxText / text.measureText(label) else size
        rowText(fitted, header)
        text.color = withAlpha(0xFF111114.toInt(), a)
        val tx = tl + tile + 2.6f * s
        c.drawText(label, tx, y + fitted * 0.36f, text)
        if (badge != null) {
            val tw = text.measureText(label)
            rowText(2.9f * s, true)
            val bw = text.measureText(badge) + 2.8f * s
            val bh = ph * 0.46f
            val bl = tx + tw + 2.2f * s
            rect.set(bl, y - bh / 2, bl + bw, y + bh / 2)
            fill.color = withAlpha(0xFFE5484D.toInt(), a)
            c.drawRoundRect(rect, bh / 2, bh / 2, fill)
            text.textAlign = Paint.Align.CENTER
            text.color = withAlpha(Color.WHITE, a)
            c.drawText(badge, bl + bw / 2, y + 2.9f * s * 0.36f, text)
            text.textAlign = Paint.Align.LEFT
        }
    }

    /** White cards carry a single short line, so they're drawn a size up to read at a glance. */
    private val WHITE_SCALE = 1.25f

    /** A clean white card: the topic's icon on an accent tile, then the topic in bold. */
    private fun topicCard(c: Canvas, cx: Float, cy: Float, u0: Float, g: Graphic, a: Float) {
        val s = u0 * TOPIC_SCALE * WHITE_SCALE
        val label = g.label.ifBlank { "Topic" }
        val maxText = 70f * u0
        val w = rowWidth(s, label, null, true, maxText)
        val ph = 10f * s
        record(cx - w / 2, cy - ph / 2, cx + w / 2, cy + ph / 2)
        whiteRow(c, cx - w / 2, cy, s, label, g.suffix.ifBlank { "lightbulb" }, null, a, true, maxText)
    }

    /**
     * The topic as a white header card with its related notes stacking up under it, each one
     * sharpening in on its own beat and staying until the whole stack leaves together.
     */
    private fun topicStack(c: Canvas, cx: Float, cy: Float, u0: Float, lt: Long, g: Graphic, a: Float) {
        val s = u0 * TOPIC_SCALE * WHITE_SCALE
        val cs = s * 0.86f
        val label = g.label.ifBlank { "Topic" }
        val chips = (if (g.prefix.isNotBlank()) TopicDetector.notes(g.prefix) else TopicDetector.related(g.label)).take(noteLimit.coerceAtMost(3))
        val maxText = 70f * u0
        val hw = rowWidth(s, label, null, true, maxText)
        val widths = chips.map { rowWidth(cs, it.text, it.badge, false, maxText) }
        val colW = max(hw, widths.maxOrNull() ?: 0f)
        val hph = 10f * s; val cph = 8.4f * cs; val gap = 1.8f * s
        // The header sits where a single pop-up would; the notes grow downward from it.
        val top = cy - hph / 2
        val l = cx - colW / 2
        record(l, top, l + colW, top + hph + chips.size * (gap + cph))
        whiteRow(c, l, top + hph / 2, s, label, g.suffix.ifBlank { "lightbulb" }, null, a, true, maxText)
        val each = ((frameDur - 1400) / chips.size.coerceAtLeast(1)).coerceIn(220L, 320L)
        chips.forEachIndexed { i, chip ->
            val k = easeOutCubic((lt - 260 - i * each) / 320f)
            if (k <= 0f) return@forEachIndexed
            val y = top + hph + gap + i * (cph + gap) + cph / 2 + (1f - k) * 1.5f * s
            focus(k, u0) { whiteRow(c, l, y, cs, chip.text, chip.icon, chip.badge, a * k, false, maxText) }
        }
    }
}
