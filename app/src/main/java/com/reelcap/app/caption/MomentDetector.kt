package com.reelcap.app.caption

import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.Word
import java.util.UUID

/**
 * Finds moments that have nothing to do with numbers: one thing set against another ("it's not about
 * motivation, it's about discipline"), things listed in one breath ("water, protein and sleep"), what
 * somebody said ("my boss told me, ..."), and things called by their name ("an app called Notion").
 * Careful on purpose: a missed moment is fine, a wrong pop-up is not.
 */
object MomentDetector {
    fun detect(words: List<Word>): List<Graphic> {
        val out = mutableListOf<Graphic>()
        var i = 0
        while (i < words.size) {
            val hit = contrast(words, i) ?: quote(words, i) ?: named(words, i) ?: list(words, i)
            if (hit != null) { out += hit.first; i = hit.second + 1 } else i++
        }
        // Two that would be on together: the first leaves a little sooner, or keeps its place when that's too soon.
        val kept = mutableListOf<Graphic>()
        for (g in out.sortedBy { it.atMs }) {
            val last = kept.lastOrNull()
            // How much later this one would have to come for the one before it to be read.
            val late = if (last == null) 0L else (last.atMs + minOf(last.durationMs, 1900L) + 250 - g.atMs).coerceAtLeast(0)
            if (late > 900) continue
            val next = g.copy(atMs = g.atMs + late, durationMs = (g.durationMs - late).coerceAtLeast(1900))
            if (last != null) kept[kept.lastIndex] = last.copy(durationMs = minOf(last.durationMs, next.atMs - 250 - last.atMs))
            kept += next
        }
        return kept
    }

    private fun id() = UUID.randomUUID().toString().take(10)
    private fun clean(s: String) = s.lowercase().replace('’', '\'').trim { !it.isLetterOrDigit() }
    /** The word as it's written, without the punctuation around it. */
    private fun shown(w: Word) = w.text.trim().trim { !it.isLetterOrDigit() && it != '%' && it != '$' }
    private fun List<Word>.ends(i: Int, chars: String = ".!?;:,") = i == lastIndex || this[i].text.trim().trimEnd('"', '”', '\'').lastOrNull()?.let { it in chars } == true
    private fun List<Word>.stops(i: Int) = ends(i, ".!?") || this[i + 1].startMs - this[i].endMs > 700

    private fun graphic(words: List<Word>, type: GraphicType, from: Int, to: Int, label: String, hold: Long, shortest: Long, longest: Long): Graphic {
        val at = (words[from].startMs - 120).coerceAtLeast(0)
        return Graphic(id(), type, at, (words[to].endMs - at + hold).coerceIn(shortest, longest), label = label, design = 0)
    }

    // ------------------------------------------------------------------ one thing against another

    private val LEAD = setOf("about", "a", "an", "the", "your", "really", "always", "being", "having", "more", "to")
    private val WEAK = setOf(
        "it", "that", "this", "them", "him", "her", "me", "you", "us", "there", "here", "sure", "true", "really", "so", "too", "all", "one",
        "going", "gonna", "because", "is", "are", "was", "what", "how", "if", "when", "they", "we", "i", "he", "she", "do", "be", "have",
        "will", "can", "would", "could", "should", "and", "or", "but", "of", "in", "on", "at", "with", "for", "just", "only", "yet", "even",
    )

    /** One to three words from [i] to the end of their clause (or just before [until]), or null when they don't make a name for something. */
    private fun side(words: List<Word>, i: Int, until: (String) -> Boolean = { false }): Pair<String, Int>? {
        var from = i
        while (from < words.size && clean(words[from].text) in LEAD && !words.ends(from)) from++
        val got = mutableListOf<Int>()
        var j = from
        while (j < words.size && got.size < 4) {
            if (until(clean(words[j].text)) && got.isNotEmpty()) return name(words, got)?.let { it to j - 1 }
            got += j
            if (words.ends(j)) return name(words, got)?.let { it to j }
            j++
        }
        return null
    }

    private fun name(words: List<Word>, at: List<Int>): String? {
        if (at.size > 3) return null
        val ws = at.map { clean(words[it].text) }
        // Something with a meaning of its own, not "it" or "going to".
        if (ws.last() in WEAK || ws.first() in WEAK || ws.none { it.length > 2 } || ws.any { w -> w.any { it.isDigit() } }) return null
        return at.joinToString(" ") { shown(words[it]) }.takeIf { it.length <= 24 }?.replaceFirstChar { it.uppercase() }
    }

    private fun contrast(words: List<Word>, i: Int): Pair<Graphic, Int>? {
        val w = clean(words[i].text)
        fun make(a: String, b: String, from: Int, to: Int): Pair<Graphic, Int>? =
            if (a.equals(b, true)) null else graphic(words, GraphicType.COMPARE, from, to, "$a | $b", 900, 2000, 4200) to to
        // "not motivation, but discipline" · "it's not about money. It's about time."
        if (w == "not" || w == "isn't" || w == "aren't") {
            if (words.ends(i)) return null
            val next = clean(words.getOrNull(i + 1)?.text ?: return null)
            if (next == "only" || next == "just") return null
            val (a, aEnd) = side(words, i + 1) { it == "but" } ?: return null
            var j = aEnd + 1
            if (j >= words.size || words[j].startMs - words[aEnd].endMs > 900) return null
            val turn = clean(words[j].text)
            when {
                turn == "but" -> j++
                turn == "it's" || turn == "its" || turn == "they're" -> Unit
                turn == "it" && clean(words.getOrNull(j + 1)?.text ?: "") == "is" -> j++
                else -> return null
            }
            if (clean(words.getOrNull(j)?.text ?: "") in setOf("it's", "its", "they're", "is")) j++
            if (j >= words.size || clean(words[j].text) == "not") return null
            val (b, bEnd) = side(words, j) ?: return null
            return make(a, b, i, bEnd)
        }
        // "stop scrolling, start building"
        if (w == "stop" && !words.ends(i)) {
            val (a, aEnd) = side(words, i + 1) { it == "and" || it == "start" } ?: return null
            var j = aEnd + 1
            if (clean(words.getOrNull(j)?.text ?: "") == "and") j++
            if (clean(words.getOrNull(j)?.text ?: "") != "start" || words.ends(j)) return null
            val (b, bEnd) = side(words, j + 1) ?: return null
            return make(a, b, i, bEnd)
        }
        // "I went from broke to debt free"
        if (w == "from" && i > 0 && clean(words[i - 1].text) in setOf("went", "go", "goes", "gone", "turned", "changed", "switched", "moved")) {
            val (a, aEnd) = side(words, i + 1) { it == "to" } ?: return null
            if (clean(words.getOrNull(aEnd + 1)?.text ?: "") != "to") return null
            val (b, bEnd) = side(words, aEnd + 2) ?: return null
            return make(a, b, i, bEnd)
        }
        // "drink water instead of soda"
        if (w == "instead" && clean(words.getOrNull(i + 1)?.text ?: "") == "of") {
            var s = i
            while (s > 0 && i - s < 4 && !words.ends(s - 1)) s--
            if (s == i || i - s > 3) return null
            val b = name(words, (s until i).toList()) ?: return null
            val (a, aEnd) = side(words, i + 2) ?: return null
            return make(a, b, s, aEnd)
        }
        return null
    }

    // ------------------------------------------------------------------ things in one breath

    private val NOT_ITEMS = WEAK + setOf(
        "yes", "no", "yeah", "okay", "ok", "well", "right", "like", "then", "now", "today", "honestly", "literally", "basically", "actually", "guys",
        "everyone", "hey", "hi", "hello", "look", "listen", "first", "second", "third", "finally", "also", "um", "uh", "again", "please", "thanks",
        "maybe", "however", "man", "bro", "oh", "wow", "trust", "believe", "said", "never", "not", "etc", "stuff", "things",
    )

    /** "water, protein, and sleep": three to five short things with commas between them, starting at [i]. */
    private fun list(words: List<Word>, i: Int): Pair<Graphic, Int>? {
        if (!words.ends(i, ",")) return null
        class Item(val from: Int, val to: Int)
        val items = mutableListOf<Item>()
        var j = i + 1
        var closed = false
        while (j < words.size && items.size < 4 && !closed) {
            val joined = clean(words[j].text) in setOf("and", "or") && !words.ends(j)
            if (joined) j++
            val from = j
            // An item ends at its comma, or right before the "and" of the last one.
            fun last(k: Int) = words.ends(k) || clean(words[k + 1].text) in setOf("and", "or")
            while (j < words.size && !last(j) && j - from < 2) j++
            if (j >= words.size || !last(j) || j - from > 1) return null
            items += Item(from, j)
            closed = joined || words.ends(j, ".!?")
            j++
        }
        if (!closed || items.size < 2) return null
        // The first one has no comma before it: as many words as most of the others have.
        val two = items.count { it.to > it.from } * 2 > items.size && i > 0 && !words.ends(i - 1) && clean(words[i - 1].text) !in NOT_ITEMS && clean(words[i - 1].text) !in LEAD
        items.add(0, Item(if (two) i - 1 else i, i))
        val names = items.map { it -> (it.from..it.to).filterNot { k -> clean(words[k].text) in LEAD }.joinToString(" ") { k -> shown(words[k]) } }
        val keys = names.map { it.lowercase() }
        if (keys.toSet().size != keys.size) return null
        if (keys.any { k -> k.length < 3 || k.split(' ').any { it in NOT_ITEMS } || k.any { it.isDigit() } || k in COUNTED }) return null
        val end = items.last().to
        if (words[end].endMs - words[items.first().from].startMs > 7000) return null
        return graphic(words, GraphicType.LIST, items.first().from, end, names.joinToString("\n") { n -> n.replaceFirstChar { it.uppercase() } }, 1100, 2400, 5000) to end
    }

    private val COUNTED = setOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")

    // ------------------------------------------------------------------ what somebody said

    private val SPEAKERS = setOf(
        "mom", "mother", "dad", "father", "boss", "teacher", "doctor", "friend", "coach", "wife", "husband", "brother", "sister", "client",
        "manager", "mentor", "professor", "grandfather", "grandmother", "grandma", "grandpa", "son", "daughter", "neighbour", "neighbor", "partner",
    )

    /** "My coach told me, winners show up tired." Only when a comma, colon or quote mark shows that their own words follow. */
    private fun quote(words: List<Word>, i: Int): Pair<Graphic, Int>? {
        val w = clean(words[i].text)
        val who = when {
            w in SPEAKERS -> if (i > 0 && clean(words[i - 1].text) in setOf("my", "his", "her", "our", "the")) clean(words[i - 1].text).replaceFirstChar { it.uppercase() } + " " + w else w.replaceFirstChar { it.uppercase() }
            w in setOf("he", "she", "they", "someone", "somebody", "everyone", "people") -> ""
            else -> return null
        }
        var j = i + 1
        while (j < words.size && j - i < 3 && clean(words[j].text) in setOf("always", "once", "just", "even", "used", "to")) j++
        if (clean(words.getOrNull(j)?.text ?: "") !in setOf("said", "says", "say", "told", "tells", "asked")) return null
        if (clean(words.getOrNull(j + 1)?.text ?: "") in setOf("me", "us", "him", "her")) j++
        val from = j + 1
        if (from >= words.size) return null
        if (!words.ends(j, ",:") && words[from].text.trim().first() !in "\"“'‘") return null
        var to = from
        while (to < words.size - 1 && !words.stops(to) && to - from < 14) to++
        val n = to - from + 1
        if (n !in 3..13 || !words.stops(to)) return null
        val said = (from..to).joinToString(" ") { words[it].text.trim() }.trim('"', '“', '”', '‘', ' ').trimEnd('.', ',')
        if (said.length > 90) return null
        return graphic(words, GraphicType.QUOTE, from, to, said.replaceFirstChar { it.uppercase() }, 900, 2400, 5000).copy(prefix = who) to to
    }

    // ------------------------------------------------------------------ things with a name

    private val KINDS = mapOf(
        "app" to "smartphone", "apps" to "smartphone", "book" to "book-open", "tool" to "zap", "website" to "globe", "site" to "globe",
        "place" to "map-pin", "city" to "map-pin", "town" to "map-pin", "island" to "waves", "restaurant" to "utensils", "cafe" to "coffee",
        "movie" to "film", "film" to "film", "show" to "tv", "game" to "gamepad-2", "course" to "graduation-cap", "company" to "building-2",
        "startup" to "rocket", "product" to "shopping-bag", "brand" to "store", "method" to "lightbulb", "technique" to "lightbulb", "rule" to "lightbulb",
        "podcast" to "mic", "channel" to "tv", "dish" to "utensils", "exercise" to "dumbbell", "dog" to "paw-print", "cat" to "paw-print",
        "feature" to "sparkles", "software" to "laptop", "model" to "cpu",
    )

    /** "an app called Notion": the name in a pop-up, with an icon for the kind of thing it is. */
    private fun named(words: List<Word>, i: Int): Pair<Graphic, Int>? {
        val w = clean(words[i].text)
        if ((w != "called" && w != "named") || i == 0 || words.ends(i, ".!?")) return null
        val icon = KINDS[clean(words[i - 1].text)] ?: return null
        var from = i + 1
        while (from < words.size && clean(words[from].text) in setOf("the", "a")) from++
        var to = from - 1
        while (to + 1 < words.size && to - from < 2 && shown(words[to + 1]).firstOrNull()?.isUpperCase() == true && clean(words[to + 1].text) != "i") {
            to++
            if (words.ends(to)) break
        }
        if (to < from) return null
        val name = (from..to).joinToString(" ") { shown(words[it]) }.takeIf { it.length in 2..24 } ?: return null
        return graphic(words, GraphicType.TOPIC, from, to, name, 1300, 2000, 3000).copy(suffix = icon) to to
    }
}
