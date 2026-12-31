package com.reelcap.app.caption

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.reelcap.app.data.CaptionAnimation
import com.reelcap.app.data.CaptionFont
import com.reelcap.app.data.CaptionLook
import com.reelcap.app.data.CaptionStyle
import com.reelcap.app.data.CaptionStyleType
import com.reelcap.app.data.Effects
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow

/**
 * Draws one caption frame onto an Android [Canvas].
 *
 * This single renderer is used by the Compose preview overlay, template thumbnails and the
 * Media3 export overlay, so exported videos match the preview. Every animation is a pure
 * function of time: the same (time, timeline, style) always produces the same pixels.
 * Not thread-safe: use one instance per drawing thread.
 */
/** Where a caption was drawn, in canvas pixels. */
data class CaptionBox(val groupId: String, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val cx get() = (left + right) / 2f
    val cy get() = (top + bottom) / 2f
    fun contains(x: Float, y: Float, slop: Float) = x in left - slop..right + slop && y in top - slop..bottom + slop
}

class CaptionRenderer(private val fonts: CaptionFonts) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val graphicRenderer = GraphicRenderer(fonts)
    private val sceneRenderer = SceneRenderer(fonts)
    private val noticeRenderer by lazy { NoticeRenderer(fonts) }

    /** The caption drawn in the last [draw] call, in canvas pixels (for dragging captions on the preview). */
    var lastCaptionBox: CaptionBox? = null
        private set

    /** What can be picked on the video in the last [draw] call, the topmost first. */
    val graphicBoxes: List<GraphicBox>
        get() = listOfNotNull(noticeBox) +
            // A logo that stays on lies over a scene, and under a pop-up.
            (sceneBox?.let { pictures.boxes.asReversed() + it } ?: (listOfNotNull(graphicRenderer.lastBox) + pictures.boxes.asReversed()))
    private val pictures = PictureRenderer()
    private var sceneBox: GraphicBox? = null
    private var noticeBox: GraphicBox? = null
    private val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rect = RectF()
    private val prevRect = RectF()

    private class WordBox(val text: String, val typeface: Typeface, var x: Float, var baseline: Float, val width: Float, val line: Int)
    private class Layout(val words: List<WordBox>, val textSize: Float, val top: Float, val bottom: Float, val ascent: Float, val descent: Float, val cx: Float, val left: Float, val right: Float)

    private data class LayoutKey(val groupId: String, val w: Int, val h: Int, val style: CaptionStyle, val firstText: String, val place: com.reelcap.app.data.CaptionPlace?)
    private val layoutCache = object : LinkedHashMap<LayoutKey, Layout>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<LayoutKey, Layout>?) = size > 48
    }

    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        timeMs: Long,
        timeline: CaptionTimeline,
        style: CaptionStyle,
        effects: Effects = Effects(),
        /** Loads the person's own photos and logos; null while one isn't there yet. */
        pictureOf: (com.reelcap.app.data.Graphic) -> android.graphics.Bitmap? = { null },
        /** The speaker cut out of the video at [timeMs], for a scene they stand in front of; null while that isn't there yet. */
        personOf: () -> SpeakerCut? = { null },
    ) {
        if (width <= 0 || height <= 0) return
        pictures.clear()
        lastCaptionBox = null
        sceneBox = null
        noticeBox = null
        // A title card before or after the video takes the whole frame.
        timeline.cardAt(timeMs)?.let { (card, at, len) ->
            graphicRenderer.clear()
            drawCard(canvas, width, height, card, at, len, style)
            return
        }
        // A full-screen scene covers everything here once it's in; until then the edit goes on under it.
        val scene = timeline.sceneAt(timeMs)
        val covered = scene != null && (Scenes.keepsSpeaker(scene.g) || Scenes.cover(scene, timeMs) >= 1f)
        if (scene != null) sceneBox = GraphicBox(scene.g.id, width / 2f, height / 2f, RectF(0f, 0f, width.toFloat(), height.toFloat()), 1f, 0f)
        if (!covered) timeline.transitionAt(timeMs)?.let { TransitionMotion.cover(canvas, width, height, coverPaint, it, timeMs, style.highlightColor) }
        if (!covered) pictures.draw(canvas, width, height, timeMs, timeline.pictures, pictureOf)
        if (effects.vignette) drawVignette(canvas, width, height)
        if (effects.cinemaBars) {
            // Bars slide in over the first 400 ms.
            val bar = height * 0.085f * CaptionTimeline.easeInOut(timeMs / 400f)
            canvas.drawRect(0f, 0f, width.toFloat(), bar, barPaint)
            canvas.drawRect(0f, height - bar, width.toFloat(), height.toFloat(), barPaint)
        }
        if (effects.progressBar && timeline.durationMs > 0) drawProgress(canvas, width, height, timeMs, timeline.durationMs, style)
        // A logo stays on over a full-screen scene; otherwise it lies under the words.
        if (scene == null) pictures.draw(canvas, width, height, timeMs, timeline.steadyPictures, pictureOf)
        effects.badge?.let { drawBadge(canvas, width, height, it, effects.cinemaBars) }
        val notice = timeline.noticeAt(timeMs)
        if (!covered && timeline.popups.isNotEmpty()) graphicRenderer.draw(
            canvas, width, height, timeMs, timeline.popups, style, effects,
            over = notice?.let { noticeRenderer.area(it, width, height, style) }, overK = notice?.let { noticeRenderer.presence(it, timeMs) } ?: 0f,
        ) else graphicRenderer.clear()
        if (!covered) {
            // A big-word slam takes the caption's place while it's on screen.
            val slam = timeline.motion?.slamAt(timeMs)
            if (slam != null) drawSlam(canvas, width, height, timeMs, slam, style)
            else timeline.groupAt(timeMs)?.let { (group, _) -> drawGroup(canvas, width, height, timeMs, group, style, effects) }
            if (effects.hookText.isNotBlank() && timeMs < effects.hookDurationMs) drawHook(canvas, width, height, timeMs, effects)
            timeline.motion?.flashAt(timeMs)?.takeIf { it > 0.01f }?.let { canvas.drawColor(withAlpha(Color.WHITE, it)) }
        }
        if (scene != null) {
            // Captions under a scene can't be dragged.
            lastCaptionBox = null
            sceneRenderer.draw(canvas, width, height, timeMs, scene, style, effects.graphicLook, timeline.groupAt(timeMs)?.first, if (Scenes.inFront(scene.g)) personOf() else null)
            pictures.draw(canvas, width, height, timeMs, timeline.steadyPictures, pictureOf)
        }
        if (notice != null) noticeBox = noticeRenderer.draw(canvas, width, height, timeMs, notice, style, effects.graphicLook)
        // Fades to and from black, over everything.
        val dur = timeline.durationMs
        var dark = 0f
        if (effects.fadeIn && timeMs < FADE_MS) dark = 1f - timeMs / FADE_MS.toFloat()
        if (effects.fadeOut && dur > FADE_MS * 2 && timeMs > dur - FADE_MS) dark = maxOf(dark, 1f - (dur - timeMs) / FADE_MS.toFloat())
        if (dark > 0.001f) canvas.drawColor(android.graphics.Color.argb((dark.coerceIn(0f, 1f) * 255).toInt(), 0, 0, 0))
    }

    private val barPaint = Paint().apply { color = android.graphics.Color.BLACK }
    private val coverPaint = Paint()

    private val cardGlow = Paint(Paint.ANTI_ALIAS_FLAG)
    private var cardGlowKey = 0L

    /**
     * A title card: big words on a dark frame with a soft glow in the caption colour. Fully opaque,
     * because in the export there's only black under it. The words rise in and fade before it ends.
     */
    private fun drawCard(canvas: Canvas, w: Int, h: Int, card: com.reelcap.app.data.TitleCard, at: Long, len: Long, style: CaptionStyle) {
        canvas.drawColor(card.background)
        val light = com.reelcap.app.data.CardColors.light(card.background)
        // The glow and bar use the caption colour, unless it would vanish into the card.
        val accent = style.highlightColor.let { a -> if (kotlin.math.abs(luma(a) - luma(card.background)) < 0.18f) card.textColor else a }
        val key = (w.toLong() shl 44) or (h.toLong() shl 28) or ((accent.toLong() and 0xFFFFFF) xor (card.background.toLong() and 0xFFFFFF).shl(4))
        if (key != cardGlowKey) {
            cardGlowKey = key
            cardGlow.shader = android.graphics.RadialGradient(
                w / 2f, h * 0.46f, maxOf(w, h) * 0.55f,
                intArrayOf(withAlpha(accent, if (light) 0.16f else 0.30f), withAlpha(accent, if (light) 0.04f else 0.08f), withAlpha(accent, 0f)), floatArrayOf(0f, 0.55f, 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), cardGlow)

        val inK = 1f - (1f - clamp01(at / 460f)).let { it * it * it }
        val outK = clamp01((at - (len - 320)) / 320f)
        val alpha = inK * (1f - outK)
        if (alpha <= 0.01f) return
        val base = minOf(w.toFloat(), h * 9 / 16f) * 0.105f
        fill.typeface = fonts.hook
        fill.clearShadowLayer()
        fill.textAlign = Paint.Align.CENTER
        // Wrap the title to the frame; long titles get smaller.
        var size = base
        var lines: List<String>
        while (true) {
            fill.textSize = size
            lines = wrap(card.title.trim(), w * 0.82f)
            if (lines.size <= 3 || size < base * 0.55f) break
            size *= 0.88f
        }
        val lineH = size * 1.08f
        val subSize = size * 0.36f
        val gap = size * 0.42f
        val block = lineH * lines.size + if (card.sub.isNotBlank()) gap + subSize * 1.3f else 0f
        val rise = (1f - inK) * size * 0.5f
        var y = h * 0.46f - block / 2 + size * 0.86f + rise
        fill.color = withAlpha(card.textColor, alpha)
        lines.forEach { l -> canvas.drawText(l, w / 2f, y, fill); y += lineH }
        // A short accent bar grows under the title.
        val barW = size * 1.6f * inK
        val barTop = y - lineH + size * 0.34f
        boxPaint.color = withAlpha(accent, alpha)
        rect.set(w / 2f - barW / 2, barTop, w / 2f + barW / 2, barTop + size * 0.1f)
        canvas.drawRoundRect(rect, size * 0.05f, size * 0.05f, boxPaint)
        if (card.sub.isNotBlank()) {
            fill.typeface = fonts.watermark
            fill.textSize = subSize
            fill.color = withAlpha(card.textColor, alpha * 0.72f)
            canvas.drawText(card.sub.trim(), w / 2f, barTop + gap + subSize, fill)
        }
        fill.textAlign = Paint.Align.LEFT
    }

    private fun luma(c: Int): Float = (0.299f * (c shr 16 and 0xFF) + 0.587f * (c shr 8 and 0xFF) + 0.114f * (c and 0xFF)) / 255f

    /** Splits [text] into lines no wider than [max] with the current [fill] size. */
    private fun wrap(text: String, max: Float): List<String> {
        val out = mutableListOf<String>()
        var line = ""
        text.split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { token ->
            val candidate = if (line.isEmpty()) token else "$line $token"
            if (line.isNotEmpty() && fill.measureText(candidate) > max) { out += line; line = token } else line = candidate
        }
        if (line.isNotEmpty()) out += line
        return out.ifEmpty { listOf("") }
    }
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var vignetteSize = 0L

    private fun drawVignette(canvas: Canvas, w: Int, h: Int) {
        val key = w.toLong() shl 32 or h.toLong()
        if (key != vignetteSize) {
            vignetteSize = key
            val r = kotlin.math.hypot(w.toFloat(), h.toFloat()) / 2f
            vignettePaint.shader = android.graphics.RadialGradient(
                w / 2f, h / 2f, r,
                intArrayOf(0x00000000, 0x00000000, 0x2E000000, 0x99000000.toInt()),
                floatArrayOf(0f, 0.5f, 0.75f, 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), vignettePaint)
    }

    fun baseTextSize(width: Int, height: Int, style: CaptionStyle): Float {
        var s = min(width, height) * 0.074f * style.size.factor
        if (style.type == CaptionStyleType.MINIMAL) s *= 0.8f
        if (style.font == CaptionFont.ANTON || style.font == CaptionFont.BEBAS) s *= 1.12f
        return s
    }

    private fun layout(group: RenderGroup, w: Int, h: Int, style: CaptionStyle): Layout {
        val key = LayoutKey(group.id, w, h, style, group.words.joinToString("|") { it.text }, group.place)
        layoutCache[key]?.let { return it }
        val place = (group.place ?: style.basePlace).clamped()
        val textSize = baseTextSize(w, h, style) * place.scale
        // Off-centre captions wrap narrower so they stay on the frame.
        val maxWidth = w * (0.86f - 2f * kotlin.math.abs(place.x - 0.5f)).coerceAtLeast(0.4f)
        val space = textSize * 0.3f
        fill.textSize = textSize
        fill.letterSpacing = style.look?.safe()?.spacing ?: 0f
        val measured = group.words.map { word ->
            val tf = fonts.forText(style.font, word.text)
            fill.typeface = tf
            Triple(word.text, tf, fill.measureText(word.text))
        }
        // Greedy wrap.
        val lines = mutableListOf<MutableList<Int>>(mutableListOf())
        var lineWidth = 0f
        measured.forEachIndexed { i, (_, _, wWidth) ->
            val add = if (lines.last().isEmpty()) wWidth else space + wWidth
            if (lines.last().isNotEmpty() && lineWidth + add > maxWidth) {
                lines += mutableListOf<Int>()
                lineWidth = wWidth
            } else lineWidth += add
            lines.last() += i
        }
        fill.typeface = measured.firstOrNull()?.second ?: Typeface.DEFAULT_BOLD
        val fm = fill.fontMetrics
        val urdu = group.rtl
        val lineHeight = textSize * if (urdu) 1.7f else 1.12f
        val blockHeight = lineHeight * (lines.size - 1) + (-fm.ascent + fm.descent) * if (urdu) 1f else 0.82f
        val centerY = h * place.y
        val top = (centerY - blockHeight / 2).coerceIn(h * 0.04f, (h * 0.96f - blockHeight).coerceAtLeast(h * 0.04f))
        val centerX = w * place.x
        var left = Float.MAX_VALUE
        var right = 0f
        val firstBaseline = top + (-fm.ascent) * if (urdu) 1f else 0.82f
        val boxes = ArrayList<WordBox>(measured.size)
        lines.forEachIndexed { li, idxs ->
            val total = idxs.sumOf { measured[it].third.toDouble() }.toFloat() + space * (idxs.size - 1)
            var x = (centerX - total / 2f).coerceIn(w * 0.03f, (w * 0.97f - total).coerceAtLeast(w * 0.03f))
            left = minOf(left, x); right = maxOf(right, x + total)
            val baseline = firstBaseline + li * lineHeight
            val ordered = if (urdu) idxs.reversed() else idxs
            val lineBoxes = ordered.map { i ->
                val (t, tf, ww) = measured[i]
                WordBox(t, tf, x, baseline, ww, li).also { x += ww + space }
            }
            // Keep boxes in word order so indices match the group's words.
            boxes += if (urdu) lineBoxes.reversed() else lineBoxes
        }
        fill.letterSpacing = 0f
        val result = Layout(boxes, textSize, top, top + blockHeight, fm.ascent, fm.descent, (left + right) / 2f, left, right)
        layoutCache[key] = result
        return result
    }

    private fun drawGroup(canvas: Canvas, w: Int, h: Int, t: Long, group: RenderGroup, style: CaptionStyle, effects: Effects) {
        val lay = layout(group, w, h, style)
        val textSize = lay.textSize
        val gt = (t - group.startMs).coerceAtLeast(0)
        var alpha = 1f
        var scale = 1f
        var dy = 0f
        when (style.animation) {
            CaptionAnimation.POP -> { scale = popCurve(gt); alpha = clamp01(gt / 70f) }
            CaptionAnimation.BOUNCE -> { dy = h * 0.045f * exp(-gt / 120f) * cos(gt / 48f); alpha = clamp01(gt / 90f) }
            CaptionAnimation.FADE -> alpha = clamp01(gt / 220f)
            CaptionAnimation.SLIDE -> { dy = h * 0.03f * (1f - easeOutCubic(gt / 240f)); alpha = clamp01(gt / 200f) }
            CaptionAnimation.TYPEWRITER -> Unit
        }
        if (t > group.endMs) alpha *= 1f - clamp01((t - group.endMs) / CaptionTimeline.LINGER_MS.toFloat())
        if (alpha <= 0.01f) return

        val current = group.words.indexOfLast { it.startMs <= t }
        val cx = lay.cx
        val cy = (lay.top + lay.bottom) / 2f
        lastCaptionBox = CaptionBox(group.id, lay.left - textSize * 0.2f, lay.top - textSize * 0.15f, lay.right + textSize * 0.2f, lay.bottom + textSize * 0.15f)

        canvas.save()
        canvas.translate(0f, dy)
        canvas.scale(scale, scale, cx, cy)

        val hl = style.highlightColor
        val textColor = style.textColor
        val strokeWidth = textSize * 0.075f
        val look = lookOf(style)
        if (look != null) {
            if (look.tilt != 0f) canvas.rotate(look.tilt, cx, cy)
            look.panel?.let { c ->
                val pad = textSize * 0.34f
                rect.set(lay.left - pad, lay.top - pad * 0.7f, lay.right + pad, lay.bottom + pad * 0.7f)
                boxPaint.color = withAlpha(c, alpha)
                canvas.drawRoundRect(rect, textSize * look.corner, textSize * look.corner, boxPaint)
            }
        }

        // Per-word scale; neighbours on the same line are pushed apart so scaled words never overlap.
        val scales = FloatArray(lay.words.size) { i ->
            val word = group.words[i]
            val lt = (t - word.startMs).coerceAtLeast(0)
            when {
                look != null -> if (i == current) 1f + (look.pop - 1f) * springIn(lt) else 1f
                style.type == CaptionStyleType.MINIMAL -> 1f
                i == current -> 1f + ((if (word.isKey) 1.16f else 1.07f) - 1f) * springIn(lt)
                word.isKey -> 1.08f
                else -> 1f
            }
        }
        val shifts = FloatArray(lay.words.size)
        lay.words.indices.groupBy { lay.words[it].line }.values.forEach { idxs ->
            val ordered = idxs.sortedBy { lay.words[it].x }
            val extras = ordered.map { (scales[it] - 1f) * lay.words[it].width }
            val half = extras.sum() / 2f
            var acc = 0f
            ordered.forEachIndexed { k, i ->
                shifts[i] = acc + extras[k] / 2f - half
                acc += extras[k]
            }
        }

        // Box style: sliding highlight box behind the current word.
        val boxed = if (look != null) look.word == CaptionLook.BOX else style.type == CaptionStyleType.BOX
        if (boxed && current >= 0) {
            val box = lay.words[current]
            wordRect(box, lay, rect)
            rect.offset(shifts[current], 0f)
            val prev = lay.words.getOrNull(current - 1)
            val k = easeOutCubic((t - group.words[current].startMs) / 130f)
            if (prev != null && prev.line == box.line && k < 1f) {
                wordRect(prev, lay, prevRect)
                prevRect.offset(shifts[current - 1], 0f)
                rect.set(lerp(prevRect.left, rect.left, k), lerp(prevRect.top, rect.top, k), lerp(prevRect.right, rect.right, k), lerp(prevRect.bottom, rect.bottom, k))
            }
            boxPaint.color = withAlpha(look?.colors?.takeIf { it.isNotEmpty() }?.let { it[current % it.size] } ?: hl, alpha)
            val r = textSize * (look?.corner ?: 0.22f)
            canvas.drawRoundRect(rect, r, r, boxPaint)
        }

        lay.words.forEachIndexed { i, box ->
            val word = group.words[i]
            var wordAlpha = alpha
            if (style.animation == CaptionAnimation.TYPEWRITER) {
                if (t < word.startMs) return@forEachIndexed
                wordAlpha *= clamp01((t - word.startMs) / 70f)
            }
            val isCurrent = i == current
            val wordScale = scales[i]

            fill.typeface = box.typeface
            stroke.typeface = box.typeface
            fill.textSize = textSize
            stroke.textSize = textSize
            fill.clearShadowLayer()

            val wx = box.x + box.width / 2f
            canvas.save()
            canvas.translate(shifts[i], 0f)
            canvas.scale(wordScale, wordScale, wx, box.baseline - textSize * 0.35f)

            if (look != null) drawLookWord(canvas, box, lay, look, word, i, current, t, wordAlpha, hl, textColor)
            else when (style.type) {
                CaptionStyleType.BOLD_POP -> {
                    val c = if (isCurrent || word.isKey) hl else textColor
                    drawStroked(canvas, box, c, wordAlpha, strokeWidth, textSize)
                }
                CaptionStyleType.KARAOKE -> {
                    when {
                        i < current -> drawStroked(canvas, box, hl, wordAlpha, strokeWidth, textSize)
                        isCurrent -> {
                            drawStroked(canvas, box, textColor, wordAlpha, strokeWidth, textSize)
                            val p = clamp01((t - word.startMs).toFloat() / (word.endMs - word.startMs).coerceAtLeast(1))
                            canvas.save()
                            canvas.clipRect(box.x - strokeWidth, box.baseline + lay.ascent - strokeWidth, box.x + box.width * p, box.baseline + lay.descent + strokeWidth)
                            fill.color = withAlpha(hl, wordAlpha)
                            canvas.drawText(box.text, box.x, box.baseline, fill)
                            canvas.restore()
                        }
                        else -> drawStroked(canvas, box, textColor, wordAlpha, strokeWidth, textSize)
                    }
                }
                CaptionStyleType.MINIMAL -> {
                    val a = wordAlpha * if (isCurrent || current < 0) 1f else 0.62f
                    fill.color = withAlpha(if (word.isKey) hl else textColor, a)
                    fill.setShadowLayer(textSize * 0.12f, 0f, textSize * 0.04f, withAlpha(Color.BLACK, 0.55f * a))
                    canvas.drawText(box.text, box.x, box.baseline, fill)
                }
                CaptionStyleType.OUTLINE -> {
                    if (isCurrent) {
                        drawStroked(canvas, box, hl, wordAlpha, strokeWidth * 0.8f, textSize)
                    } else {
                        stroke.strokeWidth = textSize * 0.05f
                        stroke.color = withAlpha(if (word.isKey) hl else textColor, wordAlpha)
                        canvas.drawText(box.text, box.x, box.baseline, stroke)
                    }
                }
                CaptionStyleType.BOX -> {
                    if (isCurrent) {
                        fill.color = withAlpha(contrastOn(hl), wordAlpha)
                        canvas.drawText(box.text, box.x, box.baseline, fill)
                    } else {
                        fill.color = withAlpha(if (word.isKey) hl else textColor, wordAlpha)
                        fill.setShadowLayer(textSize * 0.1f, 0f, textSize * 0.04f, withAlpha(Color.BLACK, 0.6f * wordAlpha))
                        canvas.drawText(box.text, box.x, box.baseline, fill)
                    }
                }
                CaptionStyleType.GLOW -> {
                    if (isCurrent) {
                        fill.color = withAlpha(hl, wordAlpha)
                        fill.setShadowLayer(textSize * 0.38f, 0f, 0f, withAlpha(hl, 0.95f * wordAlpha))
                        canvas.drawText(box.text, box.x, box.baseline, fill)
                        fill.setShadowLayer(textSize * 0.12f, 0f, 0f, withAlpha(hl, wordAlpha))
                        canvas.drawText(box.text, box.x, box.baseline, fill)
                    } else {
                        fill.color = withAlpha(if (word.isKey) hl else textColor, wordAlpha)
                        fill.setShadowLayer(textSize * 0.1f, 0f, textSize * 0.03f, withAlpha(Color.BLACK, 0.6f * wordAlpha))
                        canvas.drawText(box.text, box.x, box.baseline, fill)
                    }
                }
            }
            canvas.restore()
        }

        // Emoji pop above the current key word.
        if (effects.emojiPops && current >= 0) {
            val word = group.words[current]
            val emoji = if (word.isKey) EmphasisDetector.emojiFor(word.text) else null
            if (emoji != null) {
                val box = lay.words[current]
                val s = popCurve(t - word.startMs)
                emojiPaint.textSize = textSize * 1.3f
                emojiPaint.alpha = (255 * alpha).toInt()
                val ex = box.x + box.width / 2f + shifts[current]
                val ey = lay.top - textSize * 0.25f
                canvas.save()
                canvas.scale(s, s, ex, ey - textSize * 0.4f)
                canvas.rotate(-8f * exp(-(t - word.startMs) / 160f), ex, ey)
                canvas.drawText(emoji, ex, ey, emojiPaint)
                canvas.restore()
            }
        }
        canvas.restore()
    }

    private var lookFrom: CaptionLook? = null
    private var lookSafe: CaptionLook? = null

    /** The style's recipe with its values kept in range (worked out once, not every frame). */
    private fun lookOf(style: CaptionStyle): CaptionLook? {
        if (style.look !== lookFrom) { lookFrom = style.look; lookSafe = style.look?.safe() }
        return lookSafe
    }

    /** One word drawn by a [CaptionLook]. */
    private fun drawLookWord(
        canvas: Canvas, box: WordBox, lay: Layout, look: CaptionLook, word: RenderWord, i: Int, current: Int, t: Long, alphaIn: Float, hlIn: Int, textColor: Int,
    ) {
        val size = lay.textSize
        val isCurrent = i == current
        val lt = t - word.startMs
        var alpha = alphaIn * if (isCurrent || current < 0) 1f else if (i > current) look.others * look.ahead else look.others
        if (alpha <= 0.01f) return
        if (look.enter == "rise" || look.enter == "drop" || look.enter == "pop") {
            if (lt < 0) return
            val k = easeOutCubic(lt / 200f)
            alpha *= clamp01(lt / 110f)
            when (look.enter) {
                "rise" -> canvas.translate(0f, (1f - k) * size * 0.55f)
                "drop" -> canvas.translate(0f, (k - 1f) * size * 0.55f)
                else -> popCurve(lt).let { canvas.scale(it, it, box.x + box.width / 2f, box.baseline - size * 0.35f) }
            }
        }
        val hl = if (look.colors.isEmpty()) hlIn else look.colors[i % look.colors.size]

        // The swipe or line behind the word, growing as it's said.
        if (isCurrent && (look.word == CaptionLook.MARKER || look.word == CaptionLook.UNDERLINE)) {
            val k = easeOutCubic(lt / 170f)
            val pad = size * 0.12f
            val marker = look.word == CaptionLook.MARKER
            val top = box.baseline + if (marker) lay.ascent * 0.76f else size * 0.12f
            val bottom = box.baseline + size * if (marker) 0.16f else 0.23f
            rect.set(box.x - pad, top, box.x - pad + (box.width + pad * 2) * k, bottom)
            boxPaint.color = withAlpha(hl, alpha)
            val r = size * if (marker) min(look.corner, 0.12f) else 0.055f
            canvas.save()
            if (marker) canvas.skew(-0.08f, 0f).also { canvas.translate(0.08f * box.baseline, 0f) }
            canvas.drawRoundRect(rect, r, r, boxPaint)
            canvas.restore()
        }

        val lit = when (look.word) {
            CaptionLook.FILL -> i < current
            CaptionLook.COLOR -> isCurrent || word.isKey
            CaptionLook.SPOKEN -> isCurrent
            CaptionLook.BOX, CaptionLook.MARKER -> !isCurrent && word.isKey
            CaptionLook.UNDERLINE, CaptionLook.NONE -> word.isKey
            else -> isCurrent || word.isKey
        }
        val onBox = isCurrent && (look.word == CaptionLook.BOX || look.word == CaptionLook.MARKER)
        val color = when { onBox -> contrastOn(hl); lit -> hl; else -> textColor }

        fill.letterSpacing = look.spacing
        stroke.letterSpacing = look.spacing
        fill.textSkewX = -look.lean
        stroke.textSkewX = -look.lean
        val outlined = look.outline > 0f && !onBox
        if (outlined) stroke.strokeWidth = size * look.outline * 2f
        if ((look.shadowX != 0f || look.shadowY != 0f) && !onBox) {
            val sx = box.x + size * look.shadowX
            val sy = box.baseline + size * look.shadowY
            if (outlined) { stroke.color = withAlpha(look.shadowColor, alpha); canvas.drawText(box.text, sx, sy, stroke) }
            fill.color = withAlpha(look.shadowColor, alpha)
            canvas.drawText(box.text, sx, sy, fill)
        }
        if (outlined) {
            stroke.color = withAlpha(look.outlineColor, alpha)
            if (look.soft > 0f) stroke.setShadowLayer(size * look.soft, 0f, size * 0.05f, withAlpha(Color.BLACK, 0.5f * alpha))
            canvas.drawText(box.text, box.x, box.baseline, stroke)
            stroke.clearShadowLayer()
        } else if (look.soft > 0f && !onBox) {
            fill.setShadowLayer(size * look.soft, 0f, size * 0.04f, withAlpha(Color.BLACK, 0.6f * alpha))
        }
        fill.color = withAlpha(color, alpha)
        if (look.glow > 0f && isCurrent && !onBox) {
            fill.setShadowLayer(size * look.glow, 0f, 0f, withAlpha(color, 0.95f * alpha))
            canvas.drawText(box.text, box.x, box.baseline, fill)
        }
        val to = look.highlightTo
        if (lit && to != null) fill.shader = android.graphics.LinearGradient(0f, box.baseline + lay.ascent * 0.72f, 0f, box.baseline, color or OPAQUE, to or OPAQUE, android.graphics.Shader.TileMode.CLAMP)
        canvas.drawText(box.text, box.x, box.baseline, fill)
        fill.shader = null
        if (look.word == CaptionLook.FILL && isCurrent) {
            val p = clamp01(lt.toFloat() / (word.endMs - word.startMs).coerceAtLeast(1))
            canvas.save()
            canvas.clipRect(box.x, box.baseline + lay.ascent, box.x + box.width * p, box.baseline + lay.descent)
            fill.clearShadowLayer()
            fill.color = withAlpha(hl, alpha)
            canvas.drawText(box.text, box.x, box.baseline, fill)
            canvas.restore()
        }
        fill.clearShadowLayer()
        fill.letterSpacing = 0f
        stroke.letterSpacing = 0f
        fill.textSkewX = 0f
        stroke.textSkewX = 0f
    }

    /**
     * One strong word (or amount) huge on its own: it lands from slightly bigger with a quick shudder,
     * in the highlight colour, then gives the caption back.
     */
    private fun drawSlam(canvas: Canvas, w: Int, h: Int, t: Long, slam: Slam, style: CaptionStyle) {
        val lt = t - slam.startMs
        val left = slam.endMs - t
        val text = if (style.uppercase) slam.text.uppercase() else slam.text
        val tf = fonts.forText(style.font, text)
        var size = baseTextSize(w, h, style) * 2.3f
        fill.typeface = tf
        fill.textSize = size
        val maxW = w * 0.9f
        val tw0 = fill.measureText(text)
        if (tw0 > maxW) size *= maxW / tw0
        fill.textSize = size
        stroke.typeface = tf
        stroke.textSize = size
        val tw = fill.measureText(text)
        val k = easeOutCubic(lt / 130f)
        val sc = 1.6f - 0.6f * k
        val alpha = min(clamp01(lt / 50f), clamp01(left / 120f))
        if (alpha <= 0.01f) return
        // The hit: the picture dims behind the word, with a quick white pop as it lands.
        canvas.drawColor(withAlpha(Color.BLACK, 0.2f * alpha))
        if (lt < 110) canvas.drawColor(withAlpha(Color.WHITE, 0.3f * (1f - lt / 110f)))
        val e = exp(-lt / 90f)
        val shakeX = size * 0.065f * e * kotlin.math.sin(lt / 12f)
        val cx = w / 2f
        val cy = (h * style.basePlace.y).coerceIn(h * 0.2f, h * 0.8f)
        val baseline = cy + size * 0.35f
        canvas.save()
        canvas.translate(shakeX, 0f)
        canvas.rotate(-3f, cx, cy)
        canvas.scale(sc, sc, cx, cy)
        val box = WordBox(text, tf, cx - tw / 2f, baseline, tw, 0)
        drawStroked(canvas, box, style.highlightColor, alpha, size * 0.075f, size)
        canvas.restore()
    }

    private fun drawStroked(canvas: Canvas, box: WordBox, color: Int, alpha: Float, strokeWidth: Float, textSize: Float) {
        stroke.strokeWidth = strokeWidth * 2f
        stroke.color = withAlpha(Color.BLACK, alpha)
        stroke.setShadowLayer(textSize * 0.08f, 0f, textSize * 0.05f, withAlpha(Color.BLACK, 0.45f * alpha))
        canvas.drawText(box.text, box.x, box.baseline, stroke)
        stroke.clearShadowLayer()
        fill.color = withAlpha(color, alpha)
        canvas.drawText(box.text, box.x, box.baseline, fill)
    }

    private fun wordRect(box: WordBox, lay: Layout, out: RectF) {
        val padH = lay.textSize * 0.2f
        val padV = lay.textSize * 0.1f
        out.set(box.x - padH, box.baseline + lay.ascent * 0.82f - padV, box.x + box.width + padH, box.baseline + lay.descent * 0.7f + padV)
    }

    private fun drawProgress(canvas: Canvas, w: Int, h: Int, t: Long, total: Long, style: CaptionStyle) {
        val barH = h * 0.0065f
        boxPaint.color = Color.argb(70, 255, 255, 255)
        canvas.drawRect(0f, 0f, w.toFloat(), barH, boxPaint)
        boxPaint.color = style.highlightColor
        canvas.drawRect(0f, 0f, w * clamp01(t.toFloat() / total), barH, boxPaint)
    }

    private val badgeIcon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    /** The icon or handle that stays in a corner, clear of where Reels, TikTok and Shorts put their buttons. */
    private fun drawBadge(canvas: Canvas, w: Int, h: Int, b: com.reelcap.app.data.CornerBadge, bars: Boolean) {
        val u = min(w.toFloat(), h * 9 / 16f) / 100f
        val ph = 12f * u
        val bg = b.bg ?: Color.WHITE
        val ink = if (com.reelcap.app.data.CardColors.light(bg)) 0xFF111114.toInt() else Color.WHITE
        val icon = if (b.icon.isEmpty()) 0f else 6.8f * u
        fill.typeface = fonts.label
        fill.textSize = 4.6f * u
        fill.textAlign = Paint.Align.LEFT
        fill.clearShadowLayer()
        val tw = if (b.text.isEmpty()) 0f else fill.measureText(b.text)
        val side = if (tw == 0f) (ph - icon) / 2 else 3.6f * u
        val gap = if (icon > 0f && tw > 0f) 2.2f * u else 0f
        val pw = side * 2 + icon + gap + tw
        val tall = h > w
        val l = if (b.corner.left) 5f * u else w - 5f * u - pw
        val t = if (b.corner.top) h * (if (bars) 0.105f else if (tall) 0.075f else 0.05f) else h * (if (tall) 0.86f else if (bars) 0.895f else 0.95f) - ph
        boxPaint.color = bg
        boxPaint.setShadowLayer(2.4f * u, 0f, 0.8f * u, 0x40000000)
        rect.set(l, t, l + pw, t + ph)
        canvas.drawRoundRect(rect, ph / 2, ph / 2, boxPaint)
        boxPaint.clearShadowLayer()
        if (icon > 0f) {
            badgeIcon.color = ink
            badgeIcon.strokeWidth = 0.62f * u
            TopicIcons.draw(canvas, b.icon, l + side + icon / 2, t + ph / 2, icon, badgeIcon)
        }
        if (tw > 0f) {
            fill.color = ink
            canvas.drawText(b.text, l + side + icon + gap, t + ph / 2 + fill.textSize * 0.35f, fill)
        }
    }

    private fun drawHook(canvas: Canvas, w: Int, h: Int, t: Long, effects: Effects) {
        val textSize = min(w, h) * 0.062f
        fill.typeface = fonts.hook
        fill.textSize = textSize
        fill.clearShadowLayer()
        val maxWidth = w * 0.78f
        val lines = mutableListOf<String>()
        var line = ""
        effects.hookText.trim().split(Regex("\\s+")).forEach { token ->
            val candidate = if (line.isEmpty()) token else "$line $token"
            if (line.isNotEmpty() && fill.measureText(candidate) > maxWidth) { lines += line; line = token } else line = candidate
        }
        if (line.isNotEmpty()) lines += line
        if (lines.isEmpty()) return
        val lineH = textSize * 1.18f
        val widest = lines.maxOf { fill.measureText(it) }
        val padH = textSize * 0.6f
        val padV = textSize * 0.45f
        val cx = w / 2f
        val top = h * 0.12f
        rect.set(cx - widest / 2 - padH, top, cx + widest / 2 + padH, top + lineH * lines.size + padV * 2 - textSize * 0.18f)
        val fadeOut = 1f - clamp01((t - (effects.hookDurationMs - 260)) / 260f)
        val s = popCurve(t)
        canvas.save()
        canvas.scale(s, s, cx, rect.centerY())
        boxPaint.color = withAlpha(0xFFF2EDE4.toInt(), fadeOut)
        canvas.drawRoundRect(rect, textSize * 0.4f, textSize * 0.4f, boxPaint)
        fill.color = withAlpha(Color.BLACK, fadeOut)
        fill.textAlign = Paint.Align.CENTER
        lines.forEachIndexed { i, l -> canvas.drawText(l, cx, top + padV + textSize * 0.82f + i * lineH, fill) }
        fill.textAlign = Paint.Align.LEFT
        canvas.restore()
    }

    companion object {
        const val FADE_MS = 600L
        private const val OPAQUE = 0xFF000000.toInt()

        /** Scale spring for "pop": 0.6 → ~1.07 → 1.0 in ~250 ms. */
        fun popCurve(tMs: Long): Float {
            if (tMs <= 0) return 0.6f
            val t = tMs.toFloat()
            return 1f - 0.4f * exp(-t / 62f) * cos(t / 36f)
        }

        /** 0 → 1 with a small overshoot, used for word emphasis. */
        fun springIn(tMs: Long): Float {
            val t = tMs.toFloat()
            return 1f - exp(-t / 55f) * cos(t / 42f)
        }

        fun easeOutCubic(x: Float): Float = 1f - (1f - clamp01(x)).pow(3)
        fun clamp01(x: Float) = x.coerceIn(0f, 1f)
        fun lerp(a: Float, b: Float, k: Float) = a + (b - a) * k

        fun withAlpha(color: Int, alpha: Float): Int {
            val a = (Color.alpha(color) * alpha.coerceIn(0f, 1f)).toInt()
            return (color and 0x00FFFFFF) or (a shl 24)
        }

        fun contrastOn(color: Int): Int {
            val l = 0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)
            return if (l > 150) Color.BLACK else Color.WHITE
        }
    }
}
