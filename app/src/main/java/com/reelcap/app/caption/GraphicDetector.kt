package com.reelcap.app.caption

import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.Word
import java.util.UUID

/**
 * Finds moments in the transcript that deserve a motion graphic: money and growth ("revenue grew
 * from 10K to 50K"), percentages, big numbers with a topic ("10,000 followers"), list steps
 * ("first", "second", "step 3"), list intros ("three tips") and punchy words ("biggest mistake").
 * Works on English and Roman Urdu/Hindi number words (hazaar, lakh, crore).
 */
object GraphicDetector {

    /** Minimum time between the START of two graphics; an earlier one is cut short to make room. */
    private const val MIN_GAP_MS = 1400L
    private const val MIN_SHOW_MS = 1200L
    private const val MAX_NUDGE_MS = 900L
    @JvmStatic var DEBUG = false

    private val small = mapOf(
        "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7,
        "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14,
        "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19, "twenty" to 20,
        "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90,
        "ek" to 1, "teen" to 3, "char" to 4, "chaar" to 4, "panch" to 5, "paanch" to 5, "das" to 10, "bees" to 20, "pachas" to 50,
    )
    private val scales = mapOf(
        "hundred" to 100.0, "sau" to 100.0, "thousand" to 1e3, "k" to 1e3, "hazar" to 1e3, "hazaar" to 1e3, "hazār" to 1e3,
        "lakh" to 1e5, "lac" to 1e5, "lakhs" to 1e5, "million" to 1e6, "m" to 1e6, "mil" to 1e6, "crore" to 1e7, "crores" to 1e7,
        "billion" to 1e9, "b" to 1e9, "arab" to 1e9, "grand" to 1e3,
    )
    private val ordinals = mapOf("first" to 1, "second" to 2, "third" to 3, "fourth" to 4, "fifth" to 5, "sixth" to 6, "seventh" to 7, "eighth" to 8, "ninth" to 9, "tenth" to 10, "pehla" to 1, "doosra" to 2, "teesra" to 3)
    private val listNouns = setOf("tips", "steps", "ways", "mistakes", "reasons", "things", "rules", "secrets", "habits", "tricks", "lessons", "hacks", "ideas", "tools", "signs", "apps", "books", "strategies", "questions", "facts", "myths")
    private val stepWords = setOf("step", "tip", "number", "rule", "reason", "mistake", "lesson", "point")
    private val growth = setOf("grew", "grow", "growing", "increase", "increased", "doubled", "tripled", "jumped", "scaled", "went", "boosted", "climbed", "rose", "hit", "reached", "made", "earned", "generated", "revenue", "sales", "profit", "income", "barh", "barha", "badha")
    private val topics = listOf(
        "revenue", "sales", "profit", "profits", "income", "followers", "subscribers", "views", "customers", "clients", "users",
        "downloads", "orders", "students", "members", "likes", "leads", "engagement", "conversion", "conversions", "growth",
        "people", "dollars", "rupees", "days", "months", "years", "hours", "videos", "posts", "kg", "pounds",
    )
    private val callouts = setOf("secret", "mistake", "mistakes", "warning", "truth", "hack", "important", "never", "stop", "biggest", "warning")
    private val currencyWords = mapOf("dollars" to "$", "dollar" to "$", "bucks" to "$", "usd" to "$", "rupees" to "Rs ", "rupee" to "Rs ", "rupay" to "Rs ", "rupaye" to "Rs ", "rupaya" to "Rs ", "rs" to "Rs ", "pkr" to "Rs ", "inr" to "₹", "euros" to "€", "pounds" to "£")

    internal data class Num(val start: Int, val end: Int, val value: Double, val percent: Boolean, val prefix: String, val suffix: String)

    private fun clean(t: String) = t.lowercase().trim().trim('.', ',', '!', '?', ';', ':', '"', '\'', '(', ')')

    /** Parses one number mention starting at [i], or null. */
    internal fun numberAt(words: List<Word>, i: Int): Num? {
        val raw = words[i].text.trim()
        val first = clean(raw)
        var prefix = ""
        var suffix = ""
        var percent = false
        var value: Double
        var j = i

        val digit = Regex("""^([$€£₹]|rs\.?)?\s*(\d[\d,]*(?:\.\d+)?)\s*([kmb]|%|x)?$""").find(first.replace("rs ", "rs"))
        if (digit != null) {
            prefix = when (val p = digit.groupValues[1]) { "" -> ""; "rs", "rs." -> "Rs "; else -> p }
            value = digit.groupValues[2].replace(",", "").toDoubleOrNull() ?: return null
            when (digit.groupValues[3]) {
                "k" -> value *= 1e3
                "m" -> value *= 1e6
                "b" -> value *= 1e9
                "%" -> percent = true
                "x" -> suffix = "x"
            }
            if (raw.trim().endsWith("%")) percent = true
        } else {
            // Spelled-out: "fifty thousand", "two point five million", "do lakh"
            var total = 0.0
            var current = 0.0
            var any = false
            // "a hundred", "a million"
            if ((first == "a" || first == "an") && j + 1 < words.size && scales.containsKey(clean(words[j + 1].text)) && clean(words[j + 1].text).length > 1) {
                current = 1.0; any = true; j++
            }
            while (j < words.size) {
                val w = clean(words[j].text)
                val sm = small[w]
                val sc = scales[w]
                when {
                    sm != null -> { current += sm; any = true }
                    sc != null && any -> { if (sc >= 1000) { total += (if (current == 0.0) 1.0 else current) * sc; current = 0.0 } else current = (if (current == 0.0) 1.0 else current) * sc }
                    w == "and" && any && j + 1 < words.size && (small.containsKey(clean(words[j + 1].text))) -> Unit
                    else -> break
                }
                j++
            }
            if (!any) return null
            value = total + current
            j -= 1
            if (clean(words[j].text) == "grand" && prefix.isEmpty()) prefix = "$"
        }
        // Trailing scale or unit words.
        var k = j + 1
        while (k < words.size && k <= j + 2) {
            val w = clean(words[k].text)
            val sc = scales[w]
            when {
                sc != null && sc >= 1000 && digit != null && w.length > 1 -> { value *= sc; j = k; if (w == "grand" && prefix.isEmpty()) prefix = "$" }
                w == "percent" || w == "feesad" || w == "per" && k + 1 < words.size && clean(words[k + 1].text) == "cent" -> { percent = true; j = if (w == "per") k + 1 else k }
                currencyWords.containsKey(w) && prefix.isEmpty() -> { prefix = currencyWords.getValue(w); j = k }
                else -> break
            }
            k++
        }
        if (percent) suffix = "%"
        return Num(i, j, value, percent, prefix, suffix)
    }

    private fun topicNear(words: List<Word>, from: Int, to: Int): String? {
        fun ends(i: Int) = words[i].text.trim().lastOrNull()?.let { it in ".!?" } == true
        for (d in 0..5) {
            listOf(to + d, from - d).forEach { idx ->
                // Only words of the same sentence say what the number is about.
                if (idx in words.indices && (if (idx > to) (to until idx).none(::ends) else (idx until from).none(::ends))) {
                    val w = clean(words[idx].text)
                    if (w in topics && w !in currencyWords) return w
                }
            }
        }
        return null
    }

    private fun isSentenceStart(words: List<Word>, i: Int): Boolean {
        if (i == 0) return true
        val prev = words[i - 1].text.trim()
        return prev.endsWith('.') || prev.endsWith('!') || prev.endsWith('?') || prev.endsWith(',') || (words[i].startMs - words[i - 1].endMs) > 450
    }

    /** Up to [max] words after [i], stopping at the end of the clause. */
    private fun phraseAfter(words: List<Word>, i: Int, max: Int = 3): String {
        val out = mutableListOf<String>()
        for (w in words.drop(i + 1).take(max)) {
            val c = clean(w.text)
            if (c.isEmpty()) break
            out += c
            if (w.text.trim().last() in ".,!?;:") break
        }
        return out.joinToString(" ").uppercase()
    }

    private val timeUnits = mapOf(
        "second" to "SECOND", "seconds" to "SECONDS", "minute" to "MINUTE", "minutes" to "MINUTES", "hour" to "HOUR", "hours" to "HOURS",
        "day" to "DAY", "days" to "DAYS", "week" to "WEEK", "weeks" to "WEEKS", "month" to "MONTH", "months" to "MONTHS",
        "year" to "YEAR", "years" to "YEARS", "din" to "DAYS", "hafte" to "WEEKS", "mahine" to "MONTHS", "saal" to "YEARS",
    )
    private val moneyWords = setOf(
        "spend", "spending", "spent", "cost", "costs", "costing", "make", "made", "making", "earn", "earned", "earning", "earnings",
        "revenue", "profit", "profits", "sales", "budget", "paid", "pay", "paying", "raised", "worth", "salary", "income", "invested", "lost", "kamaya", "kamaate", "kamata", "kamai", "kamaai", "kharch",
    )
    private val contrast = setOf(
        "now", "today", "ago", "then", "used", "before", "later", "went", "grew", "to", "became", "jumped", "increased", "dropped",
        "fell", "up", "down", "into", "doubled", "tripled", "ab", "pehle",
    )
    private val fillers = setOf("like", "um", "uh", "just", "basically", "actually")
    /** Words that start a new clause, so a label stops before them. */
    private val clauseBreaks = setOf("and", "so", "but", "then", "because", "or", "like", "which", "while", "aur", "phir", "lekin")

    /** A label never ends on one of these ("PAID IN"). */
    private val DANGLING = setOf("in", "on", "at", "of", "for", "to", "a", "an", "the", "with", "by", "per", "my", "your", "our", "is", "was", "from", "over", "under", "every", "each", "that", "this", "i", "we", "just", "only")

    private class Cand(val g: Graphic, val prio: Int, val first: Int, val last: Int)

    private fun unitAt(words: List<Word>, i: Int): String? = if (i in words.indices) timeUnits[clean(words[i].text)] else null

    private fun plural(unit: String, v: Double): String =
        if (v == 1.0) unit.removeSuffix("S") else if (unit.endsWith("S")) unit else unit + "S"

    /** Short clause after [i] for a label, without fillers or a leading "from". */
    private fun clauseAfter(words: List<Word>, i: Int, max: Int = 5): String {
        if (i in words.indices && words[i].text.trim().lastOrNull() in listOf('.', '!', '?')) return ""
        val out = mutableListOf<String>()
        var j = i + 1
        while (j < words.size && out.size < max) {
            val raw = words[j].text.trim()
            val c = clean(raw)
            if (c.isEmpty() || c in timeUnits || numberAt(words, j) != null) break
            if (c in clauseBreaks) break
            if (!(out.isEmpty() && (c in fillers || c == "from" || c == "of"))) out += c
            if (raw.last() in ".,!?;:") break
            j++
        }
        while (out.isNotEmpty() && out.last() in DANGLING) out.removeAt(out.lastIndex)
        return out.joinToString(" ").uppercase()
    }

    private fun isMoney(words: List<Word>, n: Num): Boolean {
        if (n.prefix.isNotEmpty()) return true
        if (n.percent || n.value < 100) return false
        val lo = (n.start - 4).coerceAtLeast(0)
        val hi = (n.end + 3).coerceAtMost(words.lastIndex)
        return (lo..hi).any { clean(words[it].text) in moneyWords }
    }

    /** "SPEND PER VIDEO", "REVENUE", ... from the words around two amounts. */
    private fun moneyLabel(words: List<Word>, a: Num, b: Num): String {
        val lo = (a.start - 5).coerceAtLeast(0)
        val around = (lo..(b.end + 3).coerceAtMost(words.lastIndex)).map { clean(words[it].text) }
        val what = when {
            around.any { it.startsWith("spen") || it == "budget" || it == "kharch" } -> "SPEND"
            around.any { it.startsWith("cost") } -> "COST"
            around.any { it == "revenue" || it == "sales" } -> "REVENUE"
            around.any { it.startsWith("profit") } -> "PROFIT"
            around.any { it == "salary" || it == "income" || it.startsWith("earn") || it.startsWith("mak") || it == "made" || it == "kamaya" } -> "EARNINGS"
            else -> topicNear(words, b.start, b.end)?.uppercase() ?: "GROWTH"
        }
        // "... a video", "per video", "each month"
        val k = b.end + 1
        val per = if (k + 1 < words.size && clean(words[k].text) in setOf("a", "an", "per", "each", "every", "of", "har")) clean(words[k + 1].text) else null
        return if (per != null && per.length > 2 && per !in fillers) "$what PER ${per.uppercase()}" else what
    }

    private val ctaWords = setOf("follow", "subscribe", "save")
    /** Word after a number -> (social design, label): followers/subscribers/views use the views card, likes the heart. */
    private val socialWords = mapOf(
        "followers" to (2 to "followers"), "follower" to (2 to "followers"),
        "subscribers" to (2 to "subscribers"), "subs" to (2 to "subscribers"),
        "views" to (2 to "views"),
        "likes" to (1 to ""),
    )

    private val NUMBERS = setOf(GraphicType.CHART, GraphicType.COUNTER, GraphicType.PERCENT, GraphicType.SOCIAL, GraphicType.RATING)
    /** At most one number per this much video, however many are said. */
    private const val NUMBER_EVERY_MS = 14_000L

    /** How much a number deserves its place: growth and money first, "3 weeks" and "5 tips" last. */
    private fun worth(g: Graphic): Int = when (g.type) {
        GraphicType.CHART -> if (g.fromValue != null) 5 else 3
        GraphicType.SOCIAL -> 4
        GraphicType.RATING -> 3
        GraphicType.PERCENT -> 3
        else -> if (g.prefix.isNotBlank() || g.value >= 1000) 4 else 1
    }

    /**
     * What's worth showing, from everything that could be: only the strongest numbers, so a video isn't one
     * counter after another, and quotes, lists, comparisons and names in the room that leaves.
     */
    private fun varied(words: List<Word>): List<Graphic> {
        val found = detect(words)
        if (words.isEmpty()) return found
        val length = words.last().endMs - words.first().startMs
        val numbers = found.filter { it.type in NUMBERS }.sortedWith(compareByDescending<Graphic> { worth(it) }.thenBy { it.atMs })
        val most = Math.round(length / NUMBER_EVERY_MS.toDouble()).toInt().coerceAtLeast(1)
        val moments = MomentDetector.detect(words)
        fun over(a: Graphic, b: Graphic) = a.atMs < b.atMs + b.durationMs + 200 && b.atMs < a.atMs + a.durationMs + 200
        val kept = mutableListOf<Graphic>()
        for (n in numbers) {
            if (kept.size >= most) break
            // A small count doesn't push out a quote or a list, and two numbers don't follow each other closely.
            if (worth(n) < 3 && moments.any { over(it, n) }) continue
            if (kept.any { kotlin.math.abs(it.atMs - n.atMs) < 5000 }) continue
            kept += n
        }
        val added = moments.filter { m -> kept.none { over(it, m) } }
        val rest = found.filter { f -> f.type !in NUMBERS && added.none { over(it, f) } }
        return (kept + added + rest).sortedBy { it.atMs }
    }

    /** What's said turned into pop-ups of every kind, fitted around each other; with [scenes], the strongest moments go full screen. */
    fun detectAll(words: List<Word>, scenes: Boolean = false, mine: List<Graphic> = emptyList()): List<Graphic> {
        val main = varied(words).let { if (scenes) SceneFinder.place(words, it, mine) else it }
        return (main + TopicDetector.detect(words, main)).sortedBy { it.atMs }
    }

    /** What the app adds to [p] by itself for [words], by what's switched on. [mine] are graphics that stay. */
    fun forProject(p: com.reelcap.app.data.Project, words: List<Word>, mine: List<Graphic> = emptyList()): List<Graphic> = when {
        p.titlesOn -> withTitles(words, p.scenesOn, mine) ?: forProject(p.copy(autoTitles = false), words, mine)
        p.autoGraphics -> detectAll(words, p.scenesOn, mine)
        p.scenesOn -> SceneFinder.place(words, varied(words), mine).filter { it.isScene }
        else -> emptyList()
    }

    /** Titles above the speaker, with the strongest moments full screen; null when nothing in the talk makes one. */
    private fun withTitles(words: List<Word>, scenes: Boolean, mine: List<Graphic>): List<Graphic>? {
        val full = if (scenes) SceneFinder.place(words, varied(words), mine).filter { it.isScene } else emptyList()
        val titles = TitlePlanner.plan(words, full, mine)
        return if (titles.isEmpty()) null else (full + titles).sortedBy { it.atMs }
    }

    /** [p] with the app's own graphics found again for what's switched on; ones the person made or changed stay. */
    fun refreshed(p: com.reelcap.app.data.Project): com.reelcap.app.data.Project {
        val manual = p.graphics.filterNot { it.auto }
        val auto = com.reelcap.app.data.PopupDesigns.dress(forProject(p, p.groups.flatMap { it.words }, manual.filterNot { it.isPicture }), p.id)
        return p.copy(graphics = (manual + auto).sortedBy { it.atMs }, graphicsDetected = true, topicsDetected = true)
    }

    fun detect(words: List<Word>): List<Graphic> {
        if (words.isEmpty()) return emptyList()
        val cands = mutableListOf<Cand>()
        val used = BooleanArray(words.size)
        fun id() = UUID.randomUUID().toString().take(10)
        fun at(idx: Int) = (words[idx].startMs - 120).coerceAtLeast(0)
        fun add(prio: Int, first: Int, last: Int, g: Graphic) {
            cands += Cand(g, prio, first, last)
            for (k in first..last.coerceAtMost(words.lastIndex)) used[k] = true
        }

        val endMs = words.last().endMs
        var ctaAdded = false

        // All number mentions, in order.
        val nums = mutableListOf<Num>()
        run {
            var i = 0
            while (i < words.size) {
                val n = numberAt(words, i)
                if (n != null) { nums += n; i = n.end + 1 } else i++
            }
        }

        // 1. Two amounts of money compared ("100 grand a video ... now 1.5 million a video").
        for (x in 0 until nums.size - 1) {
            val a = nums[x]
            val b = nums[x + 1]
            if (used[a.start] || used[b.start]) continue
            if (b.start - a.end > 16 || a.value == b.value) continue
            val aMoney = isMoney(words, a)
            val bMoney = isMoney(words, b)
            if (!(aMoney && bMoney) && !((aMoney || bMoney) && a.value >= 100 && b.value >= 100)) continue
            val between = ((a.start - 4).coerceAtLeast(0) until b.start).map { clean(words[it].text) }
            if (between.none { it in contrast }) continue
            val prefix = b.prefix.ifEmpty { a.prefix }
            // Start climbing on the turn ("... now we're spending ...") so the number lands as the amount is said.
            val turn = ((a.end + 1) until b.start).firstOrNull { clean(words[it].text) in contrast } ?: b.start
            val reveal = (words[turn].startMs - words[a.start].startMs).coerceIn(0, 6000)
            add(5, a.start, b.end, Graphic(
                id(), GraphicType.CHART, at(a.start), reveal + 2300, value = b.value, fromValue = a.value,
                prefix = prefix, suffix = b.suffix, label = moneyLabel(words, a, b), revealMs = reveal,
            ))
        }

        // 2. Durations and ranges: "three or four months", "one to two months", "a couple weeks", "a month or two".
        var i = 0
        while (i < words.size) {
            if (used[i]) { i++; continue }
            val w = clean(words[i].text)
            val next = if (i + 1 < words.size) clean(words[i + 1].text) else ""
            var lo: Double? = null
            var hi: Double? = null
            var unitIdx = -1
            var labelFrom = -1
            if ((w == "a" || w == "an") && next == "couple") {
                val u = if (unitAt(words, i + 2) != null) i + 2 else if (i + 3 < words.size && clean(words[i + 2].text) == "of" && unitAt(words, i + 3) != null) i + 3 else -1
                if (u > 0) { hi = 2.0; unitIdx = u }
            } else if ((w == "a" || w == "an" || w == "one" || w == "ek") && unitAt(words, i + 1) != null && i + 3 < words.size && clean(words[i + 2].text) == "or") {
                val m = numberAt(words, i + 3)
                if (m != null && m.value in 2.0..12.0) { lo = 1.0; hi = m.value; unitIdx = i + 1; labelFrom = m.end; used[m.end] = true }
            } else {
                val n = numberAt(words, i)
                if (n != null && !n.percent && n.prefix.isEmpty() && n.value in 1.0..1000.0) {
                    var j = n.end + 1
                    if (j + 1 < words.size && clean(words[j].text) in setOf("or", "to", "-", "se")) {
                        val m = numberAt(words, j + 1)
                        if (m != null && m.value > n.value && m.value <= 1000) { lo = n.value; hi = m.value; j = m.end + 1 }
                    }
                    if (unitAt(words, j) != null) { if (hi == null) hi = n.value; unitIdx = j }
                }
            }
            if (unitIdx > 0 && hi != null) {
                val after = if (unitIdx + 1 < words.size) clean(words[unitIdx + 1].text) else ""
                if (after == "ago" || after == "pehle" || after == "old") { i = unitIdx + 1; continue } // "two years ago" is context, not a stat
                val unit = plural(unitAt(words, unitIdx)!!, if (lo != null) 2.0 else hi)
                val summary = (i - 3..i - 1).any { it >= 0 && clean(words[it].text) in setOf("so", "total", "overall", "altogether") }
                val label = clauseAfter(words, maxOf(unitIdx, labelFrom))
                add(if (summary) 3 else 2, i, maxOf(unitIdx, labelFrom), Graphic(id(), GraphicType.COUNTER, at(i), 1900, value = hi, fromValue = lo, suffix = " $unit", label = label))
                i = unitIdx + 1; continue
            }
            i++
        }

        // 3. Everything else: steps, percentages, list intros, single amounts, callouts.
        i = 0
        while (i < words.size) {
            if (used[i]) { i++; continue }
            val w = clean(words[i].text)

            // Ordinal step at the start of a sentence: "First, ..." / "Step two ..."
            val ord = ordinals[w]
            if (ord != null && isSentenceStart(words, i)) {
                add(2, i, i, Graphic(id(), GraphicType.STEP, at(i), 1700, value = ord.toDouble(), label = phraseAfter(words, i)))
                i++; continue
            }
            if (w in stepWords && i + 1 < words.size) {
                val n = numberAt(words, i + 1)
                if (n != null && n.value in 1.0..20.0 && !n.percent) {
                    add(2, i, n.end, Graphic(id(), GraphicType.STEP, at(i), 1700, value = n.value, label = phraseAfter(words, n.end).ifEmpty { "${w.uppercase()} ${n.value.toInt()}" }))
                    i = n.end + 1; continue
                }
            }

            val n = numberAt(words, i)
            if (n == null) {
                // "iPhone vs Android", "renting versus buying"
                if ((w == "vs" || w == "versus") && i > 0 && i + 1 < words.size && !used[i - 1]) {
                    val left = clean(words[i - 1].text); val right = clean(words[i + 1].text)
                    if (left.length > 1 && right.length > 1) {
                        add(3, i - 1, i + 1, Graphic(id(), GraphicType.COMPARE, at(i - 1), 2200, label = "${left.replaceFirstChar { it.uppercase() }} | ${right.replaceFirstChar { it.uppercase() }}", design = 0))
                        i += 2; continue
                    }
                }
                // "Follow for more", "subscribe", "save this" near the end.
                if (!ctaAdded && w in ctaWords && words[i].startMs > endMs * 0.6) {
                    val design = when (w) { "subscribe" -> 1; "save" -> 2; else -> 0 }
                    val text = when (w) { "subscribe" -> "SUBSCRIBE"; "save" -> "Save this for later"; else -> "Follow for more" }
                    add(3, i, i, Graphic(id(), GraphicType.CTA, at(i), 2400, label = text, design = design))
                    ctaAdded = true
                    i++; continue
                }
                if (w in callouts && words[i].isKey || (w == "mistake" || w == "secret")) {
                    val prev = if (i > 0) clean(words[i - 1].text) else ""
                    val text = (if (prev in setOf("biggest", "big", "one", "real", "only", "number")) "$prev $w" else w).uppercase()
                    add(1, i, i, Graphic(id(), GraphicType.CALLOUT, at(i), 1400, label = text))
                }
                i++; continue
            }
            if (n.end < words.size && used[n.end]) { i = n.end + 1; continue }
            val isYear = !n.percent && n.prefix.isEmpty() && n.value in 1900.0..2100.0 && n.value % 1 == 0.0
            if (isYear) { i = n.end + 1; continue }

            val window = words.subList((i - 6).coerceAtLeast(0), (n.end + 7).coerceAtMost(words.size)).map { clean(it.text) }
            val topic = topicNear(words, n.start, n.end)

            // "from X to Y"
            if (n.end + 2 < words.size && clean(words[n.end + 1].text) == "to") {
                val m = numberAt(words, n.end + 2)
                val fromWord = i > 0 && clean(words[i - 1].text) == "from"
                if (m != null && m.value > n.value && (fromWord || window.any { it in growth })) {
                    val reveal = (words[m.start].startMs - words[n.start].startMs).coerceIn(0, 4000)
                    add(4, n.start, m.end, Graphic(
                        id(), GraphicType.CHART, at(i), reveal + 2300, value = m.value, fromValue = n.value,
                        prefix = m.prefix.ifEmpty { n.prefix }, suffix = m.suffix, label = (topic ?: "growth").uppercase(), revealMs = reveal,
                    ))
                    i = m.end + 1; continue
                }
            }

            val next1 = if (n.end + 1 < words.size) clean(words[n.end + 1].text) else ""
            val next2 = if (n.end + 2 < words.size) clean(words[n.end + 2].text) else ""
            val social = socialWords[next1] ?: socialWords[next2]
            if (!n.percent && social != null && n.value >= 10) {
                val (design, lbl) = social
                add(4, n.start, n.end + 1, Graphic(id(), GraphicType.SOCIAL, at(i), 2600, value = n.value, label = lbl, design = design))
                i = n.end + 1; continue
            }
            // "4.8 out of 5", "9 out of 10", "5 stars"
            if (!n.percent && next1 == "out" && next2 == "of") {
                val m = numberAt(words, n.end + 3)
                if (m != null && m.value in 3.0..10.0 && n.value <= m.value) {
                    add(4, n.start, m.end, Graphic(id(), GraphicType.RATING, at(i), 2400, value = n.value, fromValue = m.value, label = (topic ?: "").uppercase(), design = if (m.value == 5.0) 0 else 1))
                    i = m.end + 1; continue
                }
            }
            if (!n.percent && (next1 == "stars" || next1 == "star") && n.value in 1.0..5.0) {
                add(4, n.start, n.end + 1, Graphic(id(), GraphicType.RATING, at(i), 2400, value = n.value, fromValue = 5.0, label = (topic ?: "").uppercase(), design = 0))
                i = n.end + 1; continue
            }

            when {
                n.percent && n.value in 1.0..100.0 ->
                    add(3, n.start, n.end, Graphic(id(), GraphicType.PERCENT, at(i), 2300, value = n.value, suffix = "%", label = (topic ?: "").uppercase()))
                n.value in 2.0..20.0 && !n.percent && n.prefix.isEmpty() && n.end + 1 < words.size &&
                    (listNouns.contains(clean(words[n.end + 1].text)) || (n.end + 2 < words.size && listNouns.contains(clean(words[n.end + 2].text)))) -> {
                    val noun = if (listNouns.contains(clean(words[n.end + 1].text))) clean(words[n.end + 1].text) else "${clean(words[n.end + 1].text)} ${clean(words[n.end + 2].text)}"
                    add(2, n.start, n.end, Graphic(id(), GraphicType.COUNTER, at(i), 1800, value = n.value, label = noun.uppercase()))
                }
                isMoney(words, n) && (n.prefix.isNotEmpty() || n.value >= 1000) ->
                    add(3, n.start, n.end, Graphic(id(), GraphicType.COUNTER, at(i), 2100, value = n.value, prefix = n.prefix, suffix = n.suffix, label = (topic ?: clauseAfter(words, n.end).takeIf { it.length <= 20 } ?: clauseAfter(words, n.end, 3)).uppercase()))
                (n.prefix.isNotEmpty() || n.value >= 100) && window.any { it in growth } ->
                    add(3, n.start, n.end, Graphic(id(), GraphicType.CHART, at(i), 2600, value = n.value, prefix = n.prefix, suffix = n.suffix, label = (topic ?: "revenue").uppercase()))
                n.value >= 100 && topic != null ->
                    add(2, n.start, n.end, Graphic(id(), GraphicType.COUNTER, at(i), 2100, value = n.value, prefix = n.prefix, suffix = n.suffix, label = topic.uppercase()))
                n.suffix == "x" ->
                    add(2, n.start, n.end, Graphic(id(), GraphicType.COUNTER, at(i), 1900, value = n.value, suffix = "x", label = (topic ?: "faster").uppercase()))
            }
            i = n.end + 1
        }

        // Keep the most important ones when they crowd each other, then trim so none overlap.
        if (DEBUG) cands.forEach { println("cand p${it.prio} ${it.g.type} @${it.g.atMs} ${it.g.fromValue}->${it.g.value}${it.g.suffix} '${it.g.label}'") }
        val kept = mutableListOf<Graphic>()
        fun clashes(g: Graphic) = kept.any { k ->
            val guard = if (k.revealMs > 0) k.revealMs + 1500 else MIN_GAP_MS
            val gGuard = if (g.revealMs > 0) g.revealMs + 1500 else MIN_GAP_MS
            g.atMs in (k.atMs - gGuard + 1) until (k.atMs + guard)
        }
        for (c in cands.sortedWith(compareByDescending<Cand> { it.prio }.thenBy { it.g.atMs })) {
            if (!clashes(c.g)) { kept += c.g; continue }
            // Crowded: nudge it a little later rather than lose it, if that still lands on its words.
            val earlier = kept.filter { it.atMs <= c.g.atMs && it.revealMs == 0L }.maxOfOrNull { it.atMs } ?: continue
            val nudged = c.g.copy(atMs = earlier + MIN_GAP_MS)
            if (nudged.atMs - c.g.atMs <= MAX_NUDGE_MS && !clashes(nudged)) kept += nudged
        }
        kept.sortBy { it.atMs }
        for (k in 0 until kept.size - 1) {
            val a = kept[k]
            val next = kept[k + 1].atMs
            if (a.atMs + a.durationMs > next - 80) kept[k] = a.copy(durationMs = (next - 80 - a.atMs).coerceAtLeast(MIN_SHOW_MS))
        }
        return kept
    }

    /** Compact display: 50000 -> 50K, 1250000 -> 1.25M, 12.5 -> 12.5 */
    fun format(v: Double, prefix: String = "", suffix: String = ""): String {
        val abs = kotlin.math.abs(v)
        val body = when {
            abs >= 1e9 -> trim(v / 1e9) + "B"
            abs >= 1e6 -> trim(v / 1e6) + "M"
            abs >= 1e4 -> trim(v / 1e3) + "K"
            abs >= 1000 -> String.format(java.util.Locale.US, "%,d", v.toLong())
            v % 1.0 == 0.0 -> v.toLong().toString()
            else -> String.format(java.util.Locale.US, "%.1f", v)
        }
        return prefix + body + suffix
    }

    private fun trim(x: Double): String {
        val s = String.format(java.util.Locale.US, if (x >= 100) "%.0f" else "%.1f", x)
        return s.removeSuffix(".0")
    }
}
