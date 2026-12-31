package com.reelcap.app.caption

import com.reelcap.app.data.Graphic
import com.reelcap.app.data.Project
import com.reelcap.app.data.SceneKind
import com.reelcap.app.data.TimeMap
import kotlin.math.pow

/** The shape of the frame and where the speaker's face is in it (0..1 from the top), so a scene can frame them. */
data class SceneFrame(val aspect: Float = 9f / 16f, val headY: Float = 0.36f)

/** A rectangle as fractions of the frame. */
data class SceneRect(val l: Float, val t: Float, val r: Float, val b: Float) {
    val w get() = r - l
    val h get() = b - t
    val cx get() = (l + r) / 2f
    val cy get() = (t + b) / 2f
}

/**
 * The timing and geometry of full-screen scenes, shared by the scene drawing, the camera and the export.
 * Pure maths: the same time always gives the same picture.
 */
object Scenes {
    const val ENTER_MS = 420f
    const val EXIT_MS = 320f
    /** The speaker takes a little longer to settle into the card, so it reads as one smooth move. */
    const val CARD_IN_MS = 620f
    const val CARD_OUT_MS = 440f
    const val MIN_MS = 1500L
    const val MAX_MS = 8000L

    private val FULL = SceneRect(0f, 0f, 1f, 1f)

    /** How far a scene has come in (0..1), then gone out again. */
    fun cover(r: RenderGraphic, t: Long): Float = phase(r, t, ENTER_MS, EXIT_MS)

    /** How far the speaker has moved into the card. */
    fun card(r: RenderGraphic, t: Long): Float = phase(r, t, CARD_IN_MS, CARD_OUT_MS)

    private fun phase(r: RenderGraphic, t: Long, inMs: Float, outMs: Float): Float {
        if (t < r.startMs || t >= r.endMs) return 0f
        // A very short scene still gets in and out: both moves shrink to fit.
        val fit = ((r.endMs - r.startMs) / (inMs + outMs + 200f)).coerceAtMost(1f)
        val a = glide((t - r.startMs) / (inMs * fit))
        val b = glide((r.endMs - t) / (outMs * fit))
        return minOf(a, b)
    }

    /** Fast away, long soft landing; never past 1, so the picture always reaches the edges of its card. */
    fun glide(x: Float): Float {
        val k = x.coerceIn(0f, 1f)
        return if (k >= 1f) 1f else ((1f - 2f.pow(-9f * k)) / (1f - 2f.pow(-9f))).coerceIn(0f, 1f)
    }

    /** Whether [g] keeps the speaker on screen, in a card. */
    fun keepsSpeaker(g: Graphic) = g.isScene && (kind(g) == SceneKind.WITH_YOU || art(g)?.you != null)

    /** Whether the speaker, cut out, stands in front of [g]. A scene that has them in a card already doesn't need that too. */
    fun inFront(g: Graphic) = g.isScene && g.front && !keepsSpeaker(g)

    /**
     * [g] with the speaker in front of it, or without. The one that has them in a card turns into its title and points:
     * they can't be in both.
     */
    fun withFront(g: Graphic, on: Boolean): Graphic = when {
        !on || !g.isScene -> g.copy(front = false)
        kind(g) == SceneKind.WITH_YOU -> {
            val points = items(g.label, 3)
            if (points.size < 2) g.copy(design = SceneKind.WORDS, label = g.prefix.ifBlank { points.firstOrNull() ?: "Your idea" }, prefix = "", front = true)
            else g.copy(design = SceneKind.LIST, front = true)
        }
        // A drawing with a window for them does without it.
        art(g)?.you != null -> g.copy(art = g.art?.replace(Regex("""<you\b[^>]*?(/>|>\s*</you\s*>)"""), ""), front = true)
        else -> g.copy(front = true)
    }

    /** Where the head comes to, from the top of a tall and of a wide frame. The scene's own words stay over it, or beside. */
    const val HEAD_TALL = 0.43f
    private const val HEAD_WIDE = 0.16f

    /**
     * Where the whole filmed picture goes, in fractions of the frame (it may reach past it), so that somebody who takes up
     * [body] of it stands in front of a scene. Their head comes under the scene's words and they stand on the lower edge.
     * Where the filmed picture cut them off at a side they reach the side of the frame too, so no straight cut shows.
     * [aspect] is the shape of the frame, [filmed] that of the picture.
     */
    fun spot(aspect: Float, body: SceneRect, filmed: Float): SceneRect {
        val wide = aspect > 0.95f
        val head = if (wide) HEAD_WIDE else HEAD_TALL
        val left = body.l < EDGE
        val right = body.r > 1f - EDGE
        // The height of the whole filmed picture, in frame heights. From the head to the lower edge they fill what is there.
        val floor = if (body.b < 0.97f) 0.97f else 1f
        var high = (floor - head) / body.h.coerceAtLeast(0.1f)
        if (wide) high = minOf(high, 0.5f * aspect / filmed / body.w.coerceAtLeast(0.05f))
        // As wide as the frame when both sides were cut off.
        else if (left && right) high = maxOf(high, aspect / filmed)
        // Somebody far away isn't blown up until they are a blur.
        high = high.coerceIn(0.3f, 2.2f)
        val broad = high * filmed / aspect
        val x = when {
            wide -> if (right) 1f - broad else 0.74f - body.cx * broad
            left && right -> within(0.5f - body.cx * broad, 1f - broad, 0f)
            left -> 0f
            right -> 1f - broad
            else -> 0.5f - body.cx * broad
        }
        // With more of them than fits, the head stays where it is and the rest goes under the edge.
        val y = maxOf(head - body.t * high, floor - body.b * high)
        return SceneRect(x, y, x + broad, y + high)
    }

    private const val EDGE = 0.02f

    /** The drawing of a scene Spark drew itself. */
    fun art(g: Graphic): SceneArt? = if (g.design == SceneKind.DRAWN) g.art?.let { SceneArt.of(it) } else null

    fun kind(g: Graphic): Int = when {
        // A drawing that can't be read shows its name in big words instead.
        g.design == SceneKind.DRAWN -> if (art(g) != null) SceneKind.DRAWN else SceneKind.WORDS
        else -> g.design.takeIf { it in g.type.designs.indices } ?: SceneKind.WORDS
    }

    /** Where the speaker's card sits: under the words on a tall frame, beside them on a wide one. */
    fun cardRect(aspect: Float): SceneRect = when {
        aspect < 0.7f -> SceneRect(0.07f, 0.475f, 0.93f, 0.885f)
        aspect < 0.95f -> SceneRect(0.10f, 0.46f, 0.90f, 0.93f)
        aspect < 1.2f -> SceneRect(0.52f, 0.10f, 0.94f, 0.90f)
        else -> SceneRect(0.53f, 0.10f, 0.95f, 0.90f)
    }

    /** The speaker's card in scene [g]: where the drawing leaves a window, or the usual place. */
    fun cardRect(g: Graphic, aspect: Float): SceneRect = art(g)?.window(aspect) ?: cardRect(aspect)

    /** The card at [k] on its way from the whole frame. */
    fun cardAt(aspect: Float, k: Float, c: SceneRect = cardRect(aspect)): SceneRect {
        fun mix(a: Float, b: Float) = a + (b - a) * k
        return SceneRect(mix(FULL.l, c.l), mix(FULL.t, c.t), mix(FULL.r, c.r), mix(FULL.b, c.b))
    }

    /**
     * Moves [cam] from where it is to the framing that puts the face in the card, [k] of the way.
     * The picture scales around ([PIVOT_X], [PIVOT_Y]) like every other camera move, and always covers the card.
     */
    fun aim(cam: Camera, frame: SceneFrame, k: Float, c: SceneRect = cardRect(frame.aspect)) {
        if (k <= 0f) return
        // A hair bigger than the card, so rounding never shows an edge.
        val s = maxOf(c.w, c.h) * 1.015f
        // The face a little above the middle of the card, then held inside what the picture can cover.
        val dx = within(c.cx - PIVOT_X - (0.5f - PIVOT_X) * s, c.r - PIVOT_X - (1f - PIVOT_X) * s, c.l - PIVOT_X + PIVOT_X * s)
        val dy = within(c.t + c.h * 0.44f - PIVOT_Y - (frame.headY - PIVOT_Y) * s, c.b - PIVOT_Y - (1f - PIVOT_Y) * s, c.t - PIVOT_Y + PIVOT_Y * s)
        cam.scale += (s - cam.scale) * k
        cam.dx += (dx - cam.dx) * k
        cam.dy += (dy - cam.dy) * k
        cam.rotation *= 1f - k
    }

    private fun within(v: Float, lo: Float, hi: Float) = maxOf(lo, minOf(hi, v))

    /**
     * The parts of the video (SOURCE ms) in which the speaker is needed cut out: what plays while a scene has them in
     * front of it. Parts with less than [joinMs] between them are one.
     */
    fun cutouts(p: Project, map: TimeMap = p.timeMap(), joinMs: Long = 1500): List<LongRange> {
        val parts = p.graphics.filter { inFront(it) && map.shows(it.atMs) }.flatMap { g ->
            val s = map.toEdited(g.atMs)
            map.sourceRanges(s, minOf(s + g.durationMs, map.videoEndMs))
        }.sortedBy { it.first }
        val out = mutableListOf<LongRange>()
        for (r in parts) {
            val last = out.lastOrNull()
            if (last != null && r.first - last.last < joinMs) out[out.lastIndex] = last.first..maxOf(last.last, r.last) else out += r
        }
        return out
    }

    const val PIVOT_X = 0.5f
    const val PIVOT_Y = 0.4f

    /** The words or items of [g] that come in one after another. */
    fun parts(g: Graphic): List<String> = when (kind(g)) {
        SceneKind.WORDS, SceneKind.QUOTE -> g.label.split(' ', '\n').filter { it.isNotBlank() }
        SceneKind.LIST -> items(g.label, 5)
        SceneKind.WITH_YOU -> items(g.label, 3)
        else -> emptyList()
    }

    fun items(label: String, max: Int): List<String> = label.split('\n', ';').map { it.trim() }.filter { it.isNotEmpty() }.take(max)

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /**
     * When each part of [g] lands, in ms after [start]: on the word itself when it's being said right then
     * ([words] are on the edited timeline), otherwise one after another at an even pace.
     */
    fun beats(g: Graphic, words: List<RenderWord>, start: Long, end: Long): List<Long> {
        val parts = parts(g)
        if (parts.isEmpty()) return emptyList()
        val byWord = kind(g) == SceneKind.WORDS || kind(g) == SceneKind.QUOTE
        val near = words.filter { it.startMs >= start - 350 && it.startMs < end }
        val last = (end - start - if (byWord) 600 else 900).coerceAtLeast(200)
        val found = arrayOfNulls<Long>(parts.size)
        var from = 0
        parts.forEachIndexed { i, p ->
            // An item is known by its longest word, a word by itself.
            val key = if (byWord) norm(p) else p.split(' ').map { norm(it) }.maxByOrNull { it.length }.orEmpty()
            if (key.isEmpty() || (!byWord && key.length < 3)) return@forEachIndexed
            val limit = if (byWord) minOf(near.size, from + 4) else near.size
            for (j in from until limit) {
                val n = norm(near[j].text)
                if (n == key || (!byWord && n.length > 2 && (n.startsWith(key) || key.startsWith(n)))) {
                    found[i] = near[j].startMs - start - LEAD_MS
                    from = j + 1
                    return@forEachIndexed
                }
            }
        }
        val heard = found.count { it != null }
        val step = if (byWord) (if (kind(g) == SceneKind.WORDS) 110L else 75L) else ((last - FIRST_ITEM_MS) / parts.size).coerceIn(140L, 620L)
        val first = if (byWord) FIRST_WORD_MS else FIRST_ITEM_MS
        if (heard < (parts.size * 0.6f)) return List(parts.size) { (first + it * step).coerceAtMost(last) }
        // Ones that weren't heard land between their neighbours; nothing lands before the scene is in, or out of order.
        val out = ArrayList<Long>(parts.size)
        var prev = first - MIN_STEP_MS
        for (i in parts.indices) {
            val next = found[i] ?: (prev + MIN_STEP_MS * 2)
            prev = next.coerceIn(prev + MIN_STEP_MS, maxOf(prev + MIN_STEP_MS, last))
            out += prev
        }
        return out.map { it.coerceAtMost(last) }
    }

    /** True when most of the words of [g] are being said while it's up, so captions would only repeat them. */
    fun spoken(g: Graphic, words: List<RenderWord>, start: Long, end: Long): Boolean {
        val k = kind(g)
        if (k != SceneKind.WORDS && k != SceneKind.QUOTE) return false
        val said = words.filter { it.endMs > start && it.startMs < end }.map { norm(it.text) }.toSet()
        if (said.isEmpty()) return true
        val mine = parts(g).map { norm(it) }.filter { it.isNotEmpty() }
        return mine.isNotEmpty() && mine.count { it in said } >= mine.size * 0.6f
    }

    private const val LEAD_MS = 70L
    private const val FIRST_WORD_MS = 130L
    private const val FIRST_ITEM_MS = 420L
    private const val MIN_STEP_MS = 60L
}
