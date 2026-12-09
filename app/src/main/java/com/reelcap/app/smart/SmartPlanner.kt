package com.reelcap.app.smart

import com.reelcap.app.caption.TopicDetector
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.Word
import com.reelcap.app.data.Zoom
import java.util.UUID

/**
 * Smart edit's planning step, kept free of Android so it can be unit-tested.
 *
 * The transcript is split into numbered lines and handed to the on-device language model with
 * instructions to plan pop-ups. Its reply is held to a tiny line format by [GRAMMAR], one edit
 * per line, then [parse] turns those lines into graphics and zooms on the right words.
 */
object SmartPlanner {

    /** One numbered transcript line the model refers to. */
    data class Line(val index: Int, val words: List<Word>) {
        val startMs: Long get() = words.first().startMs
        val endMs: Long get() = words.last().endMs
        val text: String get() = words.joinToString(" ") { it.text.trim() }
    }

    data class Plan(val graphics: List<Graphic>, val zooms: List<Zoom>)

    /** Icon names the model may pick; drawn by TopicIcons (unknown names fall back to a lightbulb). */
    val ICONS = listOf(
        "lightbulb", "wallet", "briefcase", "rocket", "users", "store", "shopping-bag", "smartphone",
        "laptop", "code", "coffee", "utensils", "plane", "car", "dumbbell", "leaf", "house", "heart",
        "target", "clock", "calendar", "book-open", "graduation-cap", "trophy", "trending-up", "flame",
        "triangle-alert", "lock", "brain", "gift", "building-2", "mountain", "camera",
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

    private val SYSTEM = """
You are the editor of short vertical videos (reels). You read a numbered transcript and plan the pop-ups that appear on screen, like a pro editor would.

Write one edit per line, in exactly one of these forms:
pop|LINE|Label|icon            a small pop-up naming the topic being talked about
burst|LINE|Label|icon|A;B;C    the topic plus 3 or 4 phone-notification style pop-ups that fit it
quote|LINE|Quote               the most powerful sentence, shortened to at most 12 words
list|LINE|A;B;C                when the speaker lists 3 or more tips, steps or things
zoom|LINE                      punch in on a strong, emotional or funny line
cta|LINE|Text                  only where the speaker asks to follow, subscribe, save or comment
Finish with: end

Rules:
- LINE is the number of the line where it is said.
- Labels are 1 to 3 words in Title Case and name the idea (for "I started selling cakes from home" write "Home Bakery"), never a copy of the sentence.
- Notifications are short and real-looking, like "New order", "Payment received", "Sales up 38%", "5-star review".
- Use burst at most once, for the most important money, business or growth moment.
- At most one quote. Two to four zooms. Roughly one pop-up every 3 lines, never two on the same line.
- Skip lines with nothing worth showing. Never invent facts the speaker did not say.
- icon is one of: ${ICONS.joinToString(", ")}
""".trim()

    private val EXAMPLE_IN = """
1: I quit my 9 to 5 job last year.
2: Everyone said I was crazy.
3: But I had one simple business idea, selling handmade candles online.
4: The first month I made zero sales.
5: So here's what I changed.
6: Better photos, a lower price, and posting every single day.
7: Now I get orders every morning.
8: Follow for part two.
""".trim()

    private val EXAMPLE_OUT = """
pop|1|Quit The 9 To 5|briefcase
zoom|2
burst|3|Candle Business|store|New order;Payment received;5-star review
pop|4|Zero Sales|triangle-alert
list|6|Better photos;Lower price;Post daily
quote|7|Now I get orders every morning
cta|8|Follow for part two
end
""".trim()

    /** The full prompt in the ChatML format the bundled model uses. [busy] are lines that already show a number graphic. */
    fun prompt(lines: List<Line>, busy: Set<Int> = emptySet()): String {
        val transcript = lines.joinToString("\n") { "${it.index}: ${it.text}" }
        val note = if (busy.isEmpty()) "" else "\nLines ${busy.sorted().joinToString(", ")} already show a number graphic, so leave them free."
        return buildString {
            append("<|im_start|>system\n").append(SYSTEM).append("<|im_end|>\n")
            append("<|im_start|>user\n").append(EXAMPLE_IN).append("<|im_end|>\n")
            append("<|im_start|>assistant\n").append(EXAMPLE_OUT).append("<|im_end|>\n")
            append("<|im_start|>user\n").append(transcript).append(note).append("<|im_end|>\n")
            append("<|im_start|>assistant\n")
        }
    }

    /** Holds the reply to the line format above; the model cannot write anything else. */
    val GRAMMAR: String = """
root ::= item{0,14} "end"
item ::= (pop | burst | quote | list | zoom | cta) "\n"
pop ::= "pop|" num "|" txt "|" icon
burst ::= "burst|" num "|" txt "|" icon "|" note ";" note ";" note (";" note)?
quote ::= "quote|" num "|" long
list ::= "list|" num "|" note ";" note ";" note (";" note){0,2}
zoom ::= "zoom|" num
cta ::= "cta|" num "|" txt
num ::= [1-9] [0-9]?
txt ::= [^|;\n] [^|;\n]{1,27}
note ::= [^|;\n] [^|;\n]{1,25}
long ::= [^|;\n] [^|;\n]{5,79}
icon ::= ${ICONS.joinToString(" | ") { "\"$it\"" }}
""".trim()

    private const val GAP_MS = 2600L

    /**
     * Turns the model's reply into graphics and zooms. [taken] are graphics that stay (numbers,
     * the user's own); new pop-ups keep clear of them and of each other.
     */
    fun parse(reply: String, lines: List<Line>, taken: List<Graphic> = emptyList()): Plan {
        val byIndex = lines.associateBy { it.index }
        val graphics = mutableListOf<Graphic>()
        val zooms = mutableListOf<Zoom>()
        var bursts = 0; var quotes = 0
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
                    val label = parts.getOrNull(2)?.takeIf { it.length >= 2 }?.take(28) ?: continue
                    val icon = parts.getOrNull(3)?.takeIf { it in ICONS } ?: TopicDetector.lookup(label)?.second ?: "lightbulb"
                    val burst = parts[0] == "burst" && bursts == 0
                    val notes = if (burst) parts.getOrNull(4).orEmpty().split(';').map { it.trim() }.filter { it.length >= 2 }.take(4) else emptyList()
                    val isBurst = burst && notes.size >= 3
                    val dur = if (isBurst) 2800L else 2000L
                    val at = (anchor(line, label) - 80).coerceAtLeast(0)
                    if (!free(at, dur)) continue
                    graphics += Graphic(
                        id = id(), type = GraphicType.TOPIC, atMs = at, durationMs = dur,
                        label = label, suffix = icon, design = if (isBurst) 1 else 0,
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
                    val items = parts.getOrNull(2).orEmpty().split(';').map { it.trim() }.filter { it.length >= 2 }.take(5)
                    if (items.size < 3) continue
                    val dur = 1400L + items.size * 650L
                    val at = line.startMs
                    if (!free(at, dur)) continue
                    graphics += Graphic(id(), GraphicType.LIST, at, dur, label = items.joinToString("\n"))
                }
                "cta" -> {
                    val text = parts.getOrNull(2)?.takeIf { it.length >= 3 } ?: continue
                    val at = line.startMs
                    if (!free(at, 2400)) continue
                    graphics += Graphic(id(), GraphicType.CTA, at, 2400, label = text)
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

    private fun clean(s: String) = s.lowercase().trim { !it.isLetterOrDigit() }

    // ---------------------------------------------------------------- Burst notifications

    /** Burst notifications are kept in [Graphic.prefix], one per line as "text|icon|badge". */
    fun encodeNotes(notes: List<String>): String = notes.mapIndexed { i, n ->
        val icon = TopicDetector.lookup(n)?.second ?: noteIcon(n)
        val badge = if (i < 2) ((n.hashCode() and 0x7fffffff) % 5 + 1).toString() else ""
        "$n|$icon|$badge"
    }.joinToString("\n")

    fun decodeNotes(prefix: String): List<TopicDetector.Chip> = prefix.lines().mapNotNull { l ->
        val p = l.split('|')
        val text = p.getOrNull(0)?.trim().orEmpty()
        if (text.isEmpty()) null else TopicDetector.Chip(text, p.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "lightbulb", p.getOrNull(2)?.takeIf { it.isNotBlank() })
    }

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
