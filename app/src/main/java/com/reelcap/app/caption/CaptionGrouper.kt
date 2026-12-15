package com.reelcap.app.caption

import com.reelcap.app.data.CaptionGroup
import com.reelcap.app.data.Word
import java.util.UUID

/**
 * Builds on-screen caption groups from words.
 * A group closes when it reaches [wordsPerGroup], at punctuation, at a pause > 350 ms,
 * or when adding the next word would exceed 18 characters.
 */
object CaptionGrouper {
    private const val PAUSE_BREAK_MS = 350L
    private const val MAX_CHARS = 18
    private val PUNCTUATION = charArrayOf('.', ',', '!', '?', ';', ':', '…', '।', '،', '۔', '؟')

    fun group(words: List<Word>, wordsPerGroup: Int): List<CaptionGroup> {
        val n = wordsPerGroup.coerceIn(1, 4)
        val groups = mutableListOf<CaptionGroup>()
        var current = mutableListOf<Word>()
        var chars = 0

        fun flush() {
            if (current.isNotEmpty()) groups += CaptionGroup(UUID.randomUUID().toString(), current.toList())
            current = mutableListOf()
            chars = 0
        }

        for (word in words) {
            val prev = current.lastOrNull()
            val pause = prev != null && word.startMs - prev.endMs > PAUSE_BREAK_MS
            val tooLong = current.isNotEmpty() && chars + 1 + word.text.length > MAX_CHARS
            if (pause || tooLong || current.size >= n) flush()
            current += word
            chars += (if (current.size > 1) 1 else 0) + word.text.length
            if (word.text.trimEnd().lastOrNull()?.let { it in PUNCTUATION } == true) flush()
        }
        flush()
        return groups
    }

    /** Re-times words evenly inside [startMs, endMs] when the user retypes a caption. */
    fun retext(group: CaptionGroup, newText: String): CaptionGroup {
        val tokens = newText.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return group.copy(words = emptyList())
        if (tokens.size == group.words.size) {
            return group.copy(words = group.words.zip(tokens) { w, t -> w.copy(text = t) })
        }
        val start = group.startMs
        val span = (group.endMs - start).coerceAtLeast(tokens.size * 80L)
        val totalWeight = tokens.sumOf { it.length + 2 }.toDouble()
        var cursor = start.toDouble()
        val keyTexts = group.words.filter { it.isKey }.map { it.text.lowercase() }.toSet()
        val words = tokens.map { t ->
            val d = span * (t.length + 2) / totalWeight
            val w = Word(t, cursor.toLong(), (cursor + d).toLong(), isKey = t.lowercase() in keyTexts)
            cursor += d
            w
        }
        return group.copy(words = words)
    }

    /** Splits a group in two at word index [at]. */
    fun split(group: CaptionGroup, at: Int): List<CaptionGroup> {
        if (at <= 0 || at >= group.words.size) return listOf(group)
        return listOf(
            group.copy(words = group.words.subList(0, at)),
            CaptionGroup(UUID.randomUUID().toString(), group.words.subList(at, group.words.size), place = group.place),
        )
    }

    fun merge(a: CaptionGroup, b: CaptionGroup): CaptionGroup = a.copy(words = a.words + b.words)

    /** Moves the edges of a group; inner word timings are scaled proportionally. */
    fun retime(group: CaptionGroup, newStart: Long, newEnd: Long): CaptionGroup {
        val oldStart = group.startMs
        val oldSpan = (group.endMs - oldStart).coerceAtLeast(1)
        val newSpan = (newEnd - newStart).coerceAtLeast(group.words.size * 60L)
        fun map(t: Long) = newStart + (t - oldStart) * newSpan / oldSpan
        return group.copy(words = group.words.map { it.copy(startMs = map(it.startMs), endMs = map(it.endMs)) })
    }
}
