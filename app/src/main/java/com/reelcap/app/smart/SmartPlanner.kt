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

    /** [replaced]: ids of graphics already on screen that a new one takes the place of. */
    /** [replaced]: graphics these take the place of. [shortened]: ones that end sooner to make room, with their new lengths. */
    data class Plan(val graphics: List<Graphic>, val zooms: List<Zoom>, val replaced: Set<String> = emptySet(), val shortened: Map<String, Long> = emptyMap())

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
        "target", "clock", "calendar", "timer", "trending-up", "trending-down", "bell", "piggy-bank", "landmark", "bitcoin",
        "flame", "zap", "star", "smile", "triangle-alert", "lock", "gift", "sun",
        "cpu", "globe", "message-circle", "crown", "tv", "badge-check",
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
    /** The longest a pop-up the person asked for waits for room after its words. */
    private const val MAX_WAIT_MS = 3000L
    /** The same when it would otherwise not fit at all, and what a graphic already there keeps at least. */
    private const val MAX_SHIFT_MS = 6000L
    private const val SEEN_MS = 1400L
    /** Longest label and list item or notification that still reads at a glance. */
    private const val MAX_LABEL = 26
    private const val MAX_ITEM = 24

    /**
     * Turns the model's reply into graphics and zooms. [taken] are graphics that stay (numbers,
     * the user's own); new pop-ups keep clear of them and of each other. With [asked] the person asked
     * for these themselves, so they are not dropped for lack of room: a pop-up already there gives way,
     * or the new one comes a moment later.
     */
    fun parse(reply: String, lines: List<Line>, taken: List<Graphic> = emptyList(), asked: Boolean = false): Plan {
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
        val replaced = mutableSetOf<String>()
        val shortened = mutableMapOf<String, Long>()
        /** The last one asked for gets its moment, whatever is there: between what stays, as close to [at] as it goes. Its place and length. */
        fun squeeze(at: Long, dur: Long): Pair<Long, Long> {
            val stays = taken.filter { it.id !in replaced && !it.auto && it.type != GraphicType.TOPIC } + graphics
            fun length(g: Graphic) = shortened[g.id] ?: g.durationMs
            // It waits for a scene to end, however long that is; only one that runs to the end of the video ends sooner.
            fun place(cutScenes: Boolean): Long? {
                fun seen(g: Graphic) = if (g.isScene && !cutScenes) length(g) + 100 else minOf(length(g), maxOf(SEEN_MS, length(g) * 6 / 10))
                return (stays.filter { it.atMs + seen(it) - at <= MAX_SHIFT_MS || it.isScene && it.atMs <= at }.map { it.atMs + seen(it) }.filter { it > at && it < lines.last().endMs } + at).sorted()
                    .firstOrNull { s -> stays.none { s >= it.atMs && s < it.atMs + seen(it) || it.atMs > s && it.atMs < s + SEEN_MS } }
            }
            val s = place(false) ?: place(true)
            // Nowhere at all: the newest wish wins.
            val from = s ?: at
            val next = if (s == null) null else stays.map { it.atMs }.filter { it > from }.minOrNull()
            val length = minOf(dur, (next ?: Long.MAX_VALUE) - from)
            taken.filter { it.id !in replaced && it.atMs < from + length && from < it.atMs + length(it) }.forEach { g ->
                if (s != null && g in stays) shortened[g.id] = from - g.atMs else replaced += g.id
            }
            return from to length
        }
        fun spot(at: Long, dur: Long): Long? {
            if (free(at, dur)) return at
            if (!asked) return null
            fun clash(g: Graphic) = at < g.atMs + g.durationMs + 300 && g.atMs < at + dur + 300
            val roomInAnswer = graphics.none { clash(it) || kotlin.math.abs(it.atMs - at) < GAP_MS }
            val there = taken.filter { it.id !in replaced && clash(it) }
            // One topic pop-up takes the place of another.
            if (roomInAnswer && there.all { it.type == GraphicType.TOPIC }) { replaced += there.map { it.id }; return at }
            val end = lines.last().endMs
            (taken + graphics).flatMap { listOf(it.atMs + it.durationMs + 300, it.atMs + GAP_MS) }
                .filter { it > at && it - at <= MAX_WAIT_MS && it < end }.sorted().firstOrNull { free(it, dur) }?.let { return it }
            // No room nearby: what the app placed by itself makes way, what the person added stays.
            if (roomInAnswer && there.all { it.auto || it.type == GraphicType.TOPIC }) { replaced += there.map { it.id }; return at }
            return null
        }
        for (raw in reply.lineSequence()) {
            val parts = raw.trim().split('|').map { it.trim() }
            if (parts.size < 2) continue
            val line = parts[1].toIntOrNull()?.let { byIndex[it] } ?: continue
            when (parts[0]) {
                "pop", "burst" -> {
                    // Too long to read in a pop-up: better no pop-up than a cut-off one.
                    val given = parts.getOrNull(2).orEmpty()
                    val named = parts.getOrNull(3)?.lowercase()?.takeIf { it in ICONS }
                    val label = given.takeIf { it.length in 2..MAX_LABEL }
                        ?: (if (asked) shorten(given, MAX_LABEL).ifEmpty { named?.substringBefore('-')?.replaceFirstChar { it.uppercase() } } else null) ?: continue
                    val icon = named ?: given.lowercase().takeIf { it in ICONS } ?: TopicDetector.lookup(label)?.second ?: "lightbulb"
                    val burst = parts[0] == "burst" && bursts == 0
                    val notes = if (burst) parts.getOrNull(4).orEmpty().split(';').map { it.trim() }.filter { it.length in 2..MAX_ITEM }.distinctBy { it.lowercase() }.take(4) else emptyList()
                    val isBurst = burst && notes.size >= 3
                    val dur = if (isBurst) 2800L else 2000L
                    val want = (anchor(line, label) - 80).coerceAtLeast(0)
                    val (at, length) = spot(want, dur)?.let { it to dur } ?: (if (asked) squeeze(want, dur) else null) ?: continue
                    graphics += Graphic(
                        id = id(), type = GraphicType.TOPIC, atMs = at, durationMs = length,
                        label = label, suffix = icon, design = if (isBurst) cluster else single,
                        prefix = if (isBurst) encodeNotes(notes) else "",
                    )
                    if (isBurst) bursts++
                }
                "quote" -> {
                    if (quotes > 0) continue
                    val text = parts.getOrNull(2)?.takeIf { it.length >= 6 } ?: continue
                    val dur = (900L + text.split(' ').size * 260L).coerceIn(2400, 4200)
                    val (at, length) = spot(line.startMs, dur)?.let { it to dur } ?: (if (asked) squeeze(line.startMs, dur) else null) ?: continue
                    graphics += Graphic(id(), GraphicType.QUOTE, at, length, label = text.trimEnd('.'))
                    quotes++
                }
                "list" -> {
                    val items = parts.getOrNull(2).orEmpty().split(';').map { it.trim() }.map { if (asked) shorten(it, MAX_ITEM) else it }
                        .filter { it.length in 2..MAX_ITEM }.distinctBy { it.lowercase() }.take(5)
                    if (items.size < (if (asked) 2 else 3)) continue
                    val dur = 1400L + items.size * 650L
                    val (at, length) = spot(line.startMs, dur)?.let { it to dur } ?: (if (asked) squeeze(line.startMs, dur) else null) ?: continue
                    graphics += Graphic(id(), GraphicType.LIST, at, length, label = items.joinToString("\n"))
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
        return Plan(graphics.sortedBy { it.atMs }, zooms.sortedBy { it.atMs }, replaced, shortened)
    }

    /** [s] cut at a word so it fits [max] letters; empty when not even the first word fits. */
    private fun shorten(s: String, max: Int): String =
        if (s.length <= max) s.takeIf { it.length >= 2 }.orEmpty() else s.take(max + 1).substringBeforeLast(' ', "").trimEnd(',', ' ', '-')

    /** Start of the word in [line] that best matches the label, so the pop-up lands as it's said. */
    internal fun anchor(line: Line, label: String): Long {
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
