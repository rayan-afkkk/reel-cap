package com.reelcap.app.caption

import com.reelcap.app.data.Graphic
import com.reelcap.app.data.SceneKind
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
