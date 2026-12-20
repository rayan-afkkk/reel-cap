package com.reelcap.app.data

/**
 * Maps between SOURCE time (original video) and EDITED time (after trim, cuts and speed changes).
 * The edited timeline is the concatenation of [keep] segments, each played at its own speed.
 */
class TimeMap(keep: List<Segment>) {
    val segments: List<Segment> = keep.sortedBy { it.startMs }
    private val offsets: LongArray = LongArray(segments.size).also { arr ->
        var acc = 0L
        segments.forEachIndexed { i, s -> arr[i] = acc; acc += s.editedMs }
    }
    val editedDurationMs: Long = segments.sumOf { it.editedMs }

    /** Source → edited. Times inside a cut snap to the start of the next kept segment. */
    fun toEdited(sourceMs: Long): Long {
        for (i in segments.indices) {
            val s = segments[i]
            if (sourceMs < s.startMs) return offsets[i]
            if (sourceMs < s.endMs) return offsets[i] + ((sourceMs - s.startMs) / s.speed).toLong()
        }
        return editedDurationMs
    }

    /** Edited → source. */
    fun toSource(editedMs: Long): Long {
        if (segments.isEmpty()) return editedMs
        for (i in segments.indices) {
            val s = segments[i]
            if (editedMs < offsets[i] + s.editedMs) return s.startMs + ((editedMs - offsets[i]).coerceAtLeast(0) * s.speed).toLong()
        }
        return segments.last().endMs
    }

    /** Index of the kept segment containing an edited time, and how far into it that is in SOURCE ms (what a clipped player seeks to). */
    fun locate(editedMs: Long): Pair<Int, Long> {
        for (i in segments.indices) {
            if (editedMs < offsets[i] + segments[i].editedMs) return i to ((editedMs - offsets[i]).coerceAtLeast(0) * segments[i].speed).toLong()
        }
        val last = segments.lastIndex.coerceAtLeast(0)
        return last to (segments.getOrNull(last)?.durationMs ?: 0)
    }

    fun offsetOf(index: Int): Long = offsets.getOrElse(index) { editedDurationMs }

    /** How long a kept segment lasts on the edited timeline. */
    fun editedLengthOf(index: Int): Long = segments.getOrNull(index)?.editedMs ?: 0

    fun speedOf(index: Int): Float = segments.getOrNull(index)?.speed ?: 1f

    /** Whether a source range survives the cuts at all. */
    fun isKept(startMs: Long, endMs: Long): Boolean = segments.any { it.startMs < endMs && it.endMs > startMs }
}
