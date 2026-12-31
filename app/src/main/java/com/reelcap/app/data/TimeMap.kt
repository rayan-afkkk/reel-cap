package com.reelcap.app.data

/**
 * Maps between SOURCE time (original video) and EDITED time (after trim, cuts and speed changes).
 * The edited timeline is an optional title card ([leadMs]), then the [keep] segments one after another,
 * each played at its own speed, then an optional end card ([tailMs]).
 */
class TimeMap(keep: List<Segment>, val leadMs: Long = 0, val tailMs: Long = 0) {
    /** The kept parts in the order they play (as filmed, unless the user reordered clips). */
    val segments: List<Segment> = keep
    private val offsets: LongArray = LongArray(segments.size).also { arr ->
        var acc = leadMs
        segments.forEachIndexed { i, s -> arr[i] = acc; acc += s.editedMs }
    }

    /** Where the video itself ends (the end card, if any, starts here). */
    val videoEndMs: Long = leadMs + segments.sumOf { it.editedMs }
    val editedDurationMs: Long = videoEndMs + tailMs

    /** Whether an edited time falls on the opening card or the end card rather than the video. */
    fun onCard(editedMs: Long): Boolean = editedMs < leadMs || (tailMs > 0 && editedMs >= videoEndMs)

    /** Source → edited. Times inside a cut snap to the start of the next kept part (by source time). */
    fun toEdited(sourceMs: Long): Long {
        var next = -1
        for (i in segments.indices) {
            val s = segments[i]
            if (sourceMs >= s.startMs && sourceMs < s.endMs) return offsets[i] + ((sourceMs - s.startMs) / s.speed).toLong()
            if (s.startMs > sourceMs && (next < 0 || s.startMs < segments[next].startMs)) next = i
        }
        return if (next >= 0) offsets[next] else videoEndMs
    }

    /** Index of the kept part holding a source time, or -1 inside a cut. */
    fun indexAt(sourceMs: Long): Int = segments.indexOfFirst { sourceMs >= it.startMs && sourceMs < it.endMs }

    /**
     * Where a SOURCE range plays on the edited timeline: from its first kept moment to its last.
     * Null when all of it was cut. Right for clips even after they were put in another order.
     */
    fun rangeOf(startMs: Long, endMs: Long): Pair<Long, Long>? {
        var lo = Long.MAX_VALUE
        var hi = Long.MIN_VALUE
        for (i in segments.indices) {
            val s = segments[i]
            if (s.endMs <= startMs || s.startMs >= endMs) continue
            lo = minOf(lo, offsets[i] + ((maxOf(startMs, s.startMs) - s.startMs) / s.speed).toLong())
            hi = maxOf(hi, offsets[i] + ((minOf(endMs, s.endMs) - s.startMs) / s.speed).toLong())
        }
        return if (lo <= hi) lo to hi else null
    }

    /** Edited → source. Card time maps to the first or last frame of the video. */
    fun toSource(editedMs: Long): Long {
        if (segments.isEmpty()) return (editedMs - leadMs).coerceAtLeast(0)
        if (editedMs < leadMs) return segments.first().startMs
        for (i in segments.indices) {
            val s = segments[i]
            if (editedMs < offsets[i] + s.editedMs) return s.startMs + ((editedMs - offsets[i]).coerceAtLeast(0) * s.speed).toLong()
        }
        return segments.last().endMs
    }

    /**
     * What of the original plays between two edited times, in the order it plays. Parts that follow one another as they
     * were filmed are one, with what was cut out between them.
     */
    fun sourceRanges(fromEditedMs: Long, toEditedMs: Long): List<LongRange> {
        val out = mutableListOf<LongRange>()
        var before = -1
        for (i in segments.indices) {
            val s = segments[i]
            val from = maxOf(fromEditedMs, offsets[i])
            val to = minOf(toEditedMs, offsets[i] + s.editedMs)
            if (to <= from) continue
            val r = (s.startMs + ((from - offsets[i]) * s.speed).toLong())..minOf(s.endMs, s.startMs + ((to - offsets[i]) * s.speed).toLong() + 1)
            val last = out.lastOrNull()
            // In between nothing that plays somewhere else.
            if (last != null && before == i - 1 && r.first >= last.last - 1 && segments.none { it.startMs >= last.last && it.endMs <= r.first }) out[out.lastIndex] = last.first..r.last else out += r
            before = i
        }
        return out
    }

    /** Index of the kept segment containing an edited time, and how far into it that is in SOURCE ms (what a clipped player seeks to). */
    fun locate(editedMs: Long): Pair<Int, Long> {
        if (editedMs < leadMs) return 0 to 0L
        for (i in segments.indices) {
            if (editedMs < offsets[i] + segments[i].editedMs) return i to ((editedMs - offsets[i]).coerceAtLeast(0) * segments[i].speed).toLong()
        }
        val last = segments.lastIndex.coerceAtLeast(0)
        return last to (segments.getOrNull(last)?.durationMs ?: 0)
    }

    fun offsetOf(index: Int): Long = offsets.getOrElse(index) { videoEndMs }

    /** How long a kept segment lasts on the edited timeline. */
    fun editedLengthOf(index: Int): Long = segments.getOrNull(index)?.editedMs ?: 0

    fun speedOf(index: Int): Float = segments.getOrNull(index)?.speed ?: 1f

    /** Whether a source range survives the cuts at all. */
    fun isKept(startMs: Long, endMs: Long): Boolean = segments.any { it.startMs < endMs && it.endMs > startMs }

    /**
     * Whether something put at [sourceMs] shows. A title starts a beat before its word, so when the pause before that
     * word was cut its start is gone but the word isn't: it then shows from the first moment that was kept, which is
     * where [toEdited] puts it.
     */
    fun shows(sourceMs: Long): Boolean = isKept(sourceMs, sourceMs + BEAT_MS)

    private companion object {
        const val BEAT_MS = 350L
    }
}
