package com.reelcap.app.caption

import com.reelcap.app.data.CaptionGroup
import com.reelcap.app.data.TimeMap
import com.reelcap.app.data.Zoom

/** A word positioned on the EDITED timeline, ready for drawing. */
data class RenderWord(val text: String, val startMs: Long, val endMs: Long, val isKey: Boolean)

data class RenderGroup(val id: String, val startMs: Long, val endMs: Long, val words: List<RenderWord>) {
    val rtl: Boolean = words.any { Transliterator.hasArabicScript(it.text) }
}

data class RenderZoom(val startMs: Long, val endMs: Long, val scale: Float)

/**
 * Immutable, render-ready captions in EDITED time. Built once per project change and shared
 * by the live preview and the export overlay so both draw exactly the same thing.
 */
class CaptionTimeline(
    val groups: List<RenderGroup>,
    val zooms: List<RenderZoom>,
    val durationMs: Long,
    val graphics: List<RenderGraphic> = emptyList(),
    /** Edited-time spans framed tighter (hard cut, no ramp): every other kept segment. */
    val punches: List<LongRange> = emptyList(),
) {

    /** Group visible at [t]: the group whose span contains t, lingering up to 300 ms into gaps. */
    fun groupAt(t: Long): Pair<RenderGroup, Int>? {
        if (groups.isEmpty()) return null
        var lo = 0
        var hi = groups.lastIndex
        var idx = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (groups[mid].startMs <= t) { idx = mid; lo = mid + 1 } else hi = mid - 1
        }
        if (idx < 0) return null
        val g = groups[idx]
        val nextStart = groups.getOrNull(idx + 1)?.startMs ?: Long.MAX_VALUE
        val visibleUntil = minOf(g.endMs + LINGER_MS, nextStart)
        return if (t < visibleUntil) g to idx else null
    }

    /** Zoom factor at [t] with 250 ms ease-in-out ramps. */
    fun zoomAt(t: Long): Float {
        var s = 1f
        for (z in zooms) {
            if (t < z.startMs - RAMP_MS || t > z.endMs + RAMP_MS) continue
            val f = when {
                t < z.startMs -> easeInOut((t - (z.startMs - RAMP_MS)).toFloat() / RAMP_MS)
                t > z.endMs -> 1f - easeInOut((t - z.endMs).toFloat() / RAMP_MS)
                else -> 1f
            }
            s = maxOf(s, 1f + (z.scale - 1f) * f)
        }
        if (punches.isNotEmpty() && punches.any { t in it }) s *= PUNCH_SCALE
        return s
    }

    companion object {
        const val LINGER_MS = 300L
        const val RAMP_MS = 250L
        const val PUNCH_SCALE = 1.12f

        fun easeInOut(x: Float): Float {
            val t = x.coerceIn(0f, 1f)
            return if (t < 0.5f) 4 * t * t * t else 1 - Math.pow((-2.0 * t + 2), 3.0).toFloat() / 2
        }

        fun build(
            groups: List<CaptionGroup>, zooms: List<Zoom>, map: TimeMap, uppercase: Boolean, romanize: Boolean,
            graphics: List<com.reelcap.app.data.Graphic> = emptyList(),
            punchCuts: Boolean = false,
        ): CaptionTimeline {
            val render = groups.mapNotNull { g ->
                val words = g.words.filter { map.isKept(it.startMs, it.endMs) }.map { w ->
                    var text = if (romanize) Transliterator.romanize(w.text) else w.text
                    if (uppercase) text = text.uppercase()
                    RenderWord(text, map.toEdited(w.startMs), map.toEdited(w.endMs).coerceAtLeast(map.toEdited(w.startMs) + 40), w.isKey)
                }.filter { it.text.isNotBlank() }
                if (words.isEmpty()) null else RenderGroup(g.id, words.first().startMs, words.last().endMs, words)
            }.sortedBy { it.startMs }
            val rz = zooms.filter { map.isKept(it.atMs, it.atMs + 1) }.map {
                val s = map.toEdited(it.atMs)
                RenderZoom(s, s + it.holdMs, it.scale)
            }
            val rg = graphics.filter { map.isKept(it.atMs, it.atMs + 1) }.map {
                val s = map.toEdited(it.atMs)
                RenderGraphic(it, s, (s + it.durationMs).coerceAtMost(map.editedDurationMs))
            }.filter { it.endMs - it.startMs > 300 }.sortedBy { it.startMs }
            val punches = if (!punchCuts || map.segments.size < 2) emptyList() else map.segments.mapIndexedNotNull { i, seg ->
                if (i % 2 == 0) null else { val s = map.toEdited(seg.startMs); s until s + seg.durationMs }
            }
            return CaptionTimeline(render, rz, map.editedDurationMs, rg, punches)
        }

        /** A looping sample for template previews and onboarding. */
        fun sample(text: String, wordMs: Long = 380, keyIndex: Int = -1, uppercase: Boolean = true, wordsPerLine: Int = 3): CaptionTimeline {
            val tokens = text.split(" ")
            val words = tokens.mapIndexed { i, t ->
                RenderWord(if (uppercase) t.uppercase() else t, i * wordMs, (i + 1) * wordMs, i == keyIndex)
            }
            val groups = words.chunked(wordsPerLine.coerceAtLeast(1)).mapIndexed { i, ws -> RenderGroup("s$i", ws.first().startMs, ws.last().endMs, ws) }
            return CaptionTimeline(groups, emptyList(), words.size * wordMs + 600)
        }
    }
}
