package com.reelcap.app.whisper

import kotlin.math.max
import kotlin.math.min

/**
 * Finds out which language is spoken. Listening to only the first half minute went wrong when a video opens with a pause,
 * a laugh or a few English words, so it listens to the parts with the most voice in them.
 */
object LanguageEar {
    private const val RATE = 16_000
    private const val STRETCH = 30 * RATE

    /** Where to listen, as samples: up to [most] half minutes that don't overlap, the fullest ones, in order. */
    fun spots(pcm: FloatArray, most: Int = 3): IntArray {
        if (pcm.size <= STRETCH + STRETCH / 3) return intArrayOf(0)
        val slot = RATE / 2
        val slots = pcm.size / slot
        val loud = FloatArray(slots) { s ->
            var sum = 0f
            for (i in s * slot until (s + 1) * slot step 4) sum += pcm[i] * pcm[i]
            sum
        }
        // Voice against background: a slot counts by whether it is loud for this video, not by how loud.
        val sorted = loud.sortedArray()
        val line = max(sorted[(slots * 0.9f).toInt().coerceAtMost(slots - 1)] * 0.05f, 1e-7f)
        val full = IntArray(slots + 1)
        for (s in 0 until slots) full[s + 1] = full[s] + if (loud[s] > line) 1 else 0
        val width = min(STRETCH / slot, slots)
        val taken = mutableListOf<Int>()
        while (taken.size < most) {
            val best = (0..slots - width).filter { s -> taken.none { kotlin.math.abs(it - s) < width } }
                .maxByOrNull { s -> full[s + width] - full[s] } ?: break
            // A stretch with next to nothing in it says nothing.
            if (taken.isNotEmpty() && full[best + width] - full[best] < 6) break
            taken += best
        }
        return taken.sorted().map { it * slot }.toIntArray()
    }

    /**
     * The language from how likely each is ([scores], [codes] by the same number). Urdu and Hindi sound alike to the
     * caption engine, which splits its vote between them: together they count as one.
     */
    fun choose(scores: FloatArray, codes: (Int) -> String?): String? {
        val named = scores.indices.mapNotNull { i -> codes(i)?.let { it to scores[i] } }.toMap()
        if (named.isEmpty()) return null
        val best = named.maxBy { it.value }
        val ur = named["ur"] ?: 0f
        val hi = named["hi"] ?: 0f
        return if (ur + hi > best.value) (if (ur > hi) "ur" else "hi") else best.key
    }

    /** How much of the vote [code] got, 0..1; Urdu and Hindi together. */
    fun share(scores: FloatArray, codes: (Int) -> String?, code: String): Float {
        val all = scores.sum()
        if (all <= 0f) return 0f
        val same = if (code in SOUTH) SOUTH else setOf(code)
        return scores.indices.sumOf { i -> if (codes(i) in same) scores[i].toDouble() else 0.0 }.toFloat() / all
    }

    /**
     * What to try when nothing could be written down in [first]: the likeliest other language out of [known]. Votes for
     * Sanskrit, which nobody speaks in a reel, are Hindi or Urdu heard badly.
     */
    fun next(scores: FloatArray, codes: (Int) -> String?, first: String, known: Set<String>): String? {
        val named = scores.indices.mapNotNull { i -> codes(i)?.let { it to scores[i] } }.toMap()
        fun votes(code: String) = if (code in SOUTH) SOUTH.sumOf { (named[it] ?: 0f).toDouble() } + (named["sa"] ?: 0f) else (named[code] ?: 0f).toDouble()
        val best = known.filter { it != first && !(first in SOUTH && it in SOUTH) }.maxByOrNull(::votes)?.takeIf { votes(it) > 0 } ?: return null
        return if (best !in SOUTH) best else if ((named["hi"] ?: 0f) > (named["ur"] ?: 0f)) "hi" else "ur"
    }

    private val SOUTH = setOf("ur", "hi")
}
