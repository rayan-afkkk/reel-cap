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

    /** A small notification shown around a topic in the Burst design. */
    data class Chip(val text: String, val icon: String, val badge: String? = null)

    private val money = listOf(Chip("Payment received", "wallet", "1"), Chip("Sales up 38%", "trending-up"), Chip("New order", "shopping-bag", "3"), Chip("Invoice paid", "briefcase"))
    private val orders = listOf(Chip("New order", "shopping-bag", "5"), Chip("Out for delivery", "car"), Chip("5-star review", "trophy"), Chip("Payment received", "wallet", "1"))
    private val growth = listOf(Chip("New follower", "users", "12"), Chip("Trending now", "flame"), Chip("99+ likes", "heart"), Chip("Your post is blowing up", "trending-up"))

    /** Related notifications per topic label, for the Burst design. */
    private val chips: Map<String, List<Chip>> = mapOf(
        "Business idea" to listOf(Chip("New order", "shopping-bag", "3"), Chip("Payment received", "wallet", "1"), Chip("Sales up 38%", "trending-up"), Chip("5 new customers", "users")),
        "Side hustle" to listOf(Chip("First sale!", "rocket"), Chip("Payment received", "wallet", "1"), Chip("New client", "users"), Chip("12 new orders", "shopping-bag", "12")),
        "Passive income" to listOf(Chip("Payout sent", "wallet"), Chip("Earned while you slept", "coffee"), Chip("Sales up 22%", "trending-up"), Chip("New subscriber", "users", "4")),
        "Money" to money,
        "Business" to money,
        "Small business" to orders,
        "Online business" to orders,
        "Shop" to orders,
        "Product" to listOf(Chip("Sold out", "flame"), Chip("Restock alert", "store"), Chip("New order", "shopping-bag", "7"), Chip("5-star review", "trophy")),
        "Startup" to listOf(Chip("Launch day", "rocket"), Chip("100 sign-ups", "users"), Chip("Investor replied", "briefcase", "1"), Chip("Demo booked", "calendar")),
        "Customers" to listOf(Chip("New review", "trophy", "5"), Chip("Repeat customer", "heart"), Chip("New message", "smartphone", "2"), Chip("New order", "shopping-bag", "1")),
        "Social media" to growth,
        "Content" to growth,
        "Viral" to growth,
        "Real estate" to listOf(Chip("Offer accepted", "house"), Chip("Viewing booked", "calendar"), Chip("Rent received", "wallet", "1"), Chip("New lead", "users")),
        "Big mistake" to listOf(Chip("Payment failed", "triangle-alert", "1"), Chip("Low balance", "wallet"), Chip("Missed deadline", "clock"), Chip("Refund request", "shopping-bag", "2")),
        "Mistake" to listOf(Chip("Payment failed", "triangle-alert", "1"), Chip("Low balance", "wallet"), Chip("Missed deadline", "clock"), Chip("Refund request", "shopping-bag", "2")),
        "Team" to listOf(Chip("New hire", "users"), Chip("Meeting at 3pm", "calendar"), Chip("Task done", "target"), Chip("New message", "smartphone", "4")),
        "Goal" to listOf(Chip("Goal reached", "target"), Chip("7-day streak", "flame"), Chip("Milestone unlocked", "trophy"), Chip("Progress 80%", "trending-up")),
        "Success" to listOf(Chip("Goal reached", "target"), Chip("Milestone unlocked", "trophy"), Chip("Sales up 38%", "trending-up"), Chip("New follower", "users", "9")),
        "Growth" to listOf(Chip("Sales up 38%", "trending-up"), Chip("New follower", "users", "24"), Chip("New order", "shopping-bag", "6"), Chip("Milestone unlocked", "trophy")),
        "Phone" to listOf(Chip("New message", "smartphone", "3"), Chip("Missed call", "smartphone", "1"), Chip("Low battery", "triangle-alert"), Chip("Reminder", "calendar")),
        "Time" to listOf(Chip("Reminder", "calendar"), Chip("Meeting in 5 min", "clock"), Chip("Deadline today", "triangle-alert"), Chip("Task done", "target")),
        "Plan" to listOf(Chip("Reminder", "calendar"), Chip("Meeting in 5 min", "clock"), Chip("Task done", "target"), Chip("Deadline today", "triangle-alert")),
        "Travel" to listOf(Chip("Boarding now", "plane"), Chip("Gate changed", "triangle-alert"), Chip("Hotel confirmed", "house"), Chip("Trip in 3 days", "calendar")),
        "Gym" to listOf(Chip("Workout done", "dumbbell"), Chip("7-day streak", "flame"), Chip("New record", "trophy"), Chip("Rest day tomorrow", "calendar")),
    )

    /** Related notifications for a topic; empty when there are none, so Burst falls back to the single pill. */
    fun related(label: String): List<Chip> = chips[label] ?: emptyList()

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

    private const val SHOW_MS = 2000L
    /** The Burst cluster needs longer for its notifications to arrive one by one. */
    private const val BURST_MS = 2800L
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
                    // The first topic that has related notifications gets the Burst cluster; the rest are calm single pills.
                    val burst = out.none { it.design == 1 } && chips.containsKey(topic.label)
                    out += Graphic(
                        id = UUID.randomUUID().toString().take(10),
                        type = GraphicType.TOPIC,
                        atMs = at,
                        durationMs = if (burst) BURST_MS else SHOW_MS,
                        label = topic.label,
                        suffix = topic.icon,
                        design = if (burst) 1 else 0,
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
