package com.reelcap.app.caption

import com.reelcap.app.data.Segment
import com.reelcap.app.data.Word

/** Finds filler words ("um", "uh") and stutters ("I I think") so they can be cut from the timeline. */
object FillerWords {
    private val fillers = setOf(
        "um", "umm", "ummm", "uh", "uhh", "uhhh", "uhm", "erm", "er", "err", "ah", "ahh", "hmm", "hmmm", "mm", "mmm", "eh", "ehm", "ehmm",
    )

    /** Said twice on purpose in Italian: "piano piano" is slowly, "ciao ciao" is bye. */
    private val twice = setOf("piano", "ciao", "poco", "molto", "proprio")

    private fun norm(t: String) = t.lowercase().filter { it.isLetterOrDigit() }

    fun isFiller(w: Word) = norm(w.text) in fillers

    /** Source-time spans to remove. Each span grows a little into the gap around the word, never into a neighbour. */
    fun spans(words: List<Word>): List<Segment> {
        val ws = words.sortedBy { it.startMs }
        val out = mutableListOf<Segment>()
        for (i in ws.indices) {
            val w = ws[i]
            val n = norm(w.text)
            if (n.isEmpty()) continue
            val next = ws.getOrNull(i + 1)
            val stutter = next != null && norm(next.text) == n && n !in twice && n.length <= 12 && next.startMs - w.endMs < 600
            if (n !in fillers && !stutter) continue
            val prevEnd = ws.getOrNull(i - 1)?.endMs ?: Long.MIN_VALUE
            val nextStart = next?.startMs ?: Long.MAX_VALUE
            val start = maxOf(w.startMs - 40, prevEnd, 0)
            val end = minOf(w.endMs + 40, nextStart)
            if (end - start >= 60) out += Segment(start, end)
        }
        return out
    }
}
