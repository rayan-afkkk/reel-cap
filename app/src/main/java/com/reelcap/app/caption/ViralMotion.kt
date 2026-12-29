package com.reelcap.app.caption

import com.reelcap.app.data.TimeMap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Where the camera is at one moment: zoom, a shift as a fraction of the frame (right / down), and a tilt in degrees. */
class Camera {
    var scale = 1f
    var dx = 0f
    var dy = 0f
    var rotation = 0f

    fun reset() { scale = 1f; dx = 0f; dy = 0f; rotation = 0f }
}

/** A framing held from [startMs] (edited time) until the next one. Framings change on a hard cut, never a ramp. */
data class Shot(val startMs: Long, val scale: Float, val dx: Float)

/** A word (or a number like "fifty thousand") shown huge on its own while it's said. */
data class Slam(val startMs: Long, val endMs: Long, val text: String)

/**
 * The motion that makes a talking video feel edited: the framing jumps between wide, tight and
 * off-centre shots at cuts and every couple of seconds, each shot creeps in slowly, the video opens
 * with a quick zoom-out, the strongest words land with a shake and a big-word slam, and section
 * breaks get a white flash. Everything is a pure function of edited time, shared by preview and export.
 */
class MotionPlan(
    val shots: List<Shot>,
    val shakes: List<Long>,
    val flashes: List<Long>,
    val slams: List<Slam>,
    /** Small zoom pulses on highlighted words, so the frame keeps breathing between bigger hits. */
    val pulses: List<Long> = emptyList(),
    /** Only plain cuts between framings and a slow creep: titles carry the energy. */
    val calm: Boolean = false,
) {
    fun camera(t: Long, out: Camera) {
        val idx = shotIndexAt(t)
        val shot = shots.getOrNull(idx)
        val since = (t - (shot?.startMs ?: 0L)).coerceAtLeast(0L)
        if (calm) {
            out.scale = (shot?.scale ?: 1f) * (1f + CALM_PUSH * easeOut(since / PUSH_MS.toFloat()))
            val room = (out.scale - 1f) / 2f
            out.dx = (shot?.dx ?: 0f).coerceIn(-room, room)
            out.dy = 0f
            out.rotation = 0f
            return
        }
        var s = (shot?.scale ?: 1f) * (1f + PUSH * easeOut(since / PUSH_MS.toFloat()))
        // Every reframe lands with a snap: overshoot in, then settle, like a hard zoom cut.
        if (shot != null && shot.startMs > 0 && since < SNAP_MS) s *= 1f + SNAP * (1f - easeOut(since / SNAP_MS.toFloat()))
        if (t < OPEN_MS) s *= 1f + OPEN_ZOOM * (1f - easeOut(t / OPEN_MS.toFloat()))
        var dx = shot?.dx ?: 0f
        // A whip into each new framing: it slides in from one side, alternating, and settles.
        if (shot != null && shot.startMs > 0 && since < WHIP_MS) {
            dx += (if (idx % 2 == 0) WHIP else -WHIP) * (1f - easeOut(since / WHIP_MS.toFloat()))
        }
        for (p in pulses) {
            val lt = t - p
            if (lt in 0 until PULSE_MS) s *= 1f + PULSE * (1f - easeOut(lt / PULSE_MS.toFloat()))
        }
        var dy = 0f
        var rot = 0f
        for (st in shakes) {
            val lt = t - st
            if (lt < 0 || lt > SHAKE_MS) continue
            val e = exp(-lt / 110f)
            dx += 0.024f * e * sin(lt / 13f)
            dy += 0.017f * e * cos(lt / 17f)
            rot += 1.8f * e * sin(lt / 21f)
            s *= 1f + 0.11f * e
        }
        s = s.coerceAtMost(MAX_SCALE)
        // A shift or tilt must never reveal an edge: keep it inside what the zoom gives.
        val lim = ((s - 1f) / 2f).coerceAtLeast(0f)
        out.scale = s
        out.dx = dx.coerceIn(-lim, lim)
        out.dy = dy.coerceIn(-lim, lim)
        out.rotation = rot
    }

    fun shotAt(t: Long): Shot? = shots.getOrNull(shotIndexAt(t))

    private fun shotIndexAt(t: Long): Int {
        var lo = 0
        var hi = shots.lastIndex
        var idx = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (shots[mid].startMs <= t) { idx = mid; lo = mid + 1 } else hi = mid - 1
        }
        return idx
    }

    fun slamAt(t: Long): Slam? = slams.firstOrNull { t >= it.startMs && t < it.endMs }

    /** White flash strength 0..1 at [t]. */
    fun flashAt(t: Long): Float {
        for (f in flashes) {
            val lt = t - f
            if (lt in 0 until FLASH_MS) return FLASH_PEAK * (1f - easeOut(lt / FLASH_MS.toFloat()))
        }
        return 0f
    }

    companion object {
        const val PUSH = 0.07f
        const val CALM_PUSH = 0.025f
        const val PUSH_MS = 2400L
        const val OPEN_MS = 700L
        const val OPEN_ZOOM = 0.38f
        const val SNAP = 0.09f
        const val SNAP_MS = 200L
        const val WHIP = 0.04f
        const val WHIP_MS = 200L
        const val PULSE = 0.035f
        const val PULSE_MS = 260L
        const val MAX_SCALE = 1.75f
        const val SHAKE_MS = 360L
        const val FLASH_MS = 200L
        const val FLASH_PEAK = 0.8f

        fun easeOut(x: Float): Float = 1f - (1f - x.coerceIn(0f, 1f)).pow(3)
    }
}

object ViralMotion {
    /** The framings it cycles through: wide, tight, and medium shots set off to either side. */
    private val WIDE = 1.04f to 0f
    private val TIGHT = 1.42f to 0f
    private val LEFT = 1.24f to 0.075f
    private val RIGHT = 1.24f to -0.075f
    private val CYCLE = listOf(TIGHT, WIDE, LEFT, TIGHT, WIDE, RIGHT)
    /** With titles over the head the framing stays close to what was filmed, so the head never moves into them. */
    private val CALM = listOf(1.12f to 0f, 1f to 0f, 1.08f to 0.03f, 1.12f to 0f, 1f to 0f, 1.08f to -0.03f)

    /** Something on screen changes at least this often. */
    const val BEAT_MS = 1900L
    /** Cuts closer together than this keep the framing, so quick cuts don't flicker. */
    const val MIN_SHOT_MS = 800L
    const val SLAM_GAP_MS = 4200L
    const val SHAKE_GAP_MS = 2400L
    const val FLASH_GAP_MS = 5000L
    const val PULSE_GAP_MS = 1500L
    /** A pause at least this long that was cut out marks a new section: it gets a flash. */
    const val SECTION_PAUSE_MS = 800L

    private val IMPACT = setOf(
        "never", "stop", "free", "secret", "million", "millions", "billion", "insane", "crazy", "money", "zero",
        "biggest", "worst", "mistake", "mistakes", "truth", "nobody", "everyone", "everything", "best", "huge", "viral",
        "rich", "broke", "fired", "quit", "banned", "illegal", "impossible", "guaranteed", "instantly", "double", "triple",
        // Roman Urdu / Hindi, Spanish, Portuguese, French, Indonesian, Italian
        "kabhi", "paisa", "paise", "sabse", "galti", "sach", "kamaal", "zabardast", "nunca", "gratis", "secreto",
        "dinero", "dinheiro", "segredo", "jamais", "gratuit", "argent", "rahasia", "uang",
        "soldi", "denaro", "segreto", "errore", "errori", "verità", "incredibile", "impossibile", "nessuno", "migliore", "peggiore",
    )
    private val NUMBER_TAIL = setOf(
        "hundred", "thousand", "million", "billion", "k", "dollars", "dollar", "bucks", "percent", "%", "rupees", "rupay", "lakh",
        "crore", "hazar", "hazaar", "mil", "millones", "mila", "milioni", "miliardi", "reais", "euros", "pounds", "times", "x",
    )
    private val NUMBER_WORDS = setOf(
        "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "twenty", "thirty", "forty", "fifty",
        "sixty", "seventy", "eighty", "ninety", "hundred", "thousand", "million", "billion",
    )

    private fun clean(s: String) = s.lowercase().trim { !it.isLetterOrDigit() && it != '%' && it != '$' }

    /** Words that hit hard enough to slam: amounts, and a short list of strong words. */
    fun isImpact(text: String): Boolean {
        val w = clean(text)
        if (w.isEmpty()) return false
        if (w.any { it.isDigit() }) return w.length >= 2 || w.contains('%') || w.contains('$')
        return w in IMPACT || w in NUMBER_WORDS
    }

    /** [calm]: titles are on. They carry the strong words, so there are no slams, shakes or flashes. */
    fun plan(groups: List<RenderGroup>, map: TimeMap, durationMs: Long, calm: Boolean = false): MotionPlan {
        val words = groups.flatMap { it.words }
        val end = durationMs - 500

        // Cuts (edited time) and how long the pause was that each one removed.
        // A change of speed with nothing cut out between is not a cut.
        val cuts = (1 until map.segments.size).map { i -> map.offsetOf(i) to kotlin.math.abs(map.segments[i].startMs - map.segments[i - 1].endMs) }.filter { it.second > 0 }

        // Shots: change at cuts (unless the last change was very recent) and on a beat at a caption start.
        val shots = mutableListOf(Shot(0, if (calm) 1f else WIDE.first, WIDE.second))
        var next = 0
        fun add(t: Long) {
            val (s, dx) = (if (calm) CALM else CYCLE)[next % CYCLE.size]
            shots += Shot(t, s, dx)
            next++
        }
        val candidates = (cuts.map { it.first to true } + groups.map { it.startMs to false }).sortedBy { it.first }
        for ((t, isCut) in candidates) {
            if (t <= 0 || t >= end) continue
            val since = t - shots.last().startMs
            // A beat right before a cut would leave the cut itself without a new framing: let the cut take it.
            val cutSoon = !isCut && cuts.any { it.first > t && it.first - t < MIN_SHOT_MS }
            if ((isCut && since >= MIN_SHOT_MS) || (since >= BEAT_MS && !cutSoon)) add(t)
        }

        if (calm) return MotionPlan(shots, emptyList(), emptyList(), emptyList(), calm = true)

        // Slams on the strongest words, amounts first ("fifty thousand dollars" beats "zero"), kept well apart.
        class Pick(val i: Int, val j: Int, val score: Int)
        val picks = mutableListOf<Pick>()
        for (i in words.indices) {
            val w = words[i]
            if (w.startMs < 1200 || w.startMs >= end) continue
            if (!(w.isKey || clean(w.text).any { it.isDigit() }) || !isImpact(w.text)) continue
            var j = i
            while (j + 1 < words.size && j - i < 2 && words[j + 1].startMs - words[j].endMs < 300 &&
                clean(words[j + 1].text).let { it in NUMBER_TAIL || (it in NUMBER_WORDS && clean(words[j].text) in NUMBER_WORDS) }
            ) j++
            val c = clean(w.text)
            val amount = c.any { it.isDigit() } || c in NUMBER_WORDS
            picks += Pick(i, j, (if (amount) 3 else 2) + (j - i))
        }
        val chosen = mutableListOf<Pick>()
        for (p in picks.sortedWith(compareByDescending<Pick> { it.score }.thenBy { words[it.i].startMs })) {
            val t = words[p.i].startMs
            if (chosen.none { abs(words[it.i].startMs - t) < SLAM_GAP_MS }) chosen += p
        }
        val slams = chosen.sortedBy { words[it.i].startMs }.map { p ->
            val start = words[p.i].startMs
            // Long enough to read, short enough not to hold up the next caption for long.
            val stop = (words[p.j].endMs + 200).coerceIn(start + 550, start + 1400)
            Slam(start, min(stop, end + 400), words.subList(p.i, p.j + 1).joinToString(" ") { it.text.trim() })
        }

        // Every slam lands with a shake; other strong words get one too when there's room.
        val shakes = slams.map { it.startMs }.toMutableList()
        for (p in picks) {
            val t = words[p.i].startMs
            if (shakes.none { abs(it - t) < SHAKE_GAP_MS }) shakes += t
        }
        shakes.sort()

        // Flashes where a long pause was cut out: a new section starts there.
        val flashes = mutableListOf<Long>()
        for ((t, pause) in cuts) {
            if (pause < SECTION_PAUSE_MS || t < 1500 || t >= end) continue
            if (flashes.isNotEmpty() && t - flashes.last() < FLASH_GAP_MS) continue
            if (flashes.size >= 5) break
            flashes += t
        }
        // Pulses on the other highlighted words, kept apart from the shakes and from each other.
        val pulses = mutableListOf<Long>()
        for (w in words) {
            if (!w.isKey || w.startMs < 900 || w.startMs >= end) continue
            if (shakes.any { abs(it - w.startMs) < 500 } || pulses.lastOrNull()?.let { w.startMs - it < PULSE_GAP_MS } == true) continue
            pulses += w.startMs
        }
        return MotionPlan(shots, shakes, flashes, slams, pulses)
    }
}
