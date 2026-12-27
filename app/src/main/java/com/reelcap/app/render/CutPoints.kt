package com.reelcap.app.render

import com.reelcap.app.data.Segment
import kotlin.math.abs

/** One kept part as the player gets it. [joins]: it can follow the part before it without starting over. */
data class Cut(val startUs: Long, val endUs: Long, val joins: Boolean)

/**
 * Where the player cuts the light copy.
 *
 * Usually it stops the sound and the picture at every cut and starts them again: a short hiccup, thirty times in a two
 * minute video. It can also run on, but then sound comes in whole packets of about 20 ms, and one packet too many or too
 * few at each cut would put the voice further and further off the lips. So the cuts move to the nearest edge of a packet,
 * 12 ms away at most, and nothing adds up.
 */
object CutPoints {
    /** Further away than this there is no sound around the cut to line up with. */
    private const val NEAR_US = 40_000L

    /** [sound]: when each packet of sound starts, or empty for a video without sound; null when that isn't known. */
    fun of(keep: List<Segment>, sound: LongArray?): List<Cut> {
        val plain = keep.map { Cut(it.startMs * 1000, it.endMs * 1000, joins = false) }
        if (sound == null) return plain
        val edges = if (sound.size < 2) sound else sound + (sound.last() + (sound.last() - sound.first()) / (sound.size - 1))
        // Just before the packet it means, so that one is in when a part starts there and out when a part ends there.
        fun edge(us: Long): Long? = nearest(edges, us)?.takeIf { abs(it - us) <= NEAR_US }?.let { (it - 1).coerceAtLeast(0) }
        val out = ArrayList<Cut>(keep.size)
        var ended = false // the part before ends on an edge
        keep.forEachIndexed { i, s ->
            val start = if (sound.isEmpty()) plain[i].startUs else edge(plain[i].startUs)
            val end = if (sound.isEmpty()) plain[i].endUs else edge(plain[i].endUs)
            val good = start != null && end != null && end > start
            out += if (!good) plain[i] else Cut(start!!, end!!, joins = ended && keep[i - 1].speed == s.speed)
            ended = good
        }
        return out
    }

    private fun nearest(edges: LongArray, us: Long): Long? {
        if (edges.isEmpty()) return null
        val at = edges.binarySearch(us)
        if (at >= 0) return edges[at]
        val after = -at - 1
        val a = edges.getOrNull(after - 1)
        val b = edges.getOrNull(after)
        return if (a == null) b else if (b == null || us - a <= b - us) a else b
    }
}
