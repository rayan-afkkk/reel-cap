package com.reelcap.app.caption

import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.TitleKind
import com.reelcap.app.data.TitleMark
import com.reelcap.app.data.TitleRow
import com.reelcap.app.data.Word
import java.util.UUID
import kotlin.math.abs

/**
 * Turns what's said into titles above the speaker, sentence by sentence, the way an editor does by hand:
 * steps get a label, an amount gets a line of its own, what's wrong is crossed out as the right thing comes
 * in, things listed in one breath arrive one by one, and a short sentence is simply set in two lines. Every
 * row lands on the word it shows. A title always reads as a finished phrase: when nothing in a sentence
 * does, that sentence gets none.
 */
object TitlePlanner {

    /** One spoken word, cleaned up. [index] is its place in the transcript. */
    private class Tok(val index: Int, val word: Word) {
        val raw = word.text.trim().replace('’', '\'').replace('‘', '\'')
        val low = raw.lowercase().trim { !it.isLetterOrDigit() && it != '%' && it != '$' }
        /** As it's written, without the punctuation around it. */
        val show = raw.trim { !it.isLetterOrDigit() && it !in "%$€£₹+#@" && it.category != CharCategory.NON_SPACING_MARK && it.category != CharCategory.COMBINING_SPACING_MARK }
        val last = raw.trimEnd('"', '”', '\'', ')').lastOrNull()
        val quoted = raw.firstOrNull()?.let { it in "\"“" } == true
        val stops get() = last != null && last in ".!?।۔؟…"
        val pauses get() = last != null && last in ",;:،" || raw.endsWith("-") || raw.endsWith("—") || raw.endsWith("–")
        val asks get() = last == '?' || last == '؟'
    }

    private class Row(
        val text: String, val kind: TitleKind, /** The word it lands on. */ val at: Int, val icon: String = "",
        val mark: TitleMark = TitleMark.NONE, /** The word the mark is drawn on, at its end. */ val markAt: Int = at,
        val beside: Boolean = false, /** After the word, for rows that aren't said. */ val late: Long = 0,
    )

    private class Draft(val from: Int, val to: Int, val rows: List<Row>, val score: Int)

    /** A list the video announced ("3 mistakes"), so its points can be counted. */
    private class Course(val noun: String, val total: Int)

    private enum class Talk { ENGLISH, HINDI, OTHER }

    const val LEAD_MS = 70L
    private const val HOLD_MS = 700L
    const val SHORTEST_MS = 850L
    private const val LONGEST_MS = 5200L
    /** A gap shorter than this between two titles only flickers. */
    private const val BRIDGE_MS = 520L
    private const val LONGEST_LINE = 22
    private const val LONGEST_BIG = 18
    /** The longest title, in letters: more than this can't be read while it's said. */
    private const val WHOLE = 46

    /**
     * Titles for [words]. [scenes] and [mine] are what's already on screen (full-screen scenes, and what the
     * person added): titles make room for both.
     */
    fun plan(words: List<Word>, scenes: List<Graphic> = emptyList(), mine: List<Graphic> = emptyList()): List<Graphic> {
        val toks = words.mapIndexed { i, w -> Tok(i, w) }.filter { it.low.isNotEmpty() && !FillerWords.isFiller(it.word) }
            .let { all -> all.filterIndexed { i, t -> all.getOrNull(i + 1)?.low != t.low || t.pauses || t.low.length < 2 } }
        if (toks.isEmpty()) return emptyList()
        val drafts = Writer(toks, words).write()
        // Something the person dragged elsewhere leaves the place over the head free.
        return time(drafts, toks, scenes + mine.filter { it.isScene || it.isTitle && !it.auto || !it.isTitle && it.y < 0f })
    }

    /**
     * A title asked for by hand: [rows] top to bottom, over [words] (what's said there). Each row lands on
     * its first word that is said; the ones in between share the time.
     */
    fun custom(rows: List<TitleRow>, words: List<Word>): Graphic? {
        if (rows.isEmpty() || words.isEmpty()) return null
        fun key(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        val heard = words.map { key(it.text) }
        val from = (words.first().startMs - LEAD_MS).coerceAtLeast(0)
        val until = words.last().endMs
        val on = arrayOfNulls<Long>(rows.size)
        var next = 0
        rows.forEachIndexed { i, r ->
            val first = r.text.split(' ', '/').map(::key).firstOrNull { it.length > 1 || it.firstOrNull()?.isDigit() == true } ?: return@forEachIndexed
            val k = (next until heard.size).firstOrNull { heard[it] == first } ?: return@forEachIndexed
            on[i] = (words[k].startMs - LEAD_MS - from).coerceAtLeast(0)
            next = k + 1
        }
        // The title is up from the start of the line, so its first row never waits.
        on[0] = 0
        for (i in 1 until rows.size) if (on[i] == null) {
            val after = (i + 1 until rows.size).firstNotNullOfOrNull { k -> on[k]?.let { k to it } }
            val prev = on[i - 1]!!
            on[i] = if (after != null) prev + (after.second - prev) / (after.first - i + 1) else prev + ((until - from - prev) / (rows.size - i + 1)).coerceIn(150, 500)
        }
        val last = on.maxOf { it!! }
        val length = maxOf(until - from + HOLD_MS, last + 1200).coerceIn(1400, maxOf(LONGEST_MS, last + 1200))
        val timed = rows.mapIndexed { i, r -> r.copy(atMs = on[i]!!, markMs = if (r.mark == TitleMark.NONE) 0 else on[i]!! + 420) }
        return Graphic(UUID.randomUUID().toString().take(10), GraphicType.TITLE, from, length, design = 0, rows = timed, auto = false)
    }

    /** A short [text] as the rows of a title: split where the rows come out about equally long, the last one in colour. */
    fun rowsOf(text: String): List<TitleRow> {
        val said = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (said.isEmpty()) return emptyList()
        val whole = said.joinToString(" ")
        val parts = when { whole.length <= 13 || said.size == 1 -> 1; whole.length <= 30 || said.size == 2 -> 2; else -> 3 }
        fun split(from: Int, left: Int): List<String> {
            if (left == 1) return listOf(said.drop(from).joinToString(" "))
            return (from + 1..said.size - left + 1).map { k -> listOf(said.subList(from, k).joinToString(" ")) + split(k, left - 1) }.minBy { r -> r.maxOf { it.length } }
        }
        return split(0, parts).let { r -> r.mapIndexed { i, t -> TitleRow(t, if (i == r.lastIndex) TitleKind.BIG else TitleKind.LINE) } }
    }

    // ------------------------------------------------------------------ timing

    private fun time(drafts: List<Draft>, toks: List<Tok>, busy: List<Graphic>): List<Graphic> {
        fun start(d: Draft) = (toks[d.rows.minOf { it.at }].word.startMs - LEAD_MS).coerceAtLeast(0)
        val kept = mutableListOf<Draft>()
        val said = ArrayDeque<String>()
        for (d in drafts.sortedBy { start(it) }) {
            val text = d.rows.joinToString(" ") { it.text }.lowercase()
            if (text in said) continue
            val last = kept.lastOrNull()
            if (last != null && start(d) - start(last) < SHORTEST_MS) {
                // Two at once: the stronger one stays.
                if (d.score <= last.score) continue
                kept.removeAt(kept.lastIndex)
            }
            kept += d
            said.addLast(text)
            if (said.size > 4) said.removeFirst()
        }
        val out = mutableListOf<Graphic>()
        kept.forEachIndexed { i, d ->
            val from = start(d)
            val next = kept.getOrNull(i + 1)?.let { start(it) } ?: Long.MAX_VALUE
            val lastBeat = d.rows.maxOf { maxOf(toks[it.at].word.startMs + it.late, if (it.mark == TitleMark.NONE) 0 else toks[it.markAt].word.endMs) }
            var to = maxOf(toks[d.to].word.endMs + HOLD_MS, lastBeat + 900).coerceAtMost(maxOf(from + LONGEST_MS, lastBeat + 1200))
            if (to > next || next - to < BRIDGE_MS) to = next
            // Full-screen scenes and the person's own pop-ups come first.
            for (b in busy) {
                val s = b.atMs; val e = b.atMs + b.durationMs
                if (from < e && to > s) to = if (from < s) s else from
            }
            if (to - from < SHORTEST_MS) return@forEachIndexed
            val rows = d.rows.map { r ->
                TitleRow(
                    r.text, r.kind, atMs = (toks[r.at].word.startMs - LEAD_MS + r.late - from).coerceAtLeast(0), icon = r.icon, mark = r.mark,
                    markMs = if (r.mark == TitleMark.NONE) 0 else (toks[r.markAt].word.endMs - from - 60).coerceAtLeast(260), beside = r.beside,
                )
            }.filter { it.atMs < to - from - 300 }
            if (rows.isEmpty()) return@forEachIndexed
            out += Graphic(UUID.randomUUID().toString().take(10), GraphicType.TITLE, from, to - from, design = 0, rows = rows)
        }
        return out
    }

    // ------------------------------------------------------------------ writing

    private class Writer(val t: List<Tok>, val words: List<Word>) {
        val talk: Talk = run {
            val hi = t.count { it.low in HINDI }
            val en = t.count { it.low in ENGLISH }
            // "Se hai un" is Italian and "se me" is Spanish, though each of those words is Hindi too: the rest tells.
            val other = t.count { it.low in FOREIGN }
            when {
                hi > en && hi * 8 >= t.size && hi >= other -> Talk.HINDI
                en * 6 >= t.size && en >= other -> Talk.ENGLISH
                else -> Talk.OTHER
            }
        }
        val out = mutableListOf<Draft>()
        var course: Course? = null
        val icons = HashSet<String>()
        var lastIcon = -100_000L
        var lastLine = -100_000L

        fun write(): List<Draft> {
            val sentences = sentences()
            var s = 0
            while (s < sentences.size) {
                val r = sentences[s]
                val used = step(r, sentences.getOrNull(s + 1)) ?: contrast(r, sentences.getOrNull(s + 1))
                if (used != null) {
                    out += used.first
                    // What's left of the sentence it ended in.
                    val inside = if (used.first.to > r.last) sentences[s + 1] else r
                    if (used.first.from > r.first) plain(r.first until used.first.from)
                    if (used.first.to < inside.last) say(used.first.to + 1..inside.last)
                    s += used.second
                } else { say(r); s++ }
            }
            return out
        }

        private fun sentences(): List<IntRange> {
            val cut = mutableListOf<IntRange>()
            var from = 0
            for (i in t.indices) {
                val gap = if (i == t.lastIndex) Long.MAX_VALUE else t[i + 1].word.startMs - t[i].word.endMs
                if (t[i].stops || gap > 650 || (gap > 340 && i - from >= 6)) { cut += from..i; from = i + 1 }
            }
            return cut
        }

        /** Finds what stands out in [r] and titles it, then does the same with what's left on either side. */
        private fun say(r: IntRange) {
            if (r.isEmpty()) return
            val d = ask(r) ?: nots(r) ?: listed(r) ?: named(r) ?: told(r) ?: intro(r) ?: amount(r)
            if (d == null) { plain(r); return }
            if (d.from - r.first >= 3) say(r.first until d.from)
            out += d
            if (r.last - d.to >= 3) say(d.to + 1..r.last)
        }

        private fun plain(r: IntRange) {
            for (c in clauses(r)) headline(c)?.let { out += it }
        }

        // -------------------------------------------------------------- asks

        /** "Comment GUIDE and I'll send it", "follow for more", "save this for later", "link in bio". */
        private fun ask(r: IntRange): Draft? {
            for (i in r) {
                val w = t[i].low
                val opens = i == r.first || t[i - 1].pauses || t[i - 1].low in OPENERS
                if (!opens) continue
                when (w) {
                    "comment", "type", "dm" -> {
                        var x = i + 1
                        if (x <= r.last && t[x].low == "me") x++
                        while (x <= r.last && t[x].low in setOf("the", "word", "keyword")) x++
                        if (x > r.last || t[i].pauses) continue
                        if (t[x].low == "below" || t[x].low == "down") {
                            var e = x; while (e < r.last && t[e].low != "below") e++
                            return Draft(i, e, listOf(Row(w, TitleKind.LINE, i), Row((x..e).joinToString(" ") { t[it].show }, TitleKind.BIG, x)), 6)
                        }
                        val named = t[x].quoted || x > i + 1 && t[x - 1].low != "me" || t[x].show.length > 1 && t[x].show == t[x].show.uppercase() && t[x].show.any { it.isLetter() }
                        if (!named && (t[x].low in ENGLISH || w == "type")) continue
                        var e = x
                        while (e < r.last && e - x < 2 && !t[e].pauses && !t[e].raw.endsWith("\"") && !t[e].raw.endsWith("”") && t[e + 1].low !in ASK_ENDS) e++
                        if (e < r.last && !t[e].pauses && t[e + 1].low !in ASK_ENDS && !t[e].raw.last().let { it in "\"”" }) continue
                        val sends = (e + 1..r.last).firstOrNull { t[it].low in setOf("send", "give", "share") }
                        val rows = mutableListOf(
                            Row(if (w == "dm") "DM me" else w, TitleKind.LINE, i),
                            Row("“" + (x..e).joinToString(" ") { t[it].show } + "”", TitleKind.STAMP, x),
                        )
                        if (sends != null) rows += Row("I'll send it to you", TitleKind.SMALL, sends)
                        return Draft(i, if (sends != null) r.last else e, rows, 7)
                    }
                    "follow" -> {
                        var x = i + 1
                        if (x <= r.last && t[x].low !in setOf("me", "for", "us", "along", "to", "my", "this") && !t[i].stops) continue
                        if (x <= r.last && t[x].low in setOf("me", "us", "along")) x++
                        val rest = phrase(x..r.last, 20)?.takeIf { t[it.first].low in setOf("for", "to") }
                        return Draft(i, rest?.last ?: i, listOf(Row("Follow", TitleKind.LINE, i), rest?.let { Row(text(it), TitleKind.BIG, it.first) } ?: Row("for more", TitleKind.BIG, i, late = 220)), 6)
                    }
                    "subscribe" -> {
                        val rest = phrase(i + 1..r.last, 24)
                        return Draft(i, rest?.last ?: i, listOfNotNull(Row("Subscribe", TitleKind.BIG, i), rest?.let { Row(text(it), TitleKind.SMALL, it.first) }), 6)
                    }
                    "save" -> {
                        if (i + 1 > r.last || t[i + 1].low != "this") continue
                        val next = t.getOrNull(i + 2)?.low
                        if (i + 2 <= r.last && next !in setOf("video", "reel", "post", "one", "for", "so", "and", "if", "now", "because")) continue
                        val later = (i + 2..minOf(i + 5, r.last)).firstOrNull { t[it].low == "later" }
                        return Draft(i, later ?: minOf(i + 1, r.last), listOf(Row("Save this", TitleKind.LINE, i), Row("for later", TitleKind.BIG, later?.minus(1) ?: (i + 1), late = if (later == null) 200 else 0)), 6)
                    }
                    "link" -> {
                        val bio = (i + 1..minOf(i + 4, r.last)).firstOrNull { t[it].low == "bio" } ?: continue
                        return Draft(i, bio, listOf(Row("Link in bio", TitleKind.CARD, i, icon = "globe")), 6)
                    }
                }
            }
            return null
        }

        // -------------------------------------------------------------- steps

        /** "Step one", "mistake number two", "First, ...": a label over the point itself. */
        private fun step(r: IntRange, next: IntRange?): Pair<Draft, Int>? {
            var i = r.first
            while (i < r.last && t[i].low in LEAD_INS) i++
            val label: String
            var x: Int
            var noun: String? = null
            fun numberFrom(at: Int): GraphicDetector.Num? = if (at > r.last) null else number(at)?.takeIf { it.value in 1.0..20.0 && !it.percent && it.prefix.isEmpty() && it.suffix.isEmpty() }
            if (t[i].low == "the" && i < r.last) i++
            val w = t[i].low
            if (w in STEP_NOUNS) {
                val at = if (i < r.last && t[i + 1].low == "number") i + 2 else i + 1
                val n = numberFrom(at) ?: return null
                noun = if (w == "number") course?.noun else w
                label = if (noun == null) "#${n.value.toInt()}" else counted(noun, n.value.toInt())
                x = after(n)
                // "3 step 4 ways" isn't a step; "step 2 minutes away" isn't either.
                if (x <= r.last && t[x].low in UNITS) return null
            } else {
                val n = ORDINALS[w] ?: return null
                x = i + 1
                if (x <= r.last && w in setOf("first", "last") && t[x].low == "of") x += 2
                val named = x <= r.last && !t[i].pauses && t[x].low in POINTS
                if (named) { if (t[x].low !in setOf("one", "thing")) noun = t[x].low; x++ }
                else if (!t[i].pauses && x <= r.last && t[x].low !in ORDINAL_OK) return null
                if (w in setOf("finally", "lastly", "last") && !named && !t[i].pauses && w != "finally" && w != "lastly") return null
                val total = course?.total
                val k = if (n > 0) n else total ?: -1
                noun = noun ?: course?.noun ?: "step"
                label = if (k > 0) counted(noun, k) else "Last one"
            }
            // Over to the point: "is", "is to", "you need to".
            while (x <= r.last && t[x].low in setOf("is", "was", "would", "be", "that", "so", "and", "then")) x++
            var used = 1
            var point: IntRange? = if (x <= r.last) x..r.last else null
            if (point == null || point.last - point.first < 1 && t[point.first].low in ENGLISH) {
                point = next ?: return null
                if (t[next.first].word.startMs - t[r.last].word.endMs > 1600) return null
                used = 2
            }
            val c = clauses(point).firstOrNull() ?: return null
            val line = strip(c)
            val body = (if (line.last - line.first == 0 && t[line.first].low !in ENGLISH && t[line.first].low.length > 2) line else phrase(c, WHOLE, point = true)) ?: return null
            return Draft(i, body.last, listOf(Row(label, TitleKind.CHIP, i)) + rows(body, false), 7) to used
        }

        private fun counted(noun: String, n: Int): String {
            val total = course?.takeIf { it.noun == noun && n <= it.total }?.total
            val num = if (n < 10) "0$n" else "$n"
            return "$noun $num" + if (total != null) " / ${if (total < 10) "0$total" else "$total"}" else ""
        }

        // -------------------------------------------------------------- one thing against another

        /** "It's not about X, it's about Y", "stop X, start Y", "instead of X, Y": the first is crossed out. */
        private fun contrast(r: IntRange, next: IntRange?): Pair<Draft, Int>? {
            fun make(from: Int, wrong: IntRange, right: IntRange, used: Int): Pair<Draft, Int>? {
                if (text(wrong).length > LONGEST_LINE || text(right).length > 26 || text(wrong).equals(text(right), true)) return null
                val rows = listOf(Row(text(wrong), TitleKind.LINE, wrong.first, mark = TitleMark.STRIKE, markAt = wrong.last)) + rows(right, false, big = true)
                return Draft(from, right.last, rows, 7) to used
            }
            for (i in r) {
                val w = t[i].low
                when {
                    w == "not" || w == "isn't" || w == "aren't" || w == "wasn't" -> {
                        if (i == r.last || t[i].pauses || t[i + 1].low in setOf("only", "just", "that", "a", "sure", "even").minus("a")) continue
                        val wrong = side(i + 1, r.last) { it == "but" } ?: continue
                        var j = wrong.last + 1
                        var end = r.last
                        var used = 1
                        if (j > r.last) { if (next == null || t[next.first].word.startMs - t[r.last].word.endMs > 900) continue; end = next.last; used = 2 }
                        val turn = t[j].low
                        if (turn == "but") { j++; if (j <= end && t[j].low in IT_IS) j++ } else if (turn in IT_IS) j++ else if (turn == "it" && t.getOrNull(j + 1)?.low == "is") j += 2 else continue
                        if (j > end || t[j].low == "not") continue
                        val right = side(j, end) ?: continue
                        return make(i, wrong, right, used) ?: continue
                    }
                    w == "stop" && i < r.last && (i == r.first || t[i - 1].pauses || t[i - 1].low in OPENERS) -> {
                        val wrong = side(i + 1, r.last) { it == "and" || it == "start" } ?: continue
                        var j = wrong.last + 1
                        var used = 1
                        var end = r.last
                        if (j > r.last) { if (next == null || t[next.first].word.startMs - t[r.last].word.endMs > 900) continue; end = next.last; used = 2 }
                        if (t[j].low == "and") j++
                        if (j >= end || t[j].low != "start") continue
                        val right = phrase(j..end, 24)?.takeIf { it.first == j } ?: continue
                        return make(i, wrong, right, used) ?: continue
                    }
                    w == "instead" && i + 1 < r.last && t[i + 1].low == "of" -> {
                        val wrong = side(i + 2, r.last) ?: continue
                        if (i == r.first || t[i - 1].low in OPENERS) {
                            if (wrong.last + 1 > r.last) continue
                            val right = phrase(wrong.last + 1..r.last, 26) ?: continue
                            return make(i, wrong, right, 1) ?: continue
                        }
                        val c = clauses(r.first until i).lastOrNull() ?: continue
                        val right = phrase(c, 26)?.takeIf { it.last == i - 1 } ?: continue
                        if (text(wrong).length > LONGEST_LINE) continue
                        return Draft(right.first, wrong.last, rows(right, false, big = true) + Row(text(wrong), TitleKind.LINE, wrong.first, mark = TitleMark.STRIKE, markAt = wrong.last), 7) to 1
                    }
                }
            }
            return null
        }

        /** One to four words from [from] to the end of their clause, or just before [until], without a leading "about the". */
        private fun side(from: Int, end: Int, until: (String) -> Boolean = { false }): IntRange? {
            var a = from
            while (a < end && t[a].low in setOf("about", "a", "an", "the", "really", "always", "to", "being", "having", "your") && !t[a].pauses) a++
            var e = a
            while (e < end && !t[e].pauses && !t[e].stops && !until(t[e + 1].low)) e++
            if (e - a > 3 || (a..e).none { content(it) } || t[e].low in DANGLING) return null
            return a..e
        }

        // -------------------------------------------------------------- lists

        /** "No team, no investors, no ads": each crossed out as it's said. */
        private fun nots(r: IntRange): Draft? {
            val at = r.filter { t[it].low == "no" && it < r.last }
            if (at.size < 2) return null
            val items = mutableListOf<IntRange>()
            for ((k, i) in at.withIndex()) {
                var e = i + 1
                val stop = at.getOrNull(k + 1)?.minus(1) ?: r.last
                while (e < stop && !t[e].pauses && t[e + 1].low !in setOf("and", "or", "just", "no")) e++
                if (e - i > 3) return null
                if (items.isNotEmpty() && i - items.last().last > 2) return null
                items += i + 1..e
            }
            if (items.size > 5 || items.any { text(it).length > 18 || t[it.last].low in DANGLING }) return null
            val head = header(r.first until at.first())
            return Draft(head?.at ?: at.first(), items.last().last, listOfNotNull(head) + items.mapIndexed { k, it -> Row(cap(text(it)), TitleKind.NO, it.first, beside = k > 0) }, 7)
        }

        /** "Water, protein and sleep": three to five short things with commas between them. */
        private fun listed(r: IntRange): Draft? {
            for (i in r) {
                if (!t[i].pauses || t[i].last != ',') continue
                val items = mutableListOf<IntRange>()
                var j = i + 1
                var closed = false
                while (j <= r.last && items.size < 4 && !closed) {
                    val joined = t[j].low in LAST_ITEM && !t[j].pauses
                    if (joined) j++
                    if (j > r.last) break
                    val from = j
                    fun ends(k: Int) = k == r.last || t[k].pauses || t[k + 1].low in LAST_ITEM
                    while (!ends(j) && j - from < (if (t[from].low in ARTICLES) 3 else 2)) j++
                    if (!ends(j)) { items.clear(); break }
                    items += from..j
                    closed = joined || j == r.last
                    j++
                }
                if (!closed || items.size < 2) continue
                val two = items.count { it.last > it.first } * 2 > items.size && i > r.first && content(i - 1) && !t[i - 1].pauses
                // At the start of a sentence it's all the words before the comma: "Video editing, design, or writing."
                items.add(0, (if (i - r.first in 1..2 && (r.first..i).all { content(it) }) r.first else if (two) i - 1 else i)..i)
                val named = items.map { g -> var a = g.first; while (a < g.last && t[a].low in ARTICLES) a++; a..g.last }
                val names = named.map { cap(text(it)) }
                if (names.map { it.lowercase() }.toSet().size != names.size) continue
                if (named.any { g -> g.any { k -> t[k].low in NOT_ITEMS || t[k].low in ENGLISH || t[k].low.any { it.isDigit() } } || text(g).length !in 3..18 }) continue
                val head = header(r.first until items.first().first)
                val found = named.map { icon(it) }
                val tiles = found.all { it != null } && found.toSet().size == found.size && names.all { it.length <= 9 }
                val rows = named.mapIndexed { k, g -> Row(names[k], if (tiles) TitleKind.ICON else TitleKind.PILL, g.first, icon = found[k].orEmpty(), beside = k > 0) }
                found.filterNotNull().forEach { icons += it }
                return Draft(head?.at ?: items.first().first, items.last().last, listOfNotNull(head) + rows, 7)
            }
            return null
        }

        /** What a list is introduced with, as one white line over it. */
        private fun header(r: IntRange): Row? {
            val c = clauses(r).lastOrNull() ?: return null
            if (c.last != r.last) return null
            val whole = strip(r)
            // A long run-up gets a title of its own.
            if (text(whole).length > 30) return null
            var a = strip(c).first
            var e = c.last
            while (e >= a && t[e].low in setOf("with", "like", "had", "have", "is", "are", "of", "a", "the", "my", "was", "were", "and", "to", "for", "about")) e--
            if (e - a > 4) { a = (a..e).lastOrNull { it > a && t[it - 1].low !in ARTICLES && starts(it) && e - it <= 4 } ?: return null }
            if (e - a < 1 || (a..e).none { content(it) }) return null
            val s = text(a..e)
            return if (s.length <= 26) Row(s, TitleKind.LINE, a) else null
        }

        // -------------------------------------------------------------- names and voices

        /** "An app called Notion": the name on a card. */
        private fun named(r: IntRange): Draft? {
            fun kind(i: Int) = (i - 1 downTo maxOf(r.first, i - 3)).firstNotNullOfOrNull { KINDS[t[it].low] }
            val i = r.firstOrNull { it > r.first && it < r.last && t[it].low in setOf("called", "named") && kind(it) != null } ?: return null
            var from = i + 1
            while (from < r.last && t[from].low in ARTICLES) from++
            var to = from - 1
            while (to < r.last && to - from < 2 && t[to + 1].show.firstOrNull()?.isUpperCase() == true && t[to + 1].low != "i") { to++; if (t[to].pauses) break }
            if (to < from) return null
            val name = text(from..to).takeIf { it.length in 2..22 } ?: return null
            val head = header(r.first until i)
            return Draft(head?.at ?: from, to, listOfNotNull(head, Row(name, TitleKind.CARD, from, icon = kind(i).orEmpty())), 7)
        }

        /** "My boss told me, you'll never make it": it arrives like a message. */
        private fun told(r: IntRange): Draft? {
            val i = r.firstOrNull { t[it].low in SPEAKERS && it < r.last } ?: return null
            var j = i + 1
            while (j < r.last && j - i < 3 && t[j].low in setOf("always", "once", "just", "even", "used", "to")) j++
            if (t[j].low !in setOf("said", "says", "told", "tells", "asked", "texted")) return null
            if (j < r.last && t[j + 1].low in setOf("me", "us", "him", "her")) j++
            if (j >= r.last || !(t[j].pauses || t[j + 1].quoted)) return null
            // A long one is cut at a comma, never in the middle.
            fun said(to: Int) = (j + 1..to).joinToString(" ") { t[it].raw }.trim('"', '“', '”', ' ').trimEnd('.', ',')
            val end = (r.last downTo j + 2).firstOrNull { (it == r.last || t[it].pauses) && said(it).length <= 44 } ?: return null
            val said = said(end)
            if (said.length < 6) return null
            val who = if (i > r.first && t[i - 1].low in setOf("his", "her", "our", "their")) cap(t[i - 1].low) + " " + t[i].low else cap(t[i].low)
            return Draft(i, end, listOf(Row("$who: ${cap(said)}", TitleKind.NOTE, j + 1)), 7)
        }

        // -------------------------------------------------------------- numbers

        private fun number(i: Int): GraphicDetector.Num? {
            // The parser works on the transcript, this on the words without fillers: only a run without any counts.
            val n = GraphicDetector.numberAt(words, t[i].index) ?: return null
            if (talk != Talk.HINDI && (n.start..n.end).any { clean(words[it].text) in HINDI_NUMBERS }) return null
            return n
        }

        private fun after(n: GraphicDetector.Num): Int = t.indexOfFirst { it.index > n.end }.let { if (it < 0) t.size else it }

        private fun shown(n: GraphicDetector.Num): String {
            val v = n.value
            fun f(x: Double): String = if (x % 1.0 == 0.0) String.format(java.util.Locale.US, "%,d", x.toLong()) else String.format(java.util.Locale.US, "%.2f", x).trimEnd('0').trimEnd('.')
            val spoken = (n.start..n.end).map { clean(words[it].text) }
            val num = when {
                spoken.any { it.startsWith("crore") } -> f(v / 1e7) + " crore"
                spoken.any { it == "lakh" || it == "lac" || it == "lakhs" } -> f(v / 1e5) + " lakh"
                v >= 1e9 -> f(v / 1e9) + "B"
                v >= 1e6 -> f(v / 1e6) + "M"
                else -> f(v)
            }
            return n.prefix + num + n.suffix
        }

        /** "Here are 3 mistakes beginners make": the count, what about, and that many dots to come. */
        private fun intro(r: IntRange): Draft? {
            for (i in r) {
                val n = number(i)?.takeIf { it.value in 2.0..20.0 && !it.percent && it.prefix.isEmpty() && it.suffix.isEmpty() } ?: continue
                val a = after(n)
                val noun = (a..minOf(a + 2, r.last)).firstOrNull { t[it].low in LIST_NOUNS } ?: continue
                if ((a until noun).any { t[it].low in ENGLISH }) continue
                val total = n.value.toInt()
                val one = t[noun].low.let { if (it.endsWith("ies")) it.dropLast(3) + "y" else it.removeSuffix("s") }
                // "The other 2 tips" later on doesn't start the count again.
                if (course == null || i - r.first <= 4) course = Course(one, total)
                val big = (listOf("$total") + (a..noun).map { t[it].show }).joinToString(" ")
                val rest = if (noun < r.last && !t[noun].pauses) phrase(noun + 1..clauses(noun + 1..r.last).first().last, 40, keepStart = true) else null
                val rows = mutableListOf(Row(big, TitleKind.BIG, i))
                if (rest != null) rows += under(rest, false)
                if (total <= 5) rows += Row("0/$total", TitleKind.DOTS, rest?.last ?: noun, late = 60)
                return Draft(i, rest?.last ?: noun, rows, 6)
            }
            return null
        }

        private fun amount(r: IntRange): Draft? {
            for (i in r) {
                val n = number(i) ?: continue
                val a = after(n)
                val next = t.getOrNull(a)?.takeIf { a <= r.last }?.low
                val plain = !n.percent && n.prefix.isEmpty() && n.suffix.isEmpty()
                val worded = t[i].low.none { it.isDigit() }
                if (plain && (n.value <= 1.0 || n.value in 1900.0..2100.0 && !worded)) continue
                val prev = if (i > r.first) t[i - 1].low else ""
                if (prev in STEP_NOUNS && plain) continue
                val unit = next in UNITS
                // "For the first 3 months I made $0": the money is the point.
                if (plain && unit && (a..r.last).any { number(it)?.prefix?.isNotEmpty() == true }) continue
                // Out of five, or stars.
                if (plain && n.value <= 5 && (next == "stars" || next == "star" || next == "out" && t.getOrNull(a + 1)?.low == "of" && number2(a + 2) == 5.0)) {
                    val end = if (next == "out") minOf(a + 2, r.last) else a
                    val rest = if (end < r.last) phrase(end + 1..r.last, 24, keepStart = true) else null
                    val before = lead(r.first, i)
                    return Draft(before?.first ?: i, rest?.last ?: end, listOfNotNull(before?.let { Row(text(it), TitleKind.LINE, it.first) }, Row(shown(n), TitleKind.STARS, i), if (before == null) rest?.let { Row(text(it), TitleKind.LINE, it.first) } else null), 7)
                }
                // Growing from one amount to another.
                if (next in setOf("to", "into") && a < r.last) {
                    val m = number(a + 1)
                    if (m != null && m.value != n.value && (prev == "from" || n.prefix.isNotEmpty() || m.prefix.isNotEmpty() || n.percent)) {
                        val b = after(m)
                        val same = m.prefix.ifEmpty { n.prefix }
                        val left = shown(n.copy(prefix = n.prefix.ifEmpty { same })); val right = shown(m.copy(prefix = same))
                        val rest = if (b <= r.last && !t[b - 1].pauses) rest(b, r.last, 26) else null
                        val c = clauses(r.first until i, merge = false).lastOrNull()?.takeIf { it.last == i - 1 }?.let { strip(it) }?.takeIf { text(it).length <= 24 && it.last > it.first }
                        return Draft(c?.first ?: i, rest?.last ?: (b - 1), listOfNotNull(
                            c?.let { Row(text(it), TitleKind.SMALL, it.first) },
                            Row(left, TitleKind.LINE, i), Row(right, TitleKind.TO, a + 1, beside = left.length + right.length <= 12),
                            rest?.let { Row(text(it), TitleKind.SMALL, it.first) },
                        ), 7)
                    }
                }
                if (plain && n.value <= 10 && !unit && (next == null || next in ENGLISH)) continue
                if (next == "ago" || unit && t.getOrNull(a + 1)?.low in setOf("ago", "old", "later")) continue
                // The amount with what it counts: "10,000 followers", "30 days".
                var end = a - 1
                var big = shown(n)
                if (plain && next != null && (unit || content(a)) && !t[a - 1].pauses) {
                    end = a
                    if (!unit && a < r.last && !t[a].pauses && content(a + 1) && big.length + t[a].show.length + t[a + 1].show.length + 2 <= 15) end = a + 1
                    big += " " + text(a..end)
                } else if (plain && n.value < 100) continue
                if (big.length > 20) continue
                val before = lead(r.first, i)
                val rest = if (end < r.last && !t[end].pauses) rest(end + 1, r.last, if (before == null) 40 else 28) else null
                val rows = mutableListOf<Row>()
                if (before != null) rows += Row(text(before), TitleKind.LINE, before.first)
                // "for 8 minutes", "over $50,000": the small word in between stays with the amount.
                val small = prev.takeIf { i > r.first && (before == null || before.last < i - 1) && it in LEAN && big.length + it.length < LONGEST_BIG }
                rows += Row(if (small != null) "$small $big" else big, TitleKind.BIG, if (small != null) i - 1 else i)
                if (rest != null) rows += under(rest, before != null)
                else if (unit && n.value in 2.0..12.0 && (r.first until i).any { t[it].low in setOf("took", "takes", "take", "spent") }) rows += Row("${n.value.toInt()}", TitleKind.BAR, i, late = 160)
                if (rows.size == 1 && big.length < 4) continue
                return Draft(before?.first ?: if (small != null) i - 1 else i, rest?.last ?: end, rows, if (plain && !unit) 4 else 6)
            }
            return null
        }

        /** What follows an amount, up to where the next thought starts. */
        private fun rest(from: Int, last: Int, max: Int): IntRange? {
            if (from > last || t[from].low in THOUGHTS) return null
            val c = clauses(from..last, merge = false).first()
            val stop = (c.first + 1..c.last).firstOrNull { t[it].low in THOUGHTS } ?: (c.last + 1)
            return phrase(c.first until stop, max, keepStart = true)?.takeIf { it.first - from <= 1 }
        }

        /** The words under a big row: one line, or two when they're many. [small] when there's a line over it already. */
        private fun under(p: IntRange, small: Boolean): List<Row> {
            if (small) return listOf(Row(text(p), TitleKind.SMALL, p.first))
            if (text(p).length <= LONGEST_LINE) return listOf(Row(text(p), TitleKind.LINE, p.first))
            val k = breaks(p).second
            return listOf(Row(text(p.first until k), TitleKind.LINE, p.first), Row(text(k..p.last), TitleKind.SMALL, k))
        }

        private fun number2(i: Int): Double? = if (i < t.size) number(i)?.value else null

        /** The words before an amount: "I made", "boil the pasta". All of them, or up to where the first small phrase ends. */
        private fun lead(from: Int, until: Int): IntRange? {
            if (until <= from) return null
            val c = clauses(from until until, merge = false).last()
            if (c.last != until - 1) return null
            var e = c.last
            while (e >= c.first && t[e].low in LEAN + setOf("a", "an", "the", "of", "like", "just", "up", "to", "exactly", "literally", "my")) e--
            if (e < c.first) return null
            var a = strip(c.first..e).first
            // "For the first three months | I made".
            if (text(a..e).length > LONGEST_LINE) (e - 1 downTo maxOf(a + 1, e - 2)).firstOrNull { t[it].low in PERSONS && t[it - 1].low !in JOINS }?.let { a = it }
            if (text(a..e).length > LONGEST_LINE) e = (e - 1 downTo a + 1).firstOrNull { text(a..it).length <= LONGEST_LINE && content(it) && (t[it + 1].low in PREPOSITIONS || t[it + 1].low in JOINS) } ?: return null
            return (a..e).takeIf { g -> g.any { content(it) || t[it].low in setOf("need", "have", "got", "only", "takes", "took") } }
        }

        // -------------------------------------------------------------- a plain sentence

        /** [r] in the pieces it's said in. With [merge], short ones that belong together stay together. */
        private fun clauses(r: IntRange, merge: Boolean = true): List<IntRange> {
            if (r.isEmpty()) return emptyList()
            class Piece(val at: IntRange, /** Followed by a turn like "because", not by a pause. */ val runsOn: Boolean)
            val parts = mutableListOf<Piece>()
            var from = r.first
            for (i in r) {
                val gap = if (i == r.last) Long.MAX_VALUE else t[i + 1].word.startMs - t[i].word.endMs
                val stop = i == r.last || t[i].pauses || gap > 380
                val next = t.getOrNull(i + 1)?.low
                val turn = !stop && i - from >= 1 && r.last - i >= 2 && t[i].low !in DANGLING &&
                    (next in TURNS || next in BRIDGES && r.last - i >= 4 && i - from >= 2 && !t[r.last].asks && text(from..r.last).length > WHOLE && (from..i).count { content(it) } >= 2 || next == "and" && r.last - i >= 3 && (i + 2..r.last).any { content(it) } && text(from..r.last).length > WHOLE && (from..i).any { content(it) })
                if (stop || turn) { parts += Piece(from..i, turn && next != "so"); from = i + 1 }
            }
            if (!merge) return parts.map { it.at }
            val out = mutableListOf<IntRange>()
            var runsOn = false
            for (p in parts) {
                val last = out.lastOrNull()
                val both = if (last == null) 0 else text(last.first..p.at.last).length
                val short = last != null && (p.at.last - p.at.first < 2 || last.last - last.first < 2)
                if (last != null && (runsOn && both <= WHOLE || short && both <= 34)) out[out.lastIndex] = last.first..p.at.last else out += p.at
                runsOn = p.runsOn
            }
            return out
        }

        private fun headline(c: IntRange): Draft? {
            val asks = t[c.last].asks
            val p = (if (asks) whole(c, WHOLE) else null) ?: phrase(c, WHOLE) ?: return null
            val all = p.first == c.first && p.last == c.last
            val ws = p.count { content(it) }
            if (ws == 0) return null
            val strong = p.any { ViralMotion.isImpact(t[it].word.text) }
            val built = rows(p, asks && p.last == c.last).toMutableList()
            val at = t[p.first].word.startMs
            // Now and then a picture of the thing itself, or a line under the word that matters.
            val pic = if (at - lastIcon > 7000 && built.size <= 2) p.firstNotNullOfOrNull { k -> icon(k..k)?.takeIf { it !in icons && it !in PLAIN_ICONS && t[k].low.length > 2 } } else null
            if (pic != null && talk != Talk.HINDI) { built.add(0, Row("", TitleKind.ICON, p.first, icon = pic)); icons += pic; lastIcon = at }
            else if (strong && at - lastLine > 9000) {
                val k = built.lastIndex
                val b = built[k]
                built[k] = Row(b.text, b.kind, b.at, b.icon, TitleMark.UNDERLINE, p.last, b.beside)
                lastLine = at
            }
            return Draft(p.first, p.last, built, (if (asks) 4 else if (all) 3 else 2) + (if (strong) 1 else 0))
        }

        private fun whole(c: IntRange, max: Int): IntRange? {
            var a = c.first
            while (a < c.last && greets(a)) a++
            return (a..c.last).takeIf { text(it).length <= max && it.last > it.first }
        }

        /** "So", "okay", "hey guys": said before the sentence really starts. */
        private fun greets(i: Int) = t[i].low in LEAD_INS || t[i].low in PEOPLE && (t[i].pauses || t.getOrNull(i - 1)?.low in GREETINGS)

        /** Whether a phrase may begin with this word. */
        private fun starts(i: Int): Boolean = when {
            t[i].low in PREPOSITIONS || t[i].low in JOINS || t[i].low in AUX || t[i].low in LOOSE -> false
            talk == Talk.OTHER -> t[i].low !in FOREIGN
            i > 0 && !t[i - 1].pauses && (content(i) && content(i - 1) || t[i - 1].low in ARTICLES || t[i - 1].low in QUANTITY) -> false
            else -> true
        }

        /** Whether a phrase may end with this word, in a clause that ends at [end]. */
        private fun closes(i: Int, end: Int): Boolean {
            val w = t[i].low
            if (i == end) return w !in DANGLING || w in CLOSERS
            if (w in DANGLING || w.endsWith("ly") || !content(i)) return false
            val next = t[i + 1].low
            if (talk == Talk.OTHER) return next in FOREIGN
            // What comes next starts something new; "tell | me" and "talk | about" would leave a verb without its object.
            return next in JOINS || next in PREPOSITIONS && next != "of" && next != "about" && next != "to" || next in AUX || next in SUBJECTS && next != "you" && next != "it" || next.endsWith("ing") && next.length > 5
        }

        /**
         * The part of a clause that makes the best title of up to [max] characters: all of it when it's short,
         * otherwise the strongest run of words that still reads as a phrase.
         */
        private fun phrase(c: IntRange, max: Int, keepStart: Boolean = false, point: Boolean = false): IntRange? {
            if (c.isEmpty()) return null
            var r = if (keepStart) c else strip(c)
            if (keepStart) { var a = r.first; while (a < r.last && t[a].low in setOf("and", "so", "is", "are", "just", "like")) a++; r = a..r.last }
            else if (r.last - r.first >= 2 && r.first > 0 && !t[r.first - 1].stops && t[r.first].low in setOf("that", "which", "who") && content(r.first + 1)) r = r.first + 1..r.last
            var e = r.last
            while (e > r.first && t[e].low in TAILS && !(t[e].low == "too" && e == r.last)) e--
            while (e > r.first && t[e].low in DANGLING && !(e == r.last && t[e].low in CLOSERS)) e--
            r = r.first..e
            val size = text(r).length
            if (size <= max) return r.takeIf { it.last > it.first && (it.any { k -> content(k) } || keepStart && it.last - it.first >= 2) || it.last == it.first && strong(it.first) }
            if (talk == Talk.OTHER && !latin()) return null
            var best: IntRange? = null
            var top = 0f
            for (a in r) {
                if (a != r.first && (keepStart || !(if (talk == Talk.HINDI) t[a - 1].low in HINDI else starts(a)))) continue
                for (b in a + 1..r.last) {
                    val n = text(a..b).length
                    if (n > max) break
                    if (n < 8 || (if (talk == Talk.HINDI) b != r.last else !closes(b, r.last))) continue
                    if (b < r.last && (a..b).count { content(it) } < 2) continue
                    var s = 0f
                    for (k in a..b) if (content(k)) s += 1f + (if (t[k].word.isKey) 1.5f else 0f) + (if (ViralMotion.isImpact(t[k].word.text)) 1.5f else 0f) + (if (t[k].low.length >= 7) 0.6f else 0f)
                    if (a == r.first) s += if (point) 6f else 2.2f
                    if (b == r.last) s += 1.2f
                    if (s > top) { top = s; best = a..b }
                }
            }
            return best?.takeIf { top >= 3f }
        }

        private fun strong(i: Int) = content(i) && (t[i].word.isKey || ViralMotion.isImpact(t[i].word.text) || t[i].low.length >= 5)

        private fun latin() = t.take(40).all { x -> x.low.all { it.code < 0x250 } }

        /** Without "so", "you know", "you need to" and the like in front. */
        private fun strip(c: IntRange): IntRange {
            if (talk != Talk.ENGLISH) {
                var a = c.first
                while (a < c.last && t[a].low in OTHER_LEADS) a++
                return a..c.last
            }
            var a = c.first
            var again = true
            while (again && a < c.last) {
                again = false
                if (greets(a)) { a++; again = true; continue }
                for (p in PHRASE_LEADS) {
                    if (a + p.size > c.last) continue
                    if (p.indices.all { t[a + it].low == p[it] } && (a + p.size..c.last).any { content(it) }) { a += p.size; again = true; break }
                }
            }
            // "The biggest mistake beginners make | is waiting": the second half without its "is".
            if (a > 0 && !t[a - 1].stops && a + 2 <= c.last && !t[c.last].asks && t[a].low in BRIDGES) a++
            // Only one small word left: keep what was there.
            return if ((a..c.last).none { content(it) }) c else a..c.last
        }

        private fun content(i: Int): Boolean = i in t.indices && t[i].low.let { w -> w.length > 1 && w !in ENGLISH && (talk != Talk.HINDI || w !in HINDI) && (talk != Talk.OTHER || w !in FOREIGN) || w.any { it.isDigit() } }

        /** The words of [r] as they're shown, with spoken numbers in digits. */
        private fun text(r: IntRange): String {
            val sb = StringBuilder()
            var i = r.first
            while (i <= r.last) {
                val n = number(i)?.takeIf { (it.value > 1.0 || it.percent || it.prefix.isNotEmpty() || it.end > it.start) && after(it) <= r.last + 1 }
                val s = if (n != null) shown(n) else t[i].show
                if (sb.isNotEmpty()) sb.append(' ')
                sb.append(s)
                i = if (n != null) maxOf(after(n), i + 1) else i + 1
            }
            return sb.toString()
        }

        private fun cap(s: String) = s.replaceFirstChar { it.uppercase() }

        private fun icon(r: IntRange): String? = TopicDetector.lookup(r.joinToString(" ") { t[it].low })?.second

        /** What it costs to start a new line before word [k]: least where the voice would break too. */
        private fun breakCost(k: Int): Float {
            // Never inside a number ("a hundred | and fifty"), and an amount stays with what it counts.
            val said = (maxOf(0, k - 4) until k).mapNotNull { number(it) }.maxOfOrNull { after(it) } ?: 0
            if (said > k) return 100f
            val before = t[k - 1].low; val now = t[k].low
            var cost = 0f
            if (said == k && now !in PREPOSITIONS) cost += 14f
            when (talk) {
                Talk.HINDI -> { if (before in HINDI_JOINS) cost += 10f else if (now in HINDI && now !in HINDI_JOINS) cost += 14f; return cost }
                Talk.OTHER -> { if (before in FOREIGN) cost += 16f else if (now in FOREIGN) cost -= 5f; return cost }
                Talk.ENGLISH -> Unit
            }
            if (before in ARTICLES || before in QUANTITY || before == "one") cost += 30f
            else if (before in PREPOSITIONS || before in JOINS) cost += if (now in ARTICLES) 9f else 18f
            else if (before in AUX || before in SUBJECTS) cost += 11f
            // "how | I work".
            else if (before in ASKING) cost += 14f
            // "wake | up", "try | it": the small word belongs to the one before.
            if (now in LOOSE || now == "it" && content(k - 1)) cost += 20f
            else if (now in ARTICLES || now in PREPOSITIONS || now in JOINS || now in WHEN || t[k - 1].pauses) cost -= 6f
            else if (now in SUBJECTS) cost -= 3f
            else if (now in ASKING) cost -= 5f
            // "the perfect | time": worst when it leaves one word alone.
            else if (content(k - 1) && content(k)) cost += if (k == t.lastIndex || t[k].stops || t[k].pauses) 9f else 5f
            return cost
        }

        private fun over(n: Int, max: Int) = (n - max).coerceAtLeast(0) * 4f

        /** The best place for one break in [p], and its cost. */
        private fun breaks(p: IntRange): Pair<Float, Int> {
            var best = p.first + 1
            var least = Float.MAX_VALUE
            for (k in p.first + 1..p.last) {
                val a = text(p.first until k).length; val b = text(k..p.last).length
                var cost = abs(a - b * 1.2f) * 0.9f + over(a, LONGEST_LINE) + over(b, LONGEST_BIG) + breakCost(k)
                if ((k..p.last).none { content(it) }) cost += 20f
                if (a < 4) cost += 6f
                if (cost < least) { least = cost; best = k }
            }
            return least to best
        }

        /** [p] on one line, two or three, broken where it sounds natural: white, then the point in colour, then the rest. */
        private fun rows(p: IntRange, asks: Boolean, big: Boolean = false): List<Row> {
            val end = if (asks) "?" else ""
            val all = text(p)
            if (p.first == p.last || all.length <= 14 || big && all.length <= LONGEST_BIG) return listOf(Row(all + end, TitleKind.BIG, p.first))
            val (two, k) = breaks(p)
            if (all.length <= LONGEST_LINE && two > 11f) return listOf(Row(all + end, TitleKind.BIG, p.first))
            if (all.length > 27 && p.last - p.first >= 3) {
                var least = Float.MAX_VALUE
                var x = 0; var y = 0
                for (i in p.first + 1 until p.last) for (j in i + 1..p.last) {
                    val a = text(p.first until i).length; val b = text(i until j).length; val c = text(j..p.last).length
                    var cost = abs(a - b * 1.15f) * 0.8f + abs(c - 14) * 0.35f + over(a, 20) + over(b, 17) + over(c, 28) + breakCost(i) + breakCost(j)
                    if ((i until j).none { content(it) }) cost += 14f
                    if (a < 4) cost += 6f
                    // The coloured row carries the point, not "and add".
                    if (b < 8 && (t[i].low in PREPOSITIONS || t[i].low in JOINS)) cost += 6f
                    if (cost < least) { least = cost; x = i; y = j }
                }
                if (least < two + 3f) return listOf(Row(text(p.first until x), TitleKind.LINE, p.first), Row(text(x until y), TitleKind.BIG, x), Row(text(y..p.last) + end, TitleKind.SMALL, y))
            }
            return listOf(Row(text(p.first until k), TitleKind.LINE, p.first), Row(text(k..p.last) + end, TitleKind.BIG, k))
        }
    }

    private fun clean(s: String) = s.lowercase().trim { !it.isLetterOrDigit() && it != '%' && it != '$' }
    private fun set(s: String) = s.split(' ').filter { it.isNotEmpty() }.toSet()

    // ------------------------------------------------------------------ small words

    private val ARTICLES = set("a an the my your his her its our their this these those every each any some")
    private val QUANTITY = set("more most very really so too much many few less no only even never always")
    private val PREPOSITIONS = set("in on at of for to with by from into onto about over under after before between through during without within around as than per against across behind via like")
    private val JOINS = set("and or but so because cause if when while that which who whose where until unless though although since whether then")
    private val AUX = set("is are was were be been being am do does did have has had will would can could should may might must gonna going isn't aren't")
    private val SUBJECTS = set("i he she we they it you i'm you're he's she's we're they're it's that's there's i've you've we've they've i'll you'll we'll they'll he'll she'll i'd you'd we'd they'd there here what's who's")
    private val MORE = set("me him us them what how why just not don't doesn't didn't can't won't couldn't wouldn't shouldn't let's all also again now up out off down get got one own same other another both such ever still yet maybe okay ok yes yeah well right oh")
    private val ENGLISH = ARTICLES + QUANTITY + PREPOSITIONS + JOINS + AUX + SUBJECTS + MORE
    /** A title never ends on one of these. */
    private val DANGLING = ARTICLES - setOf("this", "her", "these", "those") + PREPOSITIONS + JOINS + AUX +
        set("i he she we they i'm you're he's she's we're they're it's that's there's i've you've we've they've i'll you'll we'll they'll i'd you'd what's who's let's just very really so not don't doesn't didn't can't won't also only even no more most")
    /** Unless it's the last word of the sentence: "what I started with", "do more". */
    private val CLOSERS = set("on over with about for in through before after around more most so not is are was do did does can will would have has had don't can't won't didn't")
    private val TAILS = set("right okay ok yeah guys though too anyway bro man yes please now listen")

    private val LEAD_INS = set("so and but now okay ok well look listen guys hey hi hello yeah yes yep right also then basically actually honestly literally seriously like just anyway obviously because cause bro man oh plus meanwhile again finally therefore")
    private val PEOPLE = set("everyone everybody guys friends people")
    private val GREETINGS = set("hey hi hello so okay")
    private val PHRASE_LEADS = listOf(
        "you know what", "you know", "i mean", "i think that", "i think", "i guess", "i feel like", "i believe", "to be honest", "trust me", "believe me", "let me tell you", "let me show you",
        "here's the thing", "here is the thing", "here's what", "the thing is", "of course", "in fact", "by the way", "for example", "which means", "that means", "after that", "first of all",
        "what i do is", "what i did was", "what you do is", "what you need to do is", "what you want to do is", "all you have to do is", "all you need to do is", "all you need is", "the best part is",
        "i'm going to show you", "i'm gonna show you", "i am going to show you", "i will show you", "i'll show you", "i want to show you", "i'm going to teach you", "i'm going to tell you", "i'm going to share",
        "i'm gonna tell you", "i'm gonna teach you", "i want to talk about", "i wanted to talk about", "today i wanted to talk about", "today i want to talk about", "let's talk about", "we need to talk about", "today i'm going to", "today we're going to", "today i want to", "in this video",
        "i'm going to", "i'm gonna", "i am going to", "we're going to", "we're gonna", "we are going to", "you're going to", "you're gonna", "i want you to", "i'd like to", "i would like to",
        "you need to", "you have to", "you should", "you must", "you want to", "you've got to", "you got to", "you gotta", "you can", "we need to", "we have to", "you'll need to", "you will need to",
        "make sure you", "make sure to", "make sure that you", "make sure", "remember to", "remember that", "remember", "try to", "it's", "it is", "that's", "there's", "there is", "there are", "this is",
        "here are", "here is", "here's", "these are", "they are", "they're", "we're", "i'm", "i was", "we were", "show you",
    ).map { it.split(' ') }.sortedByDescending { it.size }

    private val HINDI = set(
        "ka ki ke ko se mein me main par pe ne hai hain tha thi the ho hota hoti hote hun hoon hu aur ya lekin magar jo jab to toh bhi hi na nahi nahin kya kyun kyu kaise kaisa ye yeh wo woh aap ap apne apna apni mera meri mere tum hum " +
            "is us in un iska iski uska uski kar karo karna karte karta karti kiya raha rahi rahe gaya gayi gaye wala wali wale agar tak liye sath phir ab sab koi kuch",
    )
    private val HINDI_NUMBERS = set("ek teen char chaar panch paanch das bees pachas sau hazar hazaar lakh lac lakhs crore crores arab")
    private val OTHER_LEADS = set("so aur lekin magar to toh dekho dekhiye suno yaar bhai pues entonces bueno y pero mira oye então e mas olha alors et mais bon dan tapi jadi nah allora quindi ma dunque ecco poi beh ciao ragazzi guarda guardate senti")

    private val TURNS = set("but because so when if while until unless then which instead without")
    /** A new thought after an amount: "for six years | and I was miserable". */
    private val THOUGHTS = set("and but so because when while which then if since y e et pero mas mais dan tapi aur lekin ma perché quindi")
    /** Where a long sentence turns from what it's about to what it says. */
    private val BRIDGES = set("is are was were")
    /** Loose ends of the phrase before. */
    private val LOOSE = set("up out off down me him them us own again also yet other")
    private val PERSONS = set("i we you he she they")
    private val ASKING = set("how why what where")
    private val WHEN = set("last next today tonight tomorrow yesterday now")
    private val HINDI_JOINS = set("aur ya lekin ke agar jo jab toh to")
    /** Small words of Spanish, Portuguese, French, Indonesian and Italian. */
    private val FOREIGN = set(
        "el la los las un una unos unas de del al en con por para que y o e mi tu su sus es son como muy lo se te me si já não uma um os as do da dos das em na no com ou meu seu minha sua são mais le les une des du à au aux dans sur avec pour par et mon ton " +
            "son ma ta sa est sont très ce cette ces je il elle nous vous yang dan di ke dari untuk dengan ini itu ada a " +
            "il lo i gli uno del dello della dell dei degli delle al allo alla agli alle dal dalla in nel nello nella nei nelle sul sulla per tra fra ed ma che chi non è c'è sei siamo siete sono ho hai ha abbiamo hanno " +
            "mi ti ci vi ne come più questo questa questi queste quello quella mio mia tuo tua suo sua noi voi lui lei io anche già così se quando perché cosa era ogni solo",
    )
    /** Small words that stay with the amount after them. */
    private val LEAN = set("about around almost nearly over under than in for at with from by only every within after")
    private val LAST_ITEM = set("and or ya aur y e o ou et dan atau ed oppure")
    /** Icons that say too little to stand over a title. */
    private val PLAIN_ICONS = set("baby users smile lightbulb hand-heart")
    private val OPENERS = set("and so just please then or now but go to also don't")
    private val ASK_ENDS = set("and if below to for in down or so then i i'll")
    private val IT_IS = set("it's its they're that's")
    private val UNITS = set("second seconds minute minutes hour hours day days week weeks month months year years times")
    private val STEP_NOUNS = set("step tip mistake myth reason rule hack number sign lesson habit secret trick phase level fact way point idea")
    private val POINTS = STEP_NOUNS + set("one thing")
    private val ORDINALS = mapOf(
        "first" to 1, "firstly" to 1, "second" to 2, "secondly" to 2, "third" to 3, "thirdly" to 3, "fourth" to 4, "fifth" to 5, "sixth" to 6, "seventh" to 7,
        "last" to 0, "lastly" to 0, "finally" to 0,
    )
    /** What may follow "first" when it counts something out, rather than "first time" or "second half". */
    private val ORDINAL_OK = set("you i we is up of make start find get go stop never always don't take write open use try learn know your let")
    private val LIST_NOUNS = set(
        "things ways mistakes tips steps reasons hacks rules tools apps habits secrets signs lessons tricks facts ideas books exercises foods words questions websites skills types myths methods strategies phases levels points principles " +
            "prompts features benefits businesses jobs products recipes places settings shots hooks",
    )
    private val NOT_ITEMS = set(
        "yes no yeah okay ok well right like then today honestly literally basically actually guys everyone hey hi hello look listen first second third finally also again please thanks maybe however man bro oh wow trust believe " +
            "said never not etc stuff things know think want go going come see tell one two three four five",
    )
    private val SPEAKERS = set(
        "mom mum mother dad father boss teacher doctor friend coach wife husband brother sister client manager mentor professor grandfather grandmother grandma grandpa son daughter neighbour neighbor partner customer",
    )
    private val KINDS = mapOf(
        "app" to "smartphone", "book" to "book-open", "tool" to "zap", "website" to "globe", "site" to "globe", "place" to "map-pin", "city" to "map-pin", "town" to "map-pin", "island" to "waves",
        "restaurant" to "utensils", "cafe" to "coffee", "movie" to "film", "film" to "film", "show" to "tv", "game" to "gamepad-2", "course" to "graduation-cap", "company" to "building-2", "startup" to "rocket",
        "product" to "shopping-bag", "brand" to "store", "method" to "lightbulb", "technique" to "lightbulb", "rule" to "lightbulb", "podcast" to "mic", "channel" to "tv", "dish" to "utensils", "exercise" to "dumbbell",
        "feature" to "sparkles", "software" to "laptop", "model" to "cpu", "program" to "laptop",
    )
}
