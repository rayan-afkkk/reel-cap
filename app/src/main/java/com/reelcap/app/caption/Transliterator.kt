package com.reelcap.app.caption

/**
 * Devanagari → Roman (Hinglish / Roman Urdu) transliteration.
 *
 * Whisper writes Hindi/Urdu speech in native script. Hindi and Urdu share almost all spoken
 * vocabulary, and Devanagari spells vowels explicitly, so for Roman captions we decode Urdu
 * speech as Hindi and transliterate it here. Uses schwa deletion and Hinglish spelling
 * conventions ("yaar", "karna", "nahi") rather than strict ISO-15919.
 */
object Transliterator {

    private val consonants = mapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "n",
        'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh", 'ञ' to "n",
        'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n",
        'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n",
        'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m",
        'य' to "y", 'र' to "r", 'ल' to "l", 'व' to "v", 'श' to "sh",
        'ष' to "sh", 'स' to "s", 'ह' to "h",
        '\u0958' to "q", '\u0959' to "kh", '\u095A' to "gh", '\u095B' to "z", '\u095C' to "r", '\u095D' to "rh", '\u095E' to "f", '\u095F' to "y",
    )
    private val nuktaForms = mapOf('क' to "q", 'ख' to "kh", 'ग' to "gh", 'ज' to "z", 'ड' to "r", 'ढ' to "rh", 'फ' to "f")
    private val vowels = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee", 'उ' to "u", 'ऊ' to "oo", 'ऋ' to "ri",
        'ए' to "e", 'ऐ' to "ai", 'ओ' to "o", 'औ' to "au", 'ऑ' to "o", 'ऍ' to "e",
    )
    private val matras = mapOf(
        'ा' to "aa", 'ि' to "i", 'ी' to "ee", 'ु' to "u", 'ू' to "oo", 'ृ' to "ri",
        'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au", 'ॉ' to "o", 'ॅ' to "e",
    )
    private const val VIRAMA = '्'
    private const val NUKTA = '़'
    private const val ANUSVARA = 'ं'
    private const val CHANDRABINDU = 'ँ'
    private const val VISARGA = 'ः'
    private val digits = "०१२३४५६७८९"

    /** Common English loanwords as Whisper spells them in Devanagari. */
    private val loanwords = mapOf(
        "वीडियो" to "video", "विडियो" to "video", "फोन" to "phone", "फ़ोन" to "phone", "लाइक" to "like",
        "शेयर" to "share", "सब्सक्राइब" to "subscribe", "कमेंट" to "comment", "चैनल" to "channel",
        "इंस्टाग्राम" to "Instagram", "यूट्यूब" to "YouTube", "रील" to "reel", "रील्स" to "reels",
        "ओके" to "ok", "ओक" to "ok", "बिज़नेस" to "business", "बिजनेस" to "business", "मार्केटिंग" to "marketing",
        "कंटेंट" to "content", "पोस्ट" to "post", "प्रोडक्ट" to "product", "ऑनलाइन" to "online",
        "सोशल" to "social", "मीडिया" to "media", "टाइम" to "time", "प्लान" to "plan", "टिप्स" to "tips",
        "लाइफ" to "life", "गाइज़" to "guys", "गाइज" to "guys", "हेलो" to "hello", "हाय" to "hi",
        "थैंक्यू" to "thank you", "सॉरी" to "sorry", "प्लीज़" to "please", "प्लीज" to "please",
        "ऐप" to "app", "एआई" to "AI", "मनी" to "money", "फ्री" to "free", "बेस्ट" to "best",
        "सीक्रेट" to "secret", "स्टार्ट" to "start", "स्टॉप" to "stop", "सिंपल" to "simple",
        "एक्चुअली" to "actually", "बेसिकली" to "basically", "लिटरली" to "literally", "वाओ" to "wow",
    )

    /** Hinglish spellings people actually use for very common words. */
    private val conventional = mapOf(
        "yah" to "ye", "vah" to "wo", "vo" to "wo", "nahin" to "nahi", "hain" to "hain", "main" to "main",
        "kyon" to "kyun", "kyonki" to "kyunki", "aur" to "aur", "bhee" to "bhi", "hee" to "hi", "jee" to "ji",
        "too" to "tu", "kee" to "ki", "lie" to "liye", "liye" to "liye", "vaala" to "wala", "vaale" to "wale",
        "vaalee" to "wali", "vaalaa" to "wala", "dekho" to "dekho", "achchha" to "acha", "achchhaa" to "acha",
        "sach" to "sach", "kuchh" to "kuch", "pahle" to "pehle", "pahale" to "pehle", "bahut" to "bohat",
        "kahaan" to "kahan", "yahaan" to "yahan", "vahaan" to "wahan", "jahaan" to "jahan", "aap" to "aap",
    )

    fun hasDevanagari(text: String) = text.any { it in 'ऀ'..'ॿ' }
    fun hasArabicScript(text: String) = text.any { it in '؀'..'ۿ' || it in 'ݐ'..'ݿ' || it in 'ﭐ'..'﻿' }

    fun romanize(text: String): String {
        if (!hasDevanagari(text)) return text
        return text.split(' ').joinToString(" ") { token -> romanizeToken(token) }
    }

    private fun romanizeToken(token: String): String {
        val lead = token.takeWhile { !(it in 'ऀ'..'ॿ') }
        val trail = token.takeLastWhile { !(it in 'ऀ'..'ॿ') && it != NUKTA }
        val core = token.substring(lead.length, (token.length - trail.length).coerceAtLeast(lead.length))
        if (core.isEmpty()) return token
        loanwords[core]?.let { return lead + it + trail }
        return lead + romanizeWord(core).replace('।', '.') + trail
    }

    /** One syllable unit: consonant cluster with its vowel, or a standalone vowel. */
    private data class Unit(var cons: String, var vowel: String?, val inherent: Boolean)

    private fun romanizeWord(word: String): String {
        val units = mutableListOf<Unit>()
        val chars = word.toCharArray()
        var i = 0
        val nasalAfterUnit = mutableMapOf<Int, Boolean>()
        while (i < chars.size) {
            val c = chars[i]
            when {
                c in consonants -> {
                    var cons = consonants.getValue(c)
                    if (i + 1 < chars.size && chars[i + 1] == NUKTA) {
                        cons = nuktaForms[c] ?: cons
                        i++
                    }
                    val next = chars.getOrNull(i + 1)
                    when {
                        next == VIRAMA -> {
                            units += Unit(cons, "", inherent = false); i += 2; continue
                        }
                        next != null && next in matras -> {
                            units += Unit(cons, matras.getValue(next), inherent = false); i += 2; continue
                        }
                        else -> units += Unit(cons, "a", inherent = true)
                    }
                }
                c in vowels -> units += Unit("", vowels.getValue(c), inherent = false)
                c == ANUSVARA || c == CHANDRABINDU -> nasalAfterUnit[units.lastIndex] = true
                c == VISARGA -> units += Unit("h", "", inherent = false)
                c in digits -> units += Unit((c - '०').toString(), "", inherent = false)
                c == NUKTA -> Unit("", "", false)
                else -> units += Unit(c.toString(), "", inherent = false)
            }
            i++
        }
        // Schwa deletion: final inherent 'a' is dropped (except one-syllable words like "na").
        if (units.size > 1 && units.last().inherent) units.last().vowel = ""
        // Medial: V C(a) C V → drop the schwa (karna, samajhna, dekhta).
        for (k in units.size - 2 downTo 1) {
            val u = units[k]
            if (!u.inherent || u.vowel != "a" || nasalAfterUnit[k] == true) continue
            val prev = units[k - 1]
            val next = units[k + 1]
            val prevHasVowel = !prev.vowel.isNullOrEmpty()
            val nextIsCV = next.cons.isNotEmpty() && !next.vowel.isNullOrEmpty()
            if (prevHasVowel && nextIsCV) u.vowel = ""
        }
        val sb = StringBuilder()
        units.forEachIndexed { idx, u ->
            sb.append(u.cons).append(u.vowel ?: "")
            if (nasalAfterUnit[idx] == true) {
                val next = units.getOrNull(idx + 1)?.cons.orEmpty()
                sb.append(if (next.startsWith("p") || next.startsWith("b") || next.startsWith("m")) "m" else "n")
            }
        }
        var out = sb.toString()
        conventional[out]?.let { return it }
        // Hinglish endings: final long vowels are written short.
        out = when {
            out.length > 3 && out.endsWith("aa") -> out.dropLast(1)
            out.length > 3 && out.endsWith("ee") -> out.dropLast(2) + "i"
            out.length > 3 && out.endsWith("oo") -> out.dropLast(2) + "u"
            out.length > 3 && out.endsWith("eein") -> out.dropLast(4) + "in"
            else -> out
        }
        conventional[out]?.let { return it }
        return out
    }
}
