package com.reelcap.app.audio

import com.reelcap.app.data.Segment
import com.reelcap.app.data.Word
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * When someone is talking in a recording and when not, in steps of [STEP_MS]. Two things decide it together:
 * the voice detector (hears a voice through room noise, traffic or a fan, but runs over short gaps) and how
 * loud each moment is compared with this recording's own voice and background (finds the short gaps).
 */
class SpeechMap private constructor(
    private val talking: BooleanArray,
    private val endMs: Long,
    /** Loudness of each step, how loud the voice is, and the quietest the recording gets, all in dB. */
    private val db: FloatArray = FloatArray(0),
    private val voiceDb: Float = -120f,
    private val floorDb: Float = -120f,
) {

    /** One stretch of talking or of quiet, in steps. */
    private class Run(val from: Int, val until: Int, val talk: Boolean)

    private val runs: List<Run> = buildList {
        var i = 0
        while (i < talking.size) {
            var j = i
            while (j < talking.size && talking[j] == talking[i]) j++
            add(Run(i, j, talking[i]))
            i = j
        }
    }

    val hasSpeech: Boolean get() = talking.any { it }

    /**
     * The pauses to cut. A little quiet stays on each side, so no word loses its start or its last sound.
     * [strength] goes from -1 (only long pauses) to 1 (every small gap). A word with no talking under it
     * (typed by hand, or whispered) keeps its place.
     */
    fun pauses(tight: Boolean, strength: Float = 0f, words: List<Word> = emptyList(), tuning: Pacing = Pacing(), videoMs: Long = endMs): List<Segment> {
        if (!hasSpeech) return emptyList()
        val k = 1f - 0.25f * strength.coerceIn(-1f, 1f)
        val longer = if (tight) 1f else 1.8f
        val least = (tuning.minMs * longer * k).toLong()
        val after = (tuning.afterMs * (if (tight) 1f else 1.4f) * k).toLong()
        val before = (tuning.beforeMs * (if (tight) 1f else 1.6f) * k).toLong()
        val held = words.filter { w -> !spoken(w.startMs, w.endMs) }.map { Segment(it.startMs - 60, it.endMs + 60) }.sortedBy { it.startMs }
        val out = mutableListOf<Segment>()
        for (r in runs) {
            if (r.talk) continue
            val a = r.from * STEP_MS
            val b = if (r.until == talking.size) endMs else r.until * STEP_MS
            val opens = r.from == 0
            val closes = r.until == talking.size
            if (b - a < (if (closes) maxOf(least, END_MS + SHORTEST_MS) else least)) continue
            val cut = Segment(if (opens) 0 else a + if (closes) END_MS else after, if (closes) maxOf(b, videoMs) else b - before)
            var from = cut.startMs
            for (h in held) {
                if (h.endMs <= from || h.startMs >= cut.endMs) continue
                if (h.startMs - from >= SHORTEST_MS) out += Segment(from, h.startMs)
                from = h.endMs
            }
            if (cut.endMs - from >= SHORTEST_MS) out += Segment(from, cut.endMs)
        }
        return out
    }

    /**
     * How long something goes on in [parts] that is worth hearing: nearly as loud as the voice, and well over the hum the
     * recording always has. A game, a crowd or a machine does that; a room, a fan or the rain between two sentences doesn't.
     */
    fun lively(parts: List<Segment>): Long {
        val line = max(voiceDb - LIVELY_UNDER_VOICE_DB, floorDb + LIVELY_OVER_FLOOR_DB)
        return parts.sumOf { p -> steps(p.startMs, p.endMs).count { !talking[it] && db.getOrElse(it) { -120f } > line } } * STEP_MS
    }

    /**
     * [words] with their times moved onto the talking. The caption engine stretches each word until the next
     * one starts, so a word before a pause used to last through all of it.
     */
    fun fit(words: List<Word>): List<Word> {
        if (!hasSpeech || words.isEmpty()) return words
        val out = words.sortedBy { it.startMs }.toMutableList()
        for (i in out.indices) {
            val w = out[i]
            // Talking under this word, split where there is a real gap.
            val parts = parts(w.startMs, w.endMs)
            if (parts.isEmpty()) {
                out[i] = snap(w)
                continue
            }
            // The engine is good at where a word starts, not where it ends: the first real stretch is the word,
            // unless it's only the tail of the one before.
            val real = (w.text.length * 26L).coerceIn(80, 220)
            val main = parts.firstOrNull { it.endMs - it.startMs >= real } ?: parts.maxBy { it.endMs - it.startMs }
            // Talking after the gap belongs to the next word: it starts there, not at the next step.
            val next = out.getOrNull(i + 1)
            val rest = parts.lastOrNull()?.takeIf { it.startMs > main.endMs }
            if (rest != null && next != null && next.startMs - w.endMs < 80) out[i + 1] = next.copy(startMs = min(next.startMs, rest.startMs))
            out[i] = w.copy(
                startMs = max(w.startMs, main.startMs - 40),
                endMs = min(w.endMs, main.endMs + 60),
            )
        }
        // Never two words at once: neighbours that ended up on the same sound share it by their length.
        for (i in 1 until out.size) {
            val a = out[i - 1]
            val b = out[i]
            if (b.startMs >= a.endMs) continue
            val until = maxOf(a.endMs, b.endMs, a.startMs + 80)
            val share = (a.text.length + 1f) / (a.text.length + b.text.length + 2f)
            val mid = if (b.startMs > a.startMs + 40) b.startMs else a.startMs + ((until - a.startMs) * share).toLong().coerceAtLeast(40)
            out[i - 1] = a.copy(endMs = mid)
            out[i] = b.copy(startMs = mid, endMs = maxOf(until, mid + 40))
        }
        return out
    }

    /** Is anyone talking between these times? */
    fun spoken(fromMs: Long, toMs: Long): Boolean = steps(fromMs, toMs).any { talking[it] }

    private fun steps(fromMs: Long, toMs: Long): IntRange {
        val a = (fromMs / STEP_MS).toInt().coerceIn(0, talking.size)
        val b = ((toMs + STEP_MS - 1) / STEP_MS).toInt().coerceIn(a, talking.size)
        return a until b
    }

    private fun parts(fromMs: Long, toMs: Long): List<Segment> {
        val out = mutableListOf<Segment>()
        for (i in steps(fromMs, toMs)) {
            if (!talking[i]) continue
            val s = max(i * STEP_MS, fromMs)
            val e = min((i + 1) * STEP_MS, toMs)
            val last = out.lastOrNull()
            if (last != null && s - last.endMs < WORD_GAP_MS) out[out.lastIndex] = last.copy(endMs = e) else out += Segment(s, e)
        }
        return out
    }

    /** A word the engine placed in the quiet right beside talking goes to the talking. One far from any stays. */
    private fun snap(w: Word): Word {
        val at = steps(w.startMs, w.endMs)
        val ahead = (at.last.coerceAtLeast(at.first) until talking.size).firstOrNull { talking[it] }?.let { it * STEP_MS }
        val behind = (minOf(at.first, talking.size) - 1 downTo 0).firstOrNull { talking[it] }?.let { (it + 1) * STEP_MS }
        val toNext = ahead?.let { it - w.endMs } ?: Long.MAX_VALUE
        val toLast = behind?.let { w.startMs - it } ?: Long.MAX_VALUE
        if (min(toNext, toLast) > NEAR_MS) return w
        val len = (w.endMs - w.startMs).coerceIn(80, 220)
        return if (toNext <= toLast) w.copy(startMs = ahead!!, endMs = ahead + len) else w.copy(startMs = (behind!! - len).coerceAtLeast(0), endMs = behind)
    }

    /** How a pause is cut: the shortest one that goes, and how much quiet stays after the last word and before the next. */
    data class Pacing(val minMs: Int = 300, val afterMs: Int = 110, val beforeMs: Int = 70)

    companion object {
        /** The voice detector gives one answer for each 512 samples. */
        const val STEP = 512
        const val STEP_MS = STEP * 1000L / AudioDecoder.SAMPLE_RATE
        private const val WORD_GAP_MS = 190L
        private const val NEAR_MS = 700L
        private const val SHORTEST_MS = 100L
        private const val END_MS = 300L
        private const val LIVELY_UNDER_VOICE_DB = 22f
        private const val LIVELY_OVER_FLOOR_DB = 10f

        /** [voice]: how sure the voice detector is, 0..1, for each step. Null works from loudness alone. */
        fun of(pcm: FloatArray, voice: FloatArray?, strength: Float = 0f): SpeechMap {
            val n = (pcm.size + STEP - 1) / STEP
            val db = loudness(pcm, n)
            val v = voice?.takeIf { it.size >= n - 1 }
            val t = strength.coerceIn(-1f, 1f)
            // This recording's own voice and background.
            val said = if (v == null) emptyList() else db.filterIndexed { i, _ -> v.getOrElse(i) { 0f } > 0.5f }
            if (v != null && said.size < 5) return SpeechMap(BooleanArray(n), pcm.size * 1000L / AudioDecoder.SAMPLE_RATE)
            val speech = if (v == null) at(db.toList(), 0.9f) else at(said, 0.7f)
            val hush = if (v == null) emptyList() else db.filterIndexed { i, _ -> v.getOrElse(i) { 0f } < 0.1f }
            val noise = (if (hush.size >= 12) at(hush, 0.35f) else at(db.toList(), 0.07f)).coerceAtLeast(speech - 45f)
            // Too close together to tell by loudness: then the voice detector decides alone.
            val line = if (speech - noise < 12f) Float.NEGATIVE_INFINITY else min(noise + (0.33f + 0.12f * t) * (speech - noise), speech - 11f)
            val loud = max(speech - 9f, noise + 8f)
            val sure = 0.3f + 0.12f * t
            val talk = BooleanArray(n) { i -> db[i] >= line && !(v != null && v.getOrElse(i) { 0f } < sure && db[i] < loud) }
            // The dips inside a word (the closed lips of a "p") are not gaps, and one lone click is not talking.
            fill(talk, value = false, shorterThan = 4)
            fill(talk, value = true, shorterThan = 3) { i -> v == null || v.getOrElse(i) { 0f } < 0.6f }
            // Moments with no sound at all (a muted start, a cut made in another app) say nothing about the hum.
            val floor = at(db.filter { it > speech - 45f }, 0.07f)
            return SpeechMap(talk, pcm.size * 1000L / AudioDecoder.SAMPLE_RATE, db, speech, floor)
        }

        /**
         * [voice] is what the detector heard in [pcm], sound with the music taken out. It knows talking, and singing only
         * now and then; but with the music gone, all that is still loud there is the voice.
         */
        fun addSung(voice: FloatArray, pcm: FloatArray) {
            val db = loudness(pcm, (pcm.size + STEP - 1) / STEP)
            val line = at(db.toList(), 0.9f) - SUNG_DB
            for (i in voice.indices) if (db.getOrElse(i) { -120f } >= max(line, -60f)) voice[i] = max(voice[i], 0.9f)
        }

        private const val SUNG_DB = 27f

        /** Loudness of each step in dB, without the low rumble of wind, hands and traffic. */
        private fun loudness(pcm: FloatArray, n: Int): FloatArray {
            val a = exp(-2.0 * Math.PI * 130 / AudioDecoder.SAMPLE_RATE).toFloat()
            var x1 = 0f; var y1 = 0f; var x2 = 0f; var y2 = 0f
            return FloatArray(n) { s ->
                var sum = 0.0
                val from = s * STEP
                val to = min(pcm.size, from + STEP)
                for (i in from until to) {
                    val x = pcm[i]
                    y1 = a * (y1 + x - x1); x1 = x
                    y2 = a * (y2 + y1 - x2); x2 = y1
                    sum += y2 * y2
                }
                val rms = sqrt(sum / max(1, to - from))
                if (rms < 1e-6) -120f else (20 * log10(rms)).toFloat()
            }
        }

        /** The value [share] of the way up the sorted list. */
        private fun at(values: List<Float>, share: Float): Float =
            if (values.isEmpty()) -120f else values.sorted()[((values.size - 1) * share).toInt()]

        /** Turns stretches of [value] shorter than [shorterThan] steps into the other one. The ends of the recording stay. */
        private inline fun fill(a: BooleanArray, value: Boolean, shorterThan: Int, only: (Int) -> Boolean = { true }) {
            var i = 0
            while (i < a.size) {
                if (a[i] != value) { i++; continue }
                var j = i
                var ok = true
                while (j < a.size && a[j] == value) { if (!only(j)) ok = false; j++ }
                if (ok && i > 0 && j < a.size && j - i < shorterThan) for (k in i until j) a[k] = !value
                i = j
            }
        }
    }
}
