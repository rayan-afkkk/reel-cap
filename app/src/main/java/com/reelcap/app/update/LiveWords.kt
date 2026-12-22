package com.reelcap.app.update

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Any words in the app, replaced over the air (ota/live.json → ui.words): the key is what the app says
 * now, the value what it should say. Numbers in a line are written as #, so
 * "# of # free videos left this week" → "# of # free edits left" keeps the real numbers, in order.
 */
object LiveWords {
    private var words by mutableStateOf<Map<String, String>>(emptyMap())
    private val NUMBER = Regex("\\d+")
    private const val MAX = 300

    fun set(map: Map<String, String>) {
        words = map.mapNotNull { (k, v) -> (k.trim() to v.trim().take(MAX)).takeIf { it.first.length >= 2 && it.second.isNotEmpty() } }.toMap()
    }

    /** What to show for [text]. Costs nothing while no words are replaced. */
    fun of(text: String): String = if (words.isEmpty()) text else swap(words, text)

    internal fun swap(words: Map<String, String>, text: String): String {
        val key = text.trim()
        words[key]?.let { if ('#' !in it) return it }
        if (key.none { it.isDigit() }) return words[key] ?: text
        val to = words[NUMBER.replace(key, "#")] ?: return text
        val numbers = NUMBER.findAll(key).map { it.value }.iterator()
        return buildString { to.forEach { c -> if (c == '#' && numbers.hasNext()) append(numbers.next()) else append(c) } }
    }
}
