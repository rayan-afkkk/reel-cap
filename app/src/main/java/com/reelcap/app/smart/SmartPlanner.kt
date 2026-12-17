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

    private val SYSTEM = """
You are a top editor of short vertical videos (reels, shorts, TikToks). You read a numbered transcript of a video on any topic, in any language, and plan what appears on screen so it looks professionally edited.

Write one edit per line, in exactly one of these forms:
hook|1|Title                   a 2 to 5 word title for the first seconds that makes people keep watching
pop|LINE|Label|icon            a small pop-up naming the thing being talked about
burst|LINE|Label|icon|A;B;C    the thing plus 3 or 4 phone notifications that fit it
list|LINE|A;B;C                when the speaker lists 3 or more tips, steps or things
quote|LINE|Quote               the punchline, in the speaker's words
zoom|LINE                      punch in on an emotional, funny or surprising line
cta|LINE|Text                  where the speaker asks to follow, subscribe, save or comment
Finish with: end

Rules:
- Videos can be about anything: food, travel, fitness, study, tech, gaming, beauty, fashion, family, pets, sport, faith, money, business. Fit the edit to this video's topic.
- Write every label, notification and quote in the same language and script as the transcript.
- LINE is the number of the line where it is said. Most lines get nothing: about one edit every 2 lines, never two on one line.
- Labels are 1 to 3 words in Title Case naming the thing ("Tokyo Trip", "Leg Day", "Home Bakery"), never a copy of the sentence.
- Notifications sound like real phone alerts for the topic: fitness "Workout done"; food "Order ready"; travel "Boarding now"; study "Exam tomorrow"; gaming "Victory!"; money "Payment received".
- hook, burst, list, quote and cta at most once each. Put burst on the most exciting moment.
- List items are 1 to 3 words. A quote is at most 10 words.
- Two to four zooms.
- Never invent facts the speaker did not say.
- icon is one of: ${ICONS.joinToString(", ")}
""".trim()

    /**
     * Two short examples on different topics, languages and lengths, with edits on different
     * lines, so the model reads the content instead of copying a pattern.
     */
    private val EXAMPLES = listOf(
        """
1: Okay, this is the pasta that went viral in Italy.
2: I tried it at home three times.
3: The first time I almost burned the whole kitchen.
4: The trick is the pasta water, it makes the sauce creamy.
5: You only need garlic, butter and parmesan.
6: It takes ten minutes, start to finish.
7: My family finished the whole pot in five minutes.
8: Save this so you can make it tonight.
Language: English.
""".trim() to """
hook|1|Viral Pasta At Home
zoom|3
pop|4|Pasta Water Trick|chef-hat
list|5|Garlic;Butter;Parmesan
burst|7|Family Dinner|utensils|Dinner's ready;Plates empty;5-star review
cta|8|Save for tonight
end
""".trim(),
        """
1: Todos me decían que era imposible perder diez kilos sin gimnasio.
2: Pero caminé diez mil pasos cada día durante tres meses.
3: Dejé el azúcar, dormí ocho horas y bebí más agua.
4: La constancia vale más que la motivación.
5: Sígueme para la segunda parte.
Language: Spanish.
""".trim() to """
hook|1|Menos 10 Kilos Sin Gimnasio
burst|2|10.000 Pasos|footprints|Meta cumplida;Nuevo récord;Racha de 30 días
list|3|Sin azúcar;Dormir 8 horas;Más agua
quote|4|La constancia vale más que la motivación
cta|5|Sígueme para la parte 2
end
""".trim(),
    )

    /**
     * The language to write the plan in, in words the model understands, from Whisper's
     * language code. Urdu and Hindi in Roman script are named as such so the plan matches the
     * captions. Null when unknown.
     */
    fun languageName(code: String?, roman: Boolean): String? {
        val c = code?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "auto" } ?: return null
        if (roman && c == "ur") return "Roman Urdu (Urdu written in English letters)"
        if (roman && c == "hi") return "Hinglish (Hindi written in English letters)"
        val name = java.util.Locale(c).getDisplayLanguage(java.util.Locale.ENGLISH)
        return name.takeIf { it.isNotBlank() && !it.equals(c, ignoreCase = true) }
    }

    /**
     * The full prompt in the ChatML format the bundled model uses. [busy] are lines that already
     * show a number graphic; [language] names the language to write in. [skipThinking] opens the reply with an empty thinking block, for
     * models that would otherwise think out loud first.
     */
    fun prompt(lines: List<Line>, busy: Set<Int> = emptySet(), skipThinking: Boolean = false, language: String? = null): String {
        val transcript = lines.joinToString("\n") { "${it.index}: ${it.text}" }
        val note = buildString {
            if (busy.isNotEmpty()) append("\nLines ${busy.sorted().joinToString(", ")} already show a number graphic, so leave them free.")
            if (language != null) append("\nLanguage: $language. Write every title, label, notification and quote in $language.")
        }
        return buildString {
            append("<|im_start|>system\n").append(SYSTEM).append("<|im_end|>\n")
            EXAMPLES.forEach { (input, output) ->
                append("<|im_start|>user\n").append(input).append("<|im_end|>\n")
                append("<|im_start|>assistant\n").append(output).append("<|im_end|>\n")
            }
            append("<|im_start|>user\n").append(transcript).append(note).append("<|im_end|>\n")
            append("<|im_start|>assistant\n")
            if (skipThinking) append("<think>\n\n</think>\n\n")
        }
    }

    /**
     * Holds the reply to the line format above; the model cannot write anything else. Labels are
     * held to six words (longer ones are dropped when parsed) and quotes to twelve, so it
     * has to sum up instead of copying the line. Each of quote, burst, list, cta and hook can be written once: the rules below track which
     * have been used (one state per combination), while pops and zooms can repeat. Chinese,
     * Japanese and Korean characters are kept out: the model sometimes drifts into them.
     */
    val GRAMMAR: String = buildString {
        val once = listOf("quote", "burst", "list", "cta", "hook")
        for (mask in 0 until (1 shl once.size)) {
            append(if (mask == 0) "root" else "s$mask").append(" ::= plain ").append(if (mask == 0) "root" else "s$mask")
            once.forEachIndexed { i, k -> if (mask and (1 shl i) == 0) append(" | ").append(k).append(" \"\\n\" s").append(mask or (1 shl i)) }
            append(" | \"end\"\n")
        }
        append(
            """
plain ::= (pop | zoom) "\n"
pop ::= "pop|" num "|" label "|" icon
burst ::= "burst|" num "|" label "|" icon "|" note ";" note ";" note (";" note)?
quote ::= "quote|" num "|" qw (" " qw){2,11}
list ::= "list|" num "|" note ";" note ";" note (";" note){0,2}
zoom ::= "zoom|" num
cta ::= "cta|" num "|" qw (" " qw){1,7}
hook ::= "hook|" num "|" cap (" " qw){1,5}
num ::= [1-9] [0-9]?
label ::= cap (" " qw){0,5}
cap ::= [^ a-z|;\n\u2E80-\u9FFF\uAC00-\uD7AF\uF900-\uFAFF\uFF00-\uFFEF] [^ |;\n\u2E80-\u9FFF\uAC00-\uD7AF\uF900-\uFAFF\uFF00-\uFFEF]{0,15}
note ::= qw (" " qw){0,5}
qw ::= [^ |;\n\u2E80-\u9FFF\uAC00-\uD7AF\uF900-\uFAFF\uFF00-\uFFEF]{1,16}
icon ::= ${ICONS.joinToString(" | ") { "\"$it\"" }}
""".trimIndent()
        )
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
