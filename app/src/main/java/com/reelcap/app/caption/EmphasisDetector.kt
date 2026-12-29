package com.reelcap.app.caption

import com.reelcap.app.data.CaptionGroup
import com.reelcap.app.data.Word
import com.reelcap.app.data.Zoom
import java.util.UUID

/** Rule-based key word detection (no LLM) and auto zoom placement. */
object EmphasisDetector {
    private val KEYWORDS = setOf(
        "money", "free", "secret", "never", "best", "stop", "why", "how", "now", "first", "only", "biggest",
        "worst", "crazy", "insane", "viral", "million", "billion", "rich", "fast", "easy", "simple", "mistake",
        "truth", "real", "always", "everyone", "nobody", "hack", "trick", "results", "growth", "win", "lose",
        "love", "hate", "important", "exactly", "literally", "huge", "new", "today", "wow", "must", "zero",
        // Roman Urdu / Hinglish
        "paisa", "paise", "kabhi", "sabse", "zaroor", "asli", "galti", "kamaal", "bilkul", "sach", "jaldi", "mat",
        // Italian
        "soldi", "segreto", "gratis", "errore", "errori", "verità", "sempre", "nessuno", "tutti", "subito", "facile", "veloce",
        "migliore", "peggiore", "incredibile", "impossibile", "importante", "milioni",
    )
    private val NUMBER_WORDS = setOf(
        "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "hundred", "thousand",
        "lakh", "crore", "ek", "do", "teen", "char", "paanch", "das", "sau", "hazaar", "hazar",
        "tre", "quattro", "cinque", "sette", "otto", "nove", "dieci", "cento", "mille",
    )

    private fun clean(text: String) = text.trim().trim { !it.isLetterOrDigit() }

    private fun score(word: Word, groupMeanRms: Float): Int {
        val raw = clean(word.text)
        if (raw.isEmpty()) return 0
        val lower = raw.lowercase()
        var s = 0
        if (raw.any { it.isDigit() } || lower in NUMBER_WORDS) s += 3
        if (raw.length >= 2 && raw.all { !it.isLetter() || it.isUpperCase() } && raw.any { it.isLetter() }) s += 2
        if (raw.count { it.isLetter() } > 7) s += 1
        if (lower in KEYWORDS) s += 3
        if (groupMeanRms > 0f && word.rms > groupMeanRms * 1.25f) s += 1
        return s
    }

    /** Marks at most one key word per group (numbers/keywords win over length/loudness). */
    fun markKeys(groups: List<CaptionGroup>): List<CaptionGroup> = groups.map { g ->
        val mean = if (g.words.isEmpty()) 0f else g.words.map { it.rms }.average().toFloat()
        val scores = g.words.map { score(it, mean) }
        val best = scores.indices.maxByOrNull { scores[it] } ?: -1
        val threshold = if (g.words.size == 1) 3 else 2
        g.copy(words = g.words.mapIndexed { i, w -> w.copy(isKey = i == best && scores[i] >= threshold) })
    }

    /** One zoom on strong key words, spaced at least 3.5 s apart. */
    /** Punch-ins on key words. [calm]: with titles above the head they are rarer and barely move it. */
    fun autoZooms(groups: List<CaptionGroup>, calm: Boolean = false): List<Zoom> {
        val zooms = mutableListOf<Zoom>()
        var last = -10_000L
        for (g in groups) {
            val key = g.words.firstOrNull { it.isKey } ?: continue
            if (key.startMs - last < if (calm) 7_000 else 3_500) continue
            val hold = (key.endMs - key.startMs + 450).coerceIn(500, 1400)
            zooms += Zoom(UUID.randomUUID().toString(), key.startMs, holdMs = if (calm) hold + 500 else hold, scale = if (calm) 1.06f else 1.15f)
            last = key.startMs
        }
        return zooms
    }

    private val EMOJI = mapOf(
        "money" to "💰", "paisa" to "💰", "paise" to "💰", "rich" to "🤑", "free" to "🎁", "secret" to "🤫",
        "fire" to "🔥", "viral" to "🔥", "crazy" to "🤯", "insane" to "🤯", "love" to "❤️", "stop" to "✋",
        "never" to "🚫", "fast" to "⚡", "jaldi" to "⚡", "best" to "🏆", "win" to "🏆", "growth" to "📈",
        "results" to "📈", "why" to "🤔", "how" to "🤔", "truth" to "💯", "sach" to "💯", "real" to "💯",
        "mistake" to "❌", "galti" to "❌", "important" to "❗", "wow" to "😮", "time" to "⏰", "idea" to "💡",
        "hack" to "💡", "trick" to "💡", "phone" to "📱", "video" to "🎬", "eat" to "🍔", "food" to "🍔",
        "soldi" to "💰", "gratis" to "🎁", "segreto" to "🤫", "errore" to "❌", "verità" to "💯", "amore" to "❤️", "veloce" to "⚡",
        "telefono" to "📱", "cibo" to "🍔",
    )

    fun emojiFor(text: String): String? {
        val w = clean(text).lowercase()
        if (w.isEmpty()) return null
        if (w.any { it.isDigit() }) return "💯".takeIf { w.contains("100") }
        return EMOJI[w]
    }
}
