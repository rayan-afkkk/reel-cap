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
        "billion" to 1e9, "b" to 1e9, "arab" to 1e9,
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
    private val currencyWords = mapOf("dollars" to "$", "dollar" to "$", "bucks" to "$", "usd" to "$", "rupees" to "Rs ", "rs" to "Rs ", "pkr" to "Rs ", "inr" to "₹", "euros" to "€", "pounds" to "£")

    private data class Num(val start: Int, val end: Int, val value: Double, val percent: Boolean, val prefix: String, val suffix: String)

    private fun clean(t: String) = t.lowercase().trim().trim('.', ',', '!', '?', ';', ':', '"', '\'', '(', ')')

    /** Parses one number mention starting at [i], or null. */
    private fun numberAt(words: List<Word>, i: Int): Num? {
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
        }
        // Trailing scale or unit words.
        var k = j + 1
        while (k < words.size && k <= j + 2) {
            val w = clean(words[k].text)
            val sc = scales[w]
            when {
                sc != null && sc >= 1000 && digit != null -> { value *= sc; j = k }
                w == "percent" || w == "per" && k + 1 < words.size && clean(words[k + 1].text) == "cent" -> { percent = true; j = if (w == "per") k + 1 else k }
                currencyWords.containsKey(w) && prefix.isEmpty() -> { prefix = currencyWords.getValue(w); j = k }
                else -> break
            }
            k++
        }
        if (percent) suffix = "%"
        return Num(i, j, value, percent, prefix, suffix)
    }

    private fun topicNear(words: List<Word>, from: Int, to: Int): String? {
        for (d in 0..5) {
            listOf(to + d, from - d).forEach { idx ->
                if (idx in words.indices) {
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

    fun detect(words: List<Word>): List<Graphic> {
        if (words.isEmpty()) return emptyList()
        val out = mutableListOf<Graphic>()
        fun add(atIdx: Int, g: (Long) -> Graphic) {
            val at = (words[atIdx].startMs - 120).coerceAtLeast(0)
            val prev = out.lastOrNull()
            if (prev != null) {
                if (at - prev.atMs < MIN_GAP_MS) return
                if (prev.atMs + prev.durationMs > at - 80) {
                    out[out.size - 1] = prev.copy(durationMs = (at - 80 - prev.atMs).coerceAtLeast(MIN_SHOW_MS))
                }
            }
            out += g(at)
        }
        fun id() = UUID.randomUUID().toString().take(10)

        var i = 0
        while (i < words.size) {
            val w = clean(words[i].text)

            // Ordinal step at the start of a sentence: "First, ..." / "Step two ..."
            val ord = ordinals[w]
            if (ord != null && isSentenceStart(words, i)) {
                add(i) { at -> Graphic(id(), GraphicType.STEP, at, 1700, value = ord.toDouble(), label = phraseAfter(words, i)) }
                i++; continue
            }
            if (w in stepWords && i + 1 < words.size) {
                val n = numberAt(words, i + 1)
                if (n != null && n.value in 1.0..20.0 && !n.percent) {
                    add(i) { at -> Graphic(id(), GraphicType.STEP, at, 1700, value = n.value, label = "${w.uppercase()} ${n.value.toInt()}".let { lbl -> phraseAfter(words, n.end).ifEmpty { lbl } }) }
                    i = n.end + 1; continue
                }
            }

            val n = numberAt(words, i)
            if (n == null) {
                // Punchy callout words.
                if (w in callouts && words[i].isKey || (w == "mistake" || w == "secret")) {
                    val prev = if (i > 0) clean(words[i - 1].text) else ""
                    val text = (if (prev in setOf("biggest", "big", "one", "real", "only", "number")) "$prev $w" else w).uppercase()
                    add(i) { at -> Graphic(id(), GraphicType.CALLOUT, at, 1400, label = text) }
                }
                i++; continue
            }
            val isYear = !n.percent && n.prefix.isEmpty() && n.value in 1900.0..2100.0 && n.value % 1 == 0.0
            if (isYear) { i = n.end + 1; continue }

            val window = words.subList((i - 6).coerceAtLeast(0), (n.end + 7).coerceAtMost(words.size)).map { clean(it.text) }
            val topic = topicNear(words, n.start, n.end)

            // "from X to Y"
            var handled = false
            if (n.end + 2 < words.size && clean(words[n.end + 1].text) == "to") {
                val m = numberAt(words, n.end + 2)
                val fromWord = i > 0 && clean(words[i - 1].text) == "from"
                if (m != null && m.value > n.value && (fromWord || window.any { it in growth })) {
                    val prefix = m.prefix.ifEmpty { n.prefix }
                    add(i) { at -> Graphic(id(), GraphicType.CHART, at, 2800, value = m.value, fromValue = n.value, prefix = prefix, suffix = m.suffix, label = (topic ?: "growth").uppercase()) }
                    i = m.end + 1; handled = true
                }
            }
            if (handled) continue

            when {
                n.percent && n.value in 1.0..100.0 ->
                    add(i) { at -> Graphic(id(), GraphicType.PERCENT, at, 2300, value = n.value, suffix = "%", label = (topic ?: "").uppercase()) }
                n.value in 2.0..20.0 && !n.percent && n.prefix.isEmpty() && n.end + 1 < words.size &&
                    (listNouns.contains(clean(words[n.end + 1].text)) || (n.end + 2 < words.size && listNouns.contains(clean(words[n.end + 2].text)))) -> {
                    val noun = if (listNouns.contains(clean(words[n.end + 1].text))) clean(words[n.end + 1].text) else "${clean(words[n.end + 1].text)} ${clean(words[n.end + 2].text)}"
                    add(i) { at -> Graphic(id(), GraphicType.COUNTER, at, 1800, value = n.value, label = noun.uppercase()) }
                }
                (n.prefix.isNotEmpty() || n.value >= 100) && window.any { it in growth } ->
                    add(i) { at -> Graphic(id(), GraphicType.CHART, at, 2600, value = n.value, prefix = n.prefix, suffix = n.suffix, label = (topic ?: "revenue").uppercase()) }
                n.value >= 100 && (topic != null || n.prefix.isNotEmpty()) ->
                    add(i) { at -> Graphic(id(), GraphicType.COUNTER, at, 2100, value = n.value, prefix = n.prefix, suffix = n.suffix, label = (topic ?: "").uppercase()) }
                n.suffix == "x" ->
                    add(i) { at -> Graphic(id(), GraphicType.COUNTER, at, 1900, value = n.value, suffix = "x", label = (topic ?: "faster").uppercase()) }
            }
            i = n.end + 1
        }
        return out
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
