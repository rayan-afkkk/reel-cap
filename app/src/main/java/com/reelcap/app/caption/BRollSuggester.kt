package com.reelcap.app.caption

import com.reelcap.app.data.CaptionGroup
import com.reelcap.app.data.TimeMap

/** A moment in the video that would look better with a cutaway, and what to show there. */
data class BRollIdea(val id: String, val atMs: Long, val editedMs: Long, val quote: String, val idea: String, val keyword: String)

/**
 * Finds moments that suit B-roll by reading the transcript: phrases that mention something you
 * can show (money, an office, a product, food, travel…), in English, Roman Urdu or Hinglish.
 * Picks a few, spread out, skipping the opening hook.
 */
object BRollSuggester {
    private const val HOOK_MS = 2000L
    private const val SPACING_MS = 3500L

    private val lexicon: List<Pair<String, List<String>>> = listOf(
        "Money or cash" to listOf("money", "cash", "paisa", "paise", "paisay", "rupees", "rupay", "dollars", "dollar", "salary", "income", "revenue", "profit", "earn", "earning", "earnings", "kamai", "rich", "million", "lakh", "crore"),
        "Your office or team" to listOf("office", "team", "company", "startup", "meeting", "employees", "staff", "boss", "karobar", "business"),
        "Your shop or customers" to listOf("shop", "store", "dukaan", "dukan", "customer", "customers", "client", "clients", "sales", "selling", "sell", "order", "orders"),
        "Your product" to listOf("product", "products", "brand", "packaging", "item", "items", "launch"),
        "Phone or social media" to listOf("phone", "mobile", "instagram", "tiktok", "youtube", "followers", "views", "likes", "reel", "reels", "content", "post", "posting", "viral", "app"),
        "Laptop or your desk" to listOf("laptop", "computer", "coding", "email", "emails", "website", "online", "work", "kaam", "job"),
        "Food or drinks" to listOf("food", "khana", "chai", "coffee", "tea", "restaurant", "cooking", "cook", "eat", "eating", "lunch", "dinner", "breakfast"),
        "Travel or the city" to listOf("travel", "trip", "city", "country", "flight", "airport", "car", "gaari", "gari", "road", "safar", "dubai", "london", "karachi", "lahore", "delhi", "mumbai"),
        "Gym or workout" to listOf("gym", "workout", "fitness", "exercise", "running", "health", "sehat", "diet"),
        "Home or family" to listOf("home", "ghar", "family", "kids", "bachay", "bachche", "parents", "mom", "dad", "ammi", "abbu", "wife", "husband"),
        "Charts or results" to listOf("growth", "grow", "grew", "results", "data", "numbers", "double", "doubled", "increase", "increased", "percent", "graph"),
        "Books or studying" to listOf("book", "books", "study", "studying", "learn", "learning", "school", "college", "university", "course", "class", "exam", "parhai"),
        "A building or factory" to listOf("factory", "building", "warehouse", "construction", "house", "property", "plot"),
        "Nature or outdoors" to listOf("nature", "sea", "beach", "mountain", "mountains", "park", "sunset", "sunrise", "rain"),
        "Morning routine or a clock" to listOf("morning", "subah", "night", "raat", "routine", "hours", "minutes", "time", "waqt"),
    )
    private val index: Map<String, String> = buildMap { lexicon.forEach { (idea, words) -> words.forEach { put(it, idea) } } }

    private fun clean(w: String) = w.lowercase().trim { !it.isLetterOrDigit() }

    fun suggest(groups: List<CaptionGroup>, map: TimeMap, max: Int = 5): List<BRollIdea> {
        data class Cand(val g: CaptionGroup, val edited: Long, val idea: String, val keyword: String, val key: Boolean)
        val end = map.videoEndMs
        val cands = groups.mapNotNull { g ->
            if (!map.isKept(g.startMs, g.endMs)) return@mapNotNull null
            val edited = map.toEdited(g.startMs)
            if (edited < map.leadMs + HOOK_MS || edited > end - 1200) return@mapNotNull null
            val hit = g.words.firstNotNullOfOrNull { w -> index[clean(w.text)]?.let { it to clean(w.text) } }
            if (hit != null) Cand(g, edited, hit.first, hit.second, g.words.any { it.isKey }) else null
        }
        // Prefer variety and key phrases; keep them spaced out.
        val picked = mutableListOf<Cand>()
        val used = mutableSetOf<String>()
        for (pass in 0..1) {
            for (c in cands.sortedByDescending { it.key }) {
                if (picked.size >= max) break
                if (pass == 0 && c.idea in used) continue
                if (picked.any { kotlin.math.abs(it.edited - c.edited) < SPACING_MS }) continue
                picked += c; used += c.idea
            }
        }
        // Too few concrete mentions: fall back to key-word phrases.
        if (picked.size < 2) {
            groups.filter { g -> g.words.any { it.isKey } && map.isKept(g.startMs, g.endMs) }.forEach { g ->
                if (picked.size >= 3) return@forEach
                val e = map.toEdited(g.startMs)
                if (e < HOOK_MS || e > end - 1200 || picked.any { kotlin.math.abs(it.edited - e) < SPACING_MS }) return@forEach
                val kw = g.words.first { it.isKey }.text.let(::clean)
                picked += Cand(g, e, "Something that shows “$kw”", kw, true)
            }
        }
        return picked.sortedBy { it.edited }.map { c ->
            BRollIdea(
                id = c.g.id, atMs = c.g.startMs, editedMs = c.edited,
                quote = c.g.words.joinToString(" ") { it.text }.take(70),
                idea = c.idea, keyword = c.keyword,
            )
        }
    }
}
