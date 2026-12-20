package com.reelcap.app.smart

import com.reelcap.app.caption.TopicDetector
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.Word
import com.reelcap.app.data.Zoom
import java.util.UUID

/**
 * Numbered transcript lines and the placing of pop-ups on them, kept free of Android so it can be
 * unit-tested. The chat's answers name lines by number; [parse] turns those answer lines into
 * graphics and zooms on the right words.
 */
object SmartPlanner {

    /** One numbered transcript line the model refers to. */
    data class Line(val index: Int, val words: List<Word>) {
        val startMs: Long get() = words.first().startMs
        val endMs: Long get() = words.last().endMs
        val text: String get() = words.joinToString(" ") { it.text.trim() }
    }

    data class Plan(val graphics: List<Graphic>, val zooms: List<Zoom>)

    /**
     * Icon names the model may pick, a spread over every kind of reel; drawn by TopicIcons
     * (unknown names fall back to a lightbulb).
     */
    val ICONS = listOf(
        "lightbulb", "wallet", "briefcase", "rocket", "users", "store", "shopping-bag", "smartphone",
        "laptop", "code", "bot", "gamepad-2", "camera", "mic", "film", "pen-tool", "palette",
        "coffee", "utensils", "chef-hat", "cake", "pizza", "salad", "dumbbell", "footprints", "moon",
        "stethoscope", "brain", "sparkles", "scissors", "shirt", "book-open", "graduation-cap",
        "languages", "flask-conical", "plane", "map-pin", "waves", "tent", "mountain", "car", "house",
        "hammer", "sprout", "paw-print", "baby", "heart", "gem", "hand-heart", "trophy", "medal", "bike",
        "target", "clock", "calendar", "timer", "trending-up", "piggy-bank", "landmark", "bitcoin",
        "flame", "zap", "star", "smile", "triangle-alert", "lock", "gift", "sun",
    )

    const val MAX_LINES = 99

    /** Splits words into short lines at sentence ends, pauses, or every 16 words. */
    fun lines(words: List<Word>): List<Line> {
        val out = mutableListOf<Line>()
        var cur = mutableListOf<Word>()
        fun flush() { if (cur.isNotEmpty()) { out += Line(out.size + 1, cur); cur = mutableListOf() } }
        words.forEachIndexed { i, w ->
            if (cur.isNotEmpty() && w.startMs - cur.last().endMs > 700) flush()
            cur += w
            val t = w.text.trim()
            val next = words.getOrNull(i + 1)
            val sentenceEnd = t.endsWith('.') || t.endsWith('?') || t.endsWith('!')
            if ((sentenceEnd && cur.size >= 3) || cur.size >= 16 || next == null) flush()
        }
        return out.take(MAX_LINES)
    }

    private const val GAP_MS = 2600L
    private const val HOOK_MS = 2600L
    /** Longest label and list item or notification that still reads at a glance. */
    private const val MAX_LABEL = 26
    private const val MAX_ITEM = 24

    /**
     * Turns the model's reply into graphics and zooms. [taken] are graphics that stay (numbers,
     * the user's own); new pop-ups keep clear of them and of each other.
     */
    fun parse(reply: String, lines: List<Line>, taken: List<Graphic> = emptyList()): Plan {
        val byIndex = lines.associateBy { it.index }
        val graphics = mutableListOf<Graphic>()
        val zooms = mutableListOf<Zoom>()
        var bursts = 0; var quotes = 0
        // One family of topic pop-up styles per video, the same pick the automatic detector makes.
        val (single, cluster) = TopicDetector.family(lines.joinToString(" ") { it.text }.split(' ').take(40).joinToString(" "))
        fun id() = UUID.randomUUID().toString().take(10)
        fun free(at: Long, dur: Long): Boolean {
            val all = taken + graphics
            return all.none { at < it.atMs + it.durationMs + 300 && it.atMs < at + dur + 300 } &&
                graphics.none { kotlin.math.abs(it.atMs - at) < GAP_MS }
        }
        for (raw in reply.lineSequence()) {
            val parts = raw.trim().split('|').map { it.trim() }
            if (parts.size < 2) continue
            val line = parts[1].toIntOrNull()?.let { byIndex[it] } ?: continue
            when (parts[0]) {
                "pop", "burst" -> {
                    // Too long to read in a pop-up: better no pop-up than a cut-off one.
                    val label = parts.getOrNull(2)?.takeIf { it.length in 2..MAX_LABEL } ?: continue
                    val icon = parts.getOrNull(3)?.takeIf { it in ICONS } ?: TopicDetector.lookup(label)?.second ?: "lightbulb"
                    val burst = parts[0] == "burst" && bursts == 0
                    val notes = if (burst) parts.getOrNull(4).orEmpty().split(';').map { it.trim() }.filter { it.length in 2..MAX_ITEM }.distinctBy { it.lowercase() }.take(4) else emptyList()
                    val isBurst = burst && notes.size >= 3
                    val dur = if (isBurst) 2800L else 2000L
                    val at = (anchor(line, label) - 80).coerceAtLeast(0)
                    if (!free(at, dur)) continue
                    graphics += Graphic(
                        id = id(), type = GraphicType.TOPIC, atMs = at, durationMs = dur,
                        label = label, suffix = icon, design = if (isBurst) cluster else single,
                        prefix = if (isBurst) encodeNotes(notes) else "",
                    )
                    if (isBurst) bursts++
                }
                "quote" -> {
                    if (quotes > 0) continue
                    val text = parts.getOrNull(2)?.takeIf { it.length >= 6 } ?: continue
                    val dur = (900L + text.split(' ').size * 260L).coerceIn(2400, 4200)
                    val at = line.startMs
                    if (!free(at, dur)) continue
                    graphics += Graphic(id(), GraphicType.QUOTE, at, dur, label = text.trimEnd('.'))
                    quotes++
                }
                "list" -> {
                    val items = parts.getOrNull(2).orEmpty().split(';').map { it.trim() }.filter { it.length in 2..MAX_ITEM }.distinctBy { it.lowercase() }.take(5)
                    if (items.size < 3) continue
                    val dur = 1400L + items.size * 650L
                    val at = line.startMs
                    if (!free(at, dur)) continue
                    graphics += Graphic(id(), GraphicType.LIST, at, dur, label = items.joinToString("\n"))
                }
                "cta" -> {
                    val text = parts.getOrNull(2)?.takeIf { it.length >= 3 } ?: continue
                    // Only where the speaker actually asks for something: the model's line or the one next to it.
                    val ask = listOf(line.index, line.index + 1, line.index - 1).firstNotNullOfOrNull { i -> byIndex[i]?.takeIf { asks(it.text) } } ?: continue
                    val at = ask.startMs
                    if (!free(at, 2400)) continue
                    graphics += Graphic(id(), GraphicType.CTA, at, 2400, label = text)
                }
                "hook" -> {
                    // A title over the opening seconds, whatever line the model named.
                    if (graphics.any { it.type == GraphicType.TEXT }) continue
                    val text = parts.getOrNull(2)?.takeIf { it.length >= 3 } ?: continue
                    val at = lines.firstOrNull()?.startMs ?: continue
                    if (!free(at, HOOK_MS)) continue
                    graphics += Graphic(id(), GraphicType.TEXT, at, HOOK_MS, label = text, design = 1, y = 0.2f)
                }
                "zoom" -> {
                    if (zooms.size >= 4) continue
                    // Punch in on the line's longest word, which is usually the one that lands.
                    val key = line.words.maxByOrNull { it.text.trim().length } ?: continue
                    if (zooms.any { kotlin.math.abs(it.atMs - key.startMs) < 3000 }) continue
                    zooms += Zoom(UUID.randomUUID().toString(), key.startMs, holdMs = (key.endMs - key.startMs + 500).coerceIn(600, 1400), scale = 1.16f)
                }
            }
        }
        return Plan(graphics.sortedBy { it.atMs }, zooms.sortedBy { it.atMs })
    }

    /** Start of the word in [line] that best matches the label, so the pop-up lands as it's said. */
    private fun anchor(line: Line, label: String): Long {
        val keys = label.lowercase().split(' ').map { clean(it) }.filter { it.length >= 3 }
        val hit = line.words.firstOrNull { w -> val c = clean(w.text); c.length >= 3 && keys.any { k -> c.startsWith(k.take(4)) || k.startsWith(c.take(4)) } }
        return (hit ?: line.words.first()).startMs
    }

    /** How people ask viewers to act, in the languages Edio transcribes most. */
    private val ASK_WORDS = listOf(
        "follow for", "follow me", "follow us", "hit follow", "follow kar", "subscribe", "save this", "save it",
        "comment", "share this", "share it", "link in", "dm me", "part two", "part 2",
        "sígueme", "sigueme", "suscríbete", "suscribete", "guarda este", "comenta", "segunda parte", "parte 2",
        "me segue", "segue para", "inscreva", "salva esse", "salve esse",
        "abonne", "suis-moi", "commente", "partage",
        "ikuti", "simpan", "komen",
        "फॉलो", "सब्सक्राइब", "कमेंट", "فالو", "سبسکرائب", "کمنٹ", "تابع", "اشترك", "علق",
    )

    /** True when a line asks the viewer to do something, the only place a call to action belongs. */
    fun asks(text: String): Boolean = text.lowercase().let { t -> ASK_WORDS.any { it in t } }

    private fun clean(s: String) = s.lowercase().trim { !it.isLetterOrDigit() }

    // ---------------------------------------------------------------- Burst notifications

    /** Burst notifications are kept in [Graphic.prefix], one per line as "text|icon|badge". */
    fun encodeNotes(notes: List<String>): String = notes.mapIndexed { i, n ->
        val icon = TopicDetector.lookup(n)?.second ?: noteIcon(n)
        val badge = if (i < 2) ((n.hashCode() and 0x7fffffff) % 5 + 1).toString() else ""
        "$n|$icon|$badge"
    }.joinToString("\n")

    private fun noteIcon(n: String): String {
        val t = n.lowercase()
        return when {
            "order" in t || "sold" in t || "sale" in t -> "shopping-bag"
            "pay" in t || "$" in t || "income" in t || "earn" in t || "money" in t -> "wallet"
            "review" in t || "star" in t || "award" in t -> "trophy"
            "follow" in t || "customer" in t || "client" in t || "sign" in t -> "users"
            "up" in t || "%" in t || "grow" in t -> "trending-up"
            "message" in t || "call" in t -> "smartphone"
            "meeting" in t || "remind" in t || "booked" in t -> "calendar"
            "fail" in t || "low" in t || "miss" in t -> "triangle-alert"
            else -> "flame"
        }
    }
}
