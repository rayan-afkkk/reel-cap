package com.reelcap.app.caption

import com.reelcap.app.data.BRoll
import com.reelcap.app.data.BRollKind
import com.reelcap.app.data.CaptionGroup
import com.reelcap.app.data.RenderBRoll
import com.reelcap.app.data.TimeMap
import kotlin.math.abs

/**
 * Places a batch of B-roll automatically: spread evenly across the video, each one snapped to
 * the start of a caption phrase (phrases with a key word preferred), never over the opening
 * hook or the last moment, and never overlapping existing B-roll.
 */
object BRollPlanner {
    const val HOOK_MS = 2000L
    const val TAIL_MS = 1200L
    const val GAP_MS = 1200L
    const val PHOTO_MS = 2500L
    const val CLIP_MS = 3000L

    fun plan(media: List<BRoll>, groups: List<CaptionGroup>, map: TimeMap, existing: List<RenderBRoll>): List<BRoll> {
        if (media.isEmpty()) return emptyList()
        val end = map.videoEndMs
        val from = map.leadMs + HOOK_MS
        val to = end - TAIL_MS
        if (to - from < 1000) return emptyList()

        // Phrase starts in edited time; key-word phrases rank first.
        data class Anchor(val t: Long, val key: Boolean)
        val anchors = groups.map { g -> Anchor(map.toEdited(g.startMs), g.words.any { it.isKey }) }
            .filter { it.t in from..to }
            .distinctBy { it.t }

        val busy = existing.map { it.startMs to it.endMs }.toMutableList()
        fun free(s: Long, e: Long) = busy.none { (bs, be) -> s < be + GAP_MS && e + GAP_MS > bs }

        val span = to - from
        val result = mutableListOf<BRoll>()
        media.forEachIndexed { i, b ->
            val want = when (b.kind) { BRollKind.IMAGE -> PHOTO_MS; BRollKind.VIDEO -> CLIP_MS }.coerceAtMost(b.maxDurationMs)
            val ideal = from + span * (2 * i + 1) / (2 * media.size)
            // Best anchor: close to the ideal spot, bonus for key words, must fit.
            val candidates = anchors.ifEmpty { listOf(Anchor(ideal, false)) }
            val pick = candidates
                .map { a -> a to (abs(a.t - ideal) - if (a.key) span / (media.size * 4) else 0) }
                .sortedBy { it.second }
                .map { it.first }
                .firstNotNullOfOrNull { a ->
                    val dur = want.coerceAtMost(end - a.t)
                    if (dur >= 800 && free(a.t, a.t + dur)) a.t to dur else null
                }
            if (pick != null) {
                val (t, dur) = pick
                busy += t to t + dur
                result += b.copy(atMs = map.toSource(t), durationMs = dur)
            }
        }
        return result
    }
}
