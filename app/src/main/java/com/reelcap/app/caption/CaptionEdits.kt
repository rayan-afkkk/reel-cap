package com.reelcap.app.caption

import com.reelcap.app.data.CaptionGroup
import com.reelcap.app.data.Project

/** Hand edits that touch more than one caption. Times are SOURCE time. */
object CaptionEdits {
    private const val WANTED_MS = 1500L
    private const val LEAST_MS = 300L
    private const val PUNCTUATION = ".,!?;:\u2026-\u2013\u2014'\"()"

    /**
     * Room for a new caption at [atMs], as start and end: a second and a half where nothing else is said, less if
     * the next caption is near. Null when a caption is already there, or the gap is too short to read one.
     */
    fun roomAt(groups: List<CaptionGroup>, atMs: Long, durationMs: Long): Pair<Long, Long>? {
        if (groups.any { atMs >= it.startMs && atMs < it.endMs }) return null
        val from = groups.filter { it.endMs <= atMs }.maxOfOrNull { it.endMs } ?: 0L
        val to = (groups.filter { it.startMs > atMs }.minOfOrNull { it.startMs } ?: durationMs).coerceAtMost(durationMs)
        // Right before the next caption (or the end) it starts a little earlier, so it can still be read.
        val start = atMs.coerceAtMost(to - 600).coerceAtLeast(from)
        val end = minOf(start + WANTED_MS, to)
        return if (end - start < LEAST_MS) null else start to end
    }

    /** Words are matched whole and whatever their capitals: "art" is not found in "start". */
    private fun matcher(find: String) = Regex(
        "(?<![\\p{L}\\p{N}])" + find.trim().split(Regex("\\s+")).joinToString("\\s+") { Regex.escape(it) } + "(?![\\p{L}\\p{N}])",
        RegexOption.IGNORE_CASE,
    )

    /** How often [find] is said, in captions and titles. */
    fun count(p: Project, find: String): Int {
        if (find.isBlank()) return 0
        val m = matcher(find)
        return p.groups.sumOf { m.findAll(it.text).count() } + p.graphics.sumOf { g -> if (g.isTitle) g.rows.sumOf { m.findAll(it.text).count() } else 0 }
    }

    /** Puts [with] wherever [find] stands. A caption left without words goes. */
    fun replace(p: Project, find: String, with: String): Project {
        if (find.isBlank()) return p
        val m = matcher(find)
        val put = Regex.escapeReplacement(with.trim())
        return p.copy(
            groups = p.groups.mapNotNull { g ->
                if (!m.containsMatchIn(g.text)) g
                else CaptionGrouper.retext(g, m.replace(g.text, put)).takeIf { c -> c.text.any { !it.isWhitespace() && it !in PUNCTUATION } }
            },
            graphics = p.graphics.map { g ->
                if (!g.isTitle || g.rows.none { m.containsMatchIn(it.text) }) g
                else g.copy(rows = g.rows.map { r -> r.copy(text = m.replace(r.text, put).replace(Regex("\\s+"), " ").trim()) }.filter { it.text.isNotBlank() }.ifEmpty { g.rows })
            },
        )
    }
}
