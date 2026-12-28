package com.reelcap.app.caption

import java.io.Reader

/**
 * Urdu speech, written by the caption engine in Urdu letters, in the English letters people type it with: "main theek hoon".
 * Urdu leaves most of its vowels out, so the spelling of about 16,000 words is looked up; the rest is spelled letter by
 * letter, each the way it is usually written between its neighbours.
 *
 * The file has a line for each word, an empty line, then the rules for letters (key, tab, spelling).
 */
class UrduRoman(source: Reader) {
    private val words = HashMap<String, String>(24_000)
    private val rules = HashMap<String, String>(8_000)

    init {
        var into = words
        source.buffered().forEachLine { line ->
            if (line.isEmpty()) into = rules
            else line.indexOf('\t').let { t -> if (t > 0) into[line.substring(0, t)] = line.substring(t + 1) }
        }
    }

    /** One word as said, with what is written around it. */
    private class Part(val before: String, val core: String, val after: String)

    /** [text] is the words of a video in order, each with its commas and dots. The answer has one for each. */
    fun write(text: List<String>): List<String> {
        val parts = text.map { split(tidy(it)) }
        val cores = parts.map { it.core }
        var opens = true
        var begins = 0
        return parts.mapIndexed { i, p ->
            if (opens) begins = i
            var word = when {
                p.core.isEmpty() -> ""
                !p.core.any(::isUrdu) -> p.core
                else -> inContext(cores, i, begins) ?: spell(p.core)
            }
            // A new sentence begins with a capital, like the English captions.
            if (opens && word.isNotEmpty()) word = word.replaceFirstChar { it.uppercaseChar() }
            if (p.core.isNotEmpty()) opens = false
            if (p.after.any { it in ".?!" }) opens = true
            p.before + word + p.after
        }
    }

    /** Words that are written alike in Urdu but not in English letters. The sentence of word [i] begins at [from]. */
    private fun inContext(w: List<String>, i: Int, from: Int): String? {
        val opens = i == from
        val last = w.getOrNull(i - 1).orEmpty().takeIf { !opens }.orEmpty()
        val next = w.getOrNull(i + 1).orEmpty()
        return when (w[i]) {
            // "I", or "in".
            "میں" -> {
                val me = opens || next == "نے" || last in BEFORE_I ||
                    next in AFTER_I && (i + 1..minOf(i + 10, w.lastIndex)).any { w[it] in FIRST_PERSON }
                if (me) "main" else "mein"
            }
            // "Did", or "what".
            "کیا" -> {
                val did = next in AFTER_DID || last == "نہیں" ||
                    last == "نے" && (next == "ہے" || next == "تھا") ||
                    last !in ASKING && next !in ASKED && (maxOf(from, i - 10) until i).any { w[it] == "نے" }
                if (did) "kiya" else "kya"
            }
            // "He", mostly, where someone did something; "this" anywhere else.
            "اس" -> if (next == "نے") "us" else null
            "اے" -> if (next == "آئی") "A" else null
            "آئی" -> if (last == "اے") "I" else null
            else -> null
        }
    }

    /** [core] may have more than one word in it ("آن-لائن"), or digits and English in between. */
    private fun spell(core: String): String {
        words[core]?.let { return it }
        val out = StringBuilder()
        var i = 0
        while (i < core.length) {
            val urdu = isUrdu(core[i])
            var j = i
            while (j < core.length && isUrdu(core[j]) == urdu) j++
            val piece = core.substring(i, j)
            out.append(if (urdu) words[piece] ?: byLetters(piece) else piece)
            i = j
        }
        return out.toString()
    }

    private fun byLetters(word: String): String {
        val out = StringBuilder()
        for (i in word.indices) {
            val c = word[i].toString()
            val a = word.getOrNull(i - 1) ?: '^'
            val aa = word.getOrNull(i - 2) ?: '^'
            val b = word.getOrNull(i + 1) ?: '$'
            val bb = word.getOrNull(i + 2) ?: '$'
            // The more of its neighbours a rule knows, the better it is.
            out.append(rules["$aa$a$c$b$bb"] ?: rules["$a$c$b$bb"] ?: rules["$a$c$b"] ?: rules["$c|$b"] ?: rules[c] ?: "")
        }
        return sayable(out.toString().replace(LONG_RUN, "$1$1"))
    }

    /** Puts an "a" where letters stand together that nobody can say in one breath: "mslha" becomes "maslha". */
    private fun sayable(word: String): String {
        val u = SOUND.findAll(word).map { it.value }.toList()
        fun vowel(s: String) = s[0] in VOWELS
        val out = mutableListOf<String>()
        u.forEachIndexed { i, x ->
            out += x
            val next = u.getOrNull(i + 1) ?: return@forEachIndexed
            if (vowel(x) || vowel(next) || x == next) return@forEachIndexed
            val third = i > 0 && !vowel(u[i - 1]) && !vowel(out[out.size - 2])
            if (i == 0 && (x + next !in OPENINGS || u.size == 2) || third) out += "a"
        }
        return out.joinToString("")
    }

    companion object {
        private val LONG_RUN = Regex("(.)\\1\\1+")
        private val SOUND = Regex("kh|gh|ch|sh|th|ph|bh|dh|jh|rh|zh|[bcdfghjklmnpqrstvwxyz]|[aeiou]+")
        private const val VOWELS = "aeiou"
        private val OPENINGS = setOf(
            "st", "sk", "sp", "pr", "br", "kr", "tr", "gr", "fr", "dr", "pl", "bl", "kl", "gl", "fl",
            "sw", "py", "ky", "gy", "ny", "shr", "kw", "my", "by", "sm", "sn",
        )

        private val BEFORE_I = setOf("اور", "کہ", "تو", "لیکن", "مگر", "اگر", "کیونکہ", "جب", "اب", "پھر", "آج", "کل", "جو", "تاکہ", "میں", "دوستو", "دوستوں", "یا")
        private val AFTER_I = setOf("آپ", "آپکو", "تمہیں", "تم", "تجھے", "ہوں", "بھی", "تو", "خود", "یہ", "یہاں", "اپنے", "اپنی", "اپنا", "کبھی", "ہمیشہ", "نہیں", "وہ", "اس", "اسے", "کیا", "بہت", "ایک", "سب", "ہی")
        private val FIRST_PERSON = setOf("ہوں", "گا", "گی", "کروں", "دوں", "چاہتا", "چاہتی")
        private val AFTER_DID = setOf("گیا", "گئی", "گئے", "جاتا", "جاتی", "جاتے", "جائے", "جا", "جائیں")
        private val ASKING = setOf("یہ", "وہ", "تو", "آپ", "تم", "کہ", "نے")
        private val ASKED = setOf("ہوا", "ہو", "کروں", "کریں", "کرو", "کرنا", "کرتے", "کرتا", "کرتی", "چیز", "بات", "کیا")

        private fun isUrdu(c: Char) = c in '\u0620'..'\u06D5' && c !in '\u0660'..'\u066D' && c != '\u06D4'

        /** One way of writing each letter, without the small signs over and under them; its digits and stops as in English. */
        private fun tidy(s: String): String = buildString(s.length) {
            for (c in s) when (c) {
                in '\u0610'..'\u061A', in '\u064B'..'\u065F', '\u0670', '\u0640', in '\u200B'..'\u200F', '\uFEFF' -> Unit
                'ي', 'ى' -> append('ی')
                'ك' -> append('ک')
                'ة', 'ۃ', 'ه' -> append('ہ')
                'أ', 'إ', 'ٱ' -> append('ا')
                'ۂ' -> append('ہ')
                'ۓ' -> append('ے')
                in '٠'..'٩' -> append('0' + (c - '٠'))
                in '۰'..'۹' -> append('0' + (c - '۰'))
                '۔' -> append('.')
                '،', '٬' -> append(',')
                '؛' -> append(';')
                '؟' -> append('?')
                '٪' -> append('%')
                '٫' -> append('.')
                else -> append(c)
            }
        }

        private fun split(s: String): Part {
            val from = s.indexOfFirst { it.isLetterOrDigit() }
            if (from < 0) return Part(s, "", "")
            val to = s.indexOfLast { it.isLetterOrDigit() || it == '%' } + 1
            return Part(s.substring(0, from), s.substring(from, to), s.substring(to))
        }
    }
}
