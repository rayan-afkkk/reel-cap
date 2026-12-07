package com.reelcap.app.data

/**
 * Maps between SOURCE time (original video) and EDITED time (after trim + silence cuts).
 * The edited timeline is the concatenation of [keep] segments.
 */
class TimeMap(keep: List<Segment>) {
    val segments: List<Segment> = keep.sortedBy { it.startMs }
    private val offsets: LongArray = LongArray(segments.size).also { arr ->
        var acc = 0L
        segments.forEachIndexed { i, s -> arr[i] = acc; acc += s.durationMs }
    }
    val editedDurationMs: Long = segments.sumOf { it.durationMs }

    /** Source → edited. Times inside a cut snap to the start of the next kept segment. */
    fun toEdited(sourceMs: Long): Long {
        for (i in segments.indices) {
            val s = segments[i]
            if (sourceMs < s.startMs) return offsets[i]
            if (sourceMs < s.endMs) return offsets[i] + (sourceMs - s.startMs)
        }
        return editedDurationMs
    }

    /** Edited → source. */
    fun toSource(editedMs: Long): Long {
        if (segments.isEmpty()) return editedMs
        for (i in segments.indices) {
            val s = segments[i]
            if (editedMs < offsets[i] + s.durationMs) return s.startMs + (editedMs - offsets[i]).coerceAtLeast(0)
        }
        return segments.last().endMs
    }

    /** Index of the kept segment containing an edited time, and the offset inside it. */
    fun locate(editedMs: Long): Pair<Int, Long> {
        for (i in segments.indices) {
            if (editedMs < offsets[i] + segments[i].durationMs) return i to (editedMs - offsets[i]).coerceAtLeast(0)
        }
        val last = segments.lastIndex.coerceAtLeast(0)
        return last to (segments.getOrNull(last)?.durationMs ?: 0)
    }

    fun offsetOf(index: Int): Long = offsets.getOrElse(index) { editedDurationMs }

    /** Whether a source range survives the cuts at all. */
    fun isKept(startMs: Long, endMs: Long): Boolean = segments.any { it.startMs < endMs && it.endMs > startMs }
}
