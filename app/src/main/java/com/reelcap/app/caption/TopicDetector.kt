package com.reelcap.app.caption

import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.Word
import java.util.UUID

/**
 * Topic pop-ups: when the speaker mentions something (a business idea, money, the gym, travel…),
 * an icon with a short label pops up on that word. English, Roman Urdu and Hinglish.
 * The icon name is kept in [Graphic.suffix] and drawn by [TopicIcons].
 */
object TopicDetector {
    private data class Topic(val label: String, val icon: String)

    /** Two-word phrases win over single words ("business idea" beats "business"). */
    private val phrases: Map<String, Topic> = mapOf(
        "business idea" to Topic("Business idea", "lightbulb"),
        "side hustle" to Topic("Side hustle", "rocket"),
        "passive income" to Topic("Passive income", "wallet"),
        "social media" to Topic("Social media", "smartphone"),
        "small business" to Topic("Small business", "store"),
        "online business" to Topic("Online business", "laptop"),
        "real estate" to Topic("Real estate", "building-2"),
        "pro tip" to Topic("Pro tip", "lightbulb"),
        "big mistake" to Topic("Big mistake", "triangle-alert"),
        "common mistake" to Topic("Common mistake", "triangle-alert"),
        "mental health" to Topic("Mental health", "brain"),
        "time management" to Topic("Time management", "clock"),
        "first job" to Topic("First job", "briefcase"),
    )

    private val singles: Map<String, Topic> = buildMap {
        fun add(t: Topic, vararg ws: String) = ws.forEach { this[it] = t }
        add(Topic("Idea", "lightbulb"), "idea", "ideas", "khayal")
        add(Topic("Money", "wallet"), "money", "cash", "paisa", "paise", "paisay", "salary", "income", "kamai", "savings")
        add(Topic("Business", "briefcase"), "business", "karobar", "company", "companies")
        add(Topic("Startup", "rocket"), "startup", "startups", "launch", "launched")
        add(Topic("Customers", "users"), "customer", "customers", "client", "clients", "audience")
        add(Topic("Shop", "store"), "shop", "store", "dukaan", "dukan")
        add(Topic("Product", "shopping-bag"), "product", "products", "brand")
        add(Topic("Phone", "smartphone"), "phone", "mobile", "iphone")
        add(Topic("Laptop", "laptop"), "laptop", "computer")
        add(Topic("Coding", "code"), "coding", "developer", "programming")
        add(Topic("Coffee", "coffee"), "coffee", "chai")
        add(Topic("Food", "utensils"), "food", "khana", "restaurant", "cooking", "recipe")
        add(Topic("Travel", "plane"), "travel", "trip", "flight", "safar", "abroad")
        add(Topic("Car", "car"), "car", "gaari", "gari", "driving")
        add(Topic("Gym", "dumbbell"), "gym", "workout", "fitness", "exercise")
        add(Topic("Health", "leaf"), "health", "healthy", "sehat", "diet")
        add(Topic("Home", "house"), "home", "ghar", "house")
        add(Topic("Family", "heart"), "family", "parents", "ammi", "abbu", "kids", "bachay", "bachche")
        add(Topic("Goal", "target"), "goal", "goals", "target", "maqsad")
        add(Topic("Time", "clock"), "waqt", "hours", "routine", "deadline")
        add(Topic("Plan", "calendar"), "planning", "schedule", "calendar")
        add(Topic("Learning", "book-open"), "learn", "learning", "study", "studying", "book", "books", "parhai")
        add(Topic("Education", "graduation-cap"), "school", "college", "university", "degree")
        add(Topic("Success", "trophy"), "success", "successful", "winning", "kamyabi")
        add(Topic("Growth", "trending-up"), "growth", "grow", "growing")
        add(Topic("Viral", "flame"), "viral", "trending")
        add(Topic("Mistake", "triangle-alert"), "mistake", "mistakes", "problem", "problems", "galti", "warning")
        add(Topic("Secret", "lock"), "secret", "secrets")
        add(Topic("Mindset", "brain"), "mindset", "brain", "overthinking")
        add(Topic("Free", "gift"), "bonus", "gift", "giveaway")
        add(Topic("Office", "building-2"), "office", "building", "property")
        add(Topic("Nature", "mountain"), "nature", "mountain", "mountains", "outdoors")
        add(Topic("Content", "camera"), "content", "camera", "reels", "youtube")
        add(Topic("Team", "users"), "team", "employees", "staff")
    }

    private const val SHOW_MS = 1900L
    private const val SPACING_MS = 4200L
    /** Room kept clear around other graphics so pop-ups never collide with charts or counters. */
    private const val CLEAR_MS = 1800L

    private fun clean(w: String) = w.lowercase().trim { !it.isLetterOrDigit() }

    fun detect(words: List<Word>, taken: List<Graphic> = emptyList(), max: Int = 8): List<Graphic> {
        if (words.isEmpty()) return emptyList()
        val out = mutableListOf<Graphic>()
        val usedLabels = mutableSetOf<String>()
        fun free(at: Long) =
            taken.none { at in (it.atMs - CLEAR_MS) until (it.atMs + it.durationMs + 200) } &&
                out.none { kotlin.math.abs(it.atMs - at) < SPACING_MS }
        var i = 0
        while (i < words.size && out.size < max) {
            val w = clean(words[i].text)
            val pair = if (i + 1 < words.size) "$w ${clean(words[i + 1].text)}" else ""
            val hit = phrases[pair]?.let { it to 2 } ?: singles[w]?.let { it to 1 }
            if (hit != null) {
                val (topic, len) = hit
                val at = (words[i].startMs - 80).coerceAtLeast(0)
                // Each topic once per video keeps it from feeling spammy.
                if (topic.label !in usedLabels && free(at)) {
                    out += Graphic(
                        id = UUID.randomUUID().toString().take(10),
                        type = GraphicType.TOPIC,
                        atMs = at,
                        durationMs = SHOW_MS,
                        label = topic.label,
                        suffix = topic.icon,
                    )
                    usedLabels += topic.label
                }
                i += len
            } else i++
        }
        return out
    }

    /** Label and icon for a word or phrase someone types in, if we know it. */
    fun lookup(text: String): Pair<String, String>? {
        val t = text.trim().lowercase()
        phrases[t]?.let { return it.label to it.icon }
        t.split(Regex("\\s+")).forEach { w -> singles[clean(w)]?.let { return it.label to it.icon } }
        return null
    }
}
