package com.reelcap.app.update

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.reelcap.app.BuildConfig
import com.reelcap.app.data.CaptionStyle
import com.reelcap.app.data.CaptionTemplate
import com.reelcap.app.data.TemplateCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Over-the-air updates for everything that is data, not code: switches for features, tuning numbers,
 * extra caption templates, a message on Home, and which app versions must or should update.
 * Read from one small JSON file in the app's public GitHub repo (ota/live.json), cached on the phone,
 * checked when the app comes to the front (at most every few hours). Anything missing or out of range
 * falls back to the built-in value, so a bad file can never break the app.
 */
@Serializable
data class LiveConfig(
    val schema: Int = 1,
    /** Builds below this must update before using the app. */
    val minVersionCode: Int = 0,
    val flags: Flags = Flags(),
    val tuning: Tuning = Tuning(),
    val templates: List<LiveTemplate> = emptyList(),
    /** Pop-up designs beyond the built-in ones. */
    val popups: List<com.reelcap.app.data.PopupDesign> = emptyList(),
    val announcement: Announcement? = null,
    val ui: Ui = Ui(),
    val analytics: AnalyticsKey = AnalyticsKey(),
    val freeAccess: FreeAccess = FreeAccess(),
    /** SHA-256 of the code Google's reviewers type to see the paid features. Empty: no code works. */
    val reviewCode: String = "",
    val ai: Ai = Ai(),
    val free: Free = Free(),
    val limits: Limits = Limits(),
    val links: Links = Links(),
    val onboarding: Onboarding = Onboarding(),
    val newVideo: NewVideo = NewVideo(),
    val rating: Rating = Rating(),
    /** Replaces the privacy policy and terms in the app. Null keeps the built-in text. */
    val legal: Legal? = null,
    /** SHA-256 of the certificates a real Edio is signed with. Empty skips that check (see AppGuard). */
    val signers: List<String> = emptyList(),
) {
    /** How long a video may be, and how big an export. */
    @Serializable
    data class Limits(val maxVideoMinutes: Int = 15, val export4k: Boolean = true, val export60: Boolean = true) {
        val maxVideoMs: Long get() = maxVideoMinutes.coerceIn(1, 30) * 60_000L
    }

    /** Addresses the app uses. Null keeps the built-in one, so a moved file never needs a new version. */
    @Serializable
    data class Links(
        val supportEmail: String? = null,
        /** The voice files Remove music downloads once (a .tar.bz2 with the same two files inside). */
        val voiceSetup: String? = null,
        /** Folder the caption engine files are downloaded from; the file name is added to it. */
        val captionSetup: String? = null,
        /** The file that finds the person when the background is changed, downloaded once. */
        val personSetup: String? = null,
    ) {
        val email: String get() = supportEmail?.trim()?.takeIf { EMAIL.matches(it) } ?: com.reelcap.app.data.BillingConfig.SUPPORT_EMAIL
        val safeVoiceSetup: String? get() = https(voiceSetup)
        val safeCaptionSetup: String? get() = https(captionSetup)?.trimEnd('/')
        val safePersonSetup: String? get() = https(personSetup)
    }

    /** The first-run screens: ones to leave out by name, and whether the plans come up at the end. */
    @Serializable
    data class Onboarding(val skip: List<String> = emptyList(), val showPlans: Boolean = true) {
        fun shows(step: String): Boolean = skip.none { it.trim().equals(step, true) }
    }

    /** What a new video starts with. Null leaves it to the person's own settings (or the built-in choice). */
    @Serializable
    data class NewVideo(
        val template: String? = null,
        val cutPauses: Boolean? = null,
        val autoZoom: Boolean? = null,
        val popUps: Boolean? = null,
        val titles: Boolean? = null,
    )

    /** When Google Play's rating card is asked for: after [afterReels] finished exports, then not again for [everyDays] days. */
    @Serializable
    data class Rating(val on: Boolean = true, val afterReels: Int = 2, val everyDays: Int = 60) {
        val reels: Int get() = afterReels.coerceIn(1, 100)
        val days: Int get() = everyDays.coerceIn(7, 365)
    }

    @Serializable
    data class Legal(val updated: String = "", val privacy: List<Section> = emptyList(), val terms: List<Section> = emptyList()) {
        @Serializable
        data class Section(val title: String, val body: String)

        /** A half-finished file must not leave people without a policy. */
        fun usable(list: List<Section>): List<Section>? = list.filter { it.title.isNotBlank() && it.body.isNotBlank() }.takeIf { it.size >= 5 }
    }

    /**
     * The chat that edits by request, on the AI plan. [model] is the Gemini model behind [name],
     * reached through [endpoint] (Edio's Vercel site, which holds the key); [on] false hides it
     * everywhere. Limits are per calendar month.
     */
    @Serializable
    data class Ai(
        val on: Boolean = true,
        val name: String = "Edio Spark",
        val model: String = "gemini-3.1-flash-lite",
        val videosPerMonth: Int = 30,
        val promptsPerVideo: Int = 10,
        /** New scenes Spark may draw for one person in a month, on any videos they like. */
        val scenesPerMonth: Int = 60,
        val beta: Boolean = true,
        val endpoint: String = "https://reel-cap-dashboard.vercel.app/api/spark",
        /** How hard the model thinks before answering: off, minimal, low, medium or high. */
        val thinking: String = "high",
        /** Extra rules added to the chat's instructions (up to 12, 240 characters each). */
        val rules: List<String> = DEFAULT_RULES,
        /** Models shown under the live one in the chat's model menu, locked until they ship. */
        val upcoming: List<Upcoming> = DEFAULT_UPCOMING,
    ) {
        /** A model that is on its way: shown locked, with [note] (e.g. "Coming soon" or a date). */
        @Serializable
        data class Upcoming(val name: String, val about: String = "", val note: String = "Coming soon")

        val safeThinking: String get() = thinking.trim().lowercase().takeIf { it in THINKING } ?: "high"
        val safeRules: List<String> get() = rules.map { it.trim().replace('\n', ' ').take(240) }.filter { it.length >= 4 }.take(12)
        val safeUpcoming: List<Upcoming> get() = upcoming.filter { it.name.isNotBlank() }.take(4)
            .map { Upcoming(it.name.trim().take(24), it.about.trim().take(60), it.note.trim().take(24).ifEmpty { "Coming soon" }) }
        val safeEndpoint: String? get() = endpoint.trim().takeIf { it.startsWith("https://") && it.length < 200 }
        val safeName: String get() = name.trim().take(24).ifEmpty { "Edio Spark" }
        val safeModel: String get() = model.trim().takeIf { MODEL.matches(it) } ?: "gemini-3.1-flash-lite"
        val videos: Int get() = videosPerMonth.coerceIn(0, 1000)
        val prompts: Int get() = promptsPerVideo.coerceIn(1, 20)
        val scenes: Int get() = scenesPerMonth.coerceIn(0, 1000)

        companion object {
            private val MODEL = Regex("[a-z0-9][a-z0-9.\\-]{2,60}")
            private val THINKING = setOf("off", "minimal", "low", "medium", "high")
            val DEFAULT_RULES = listOf(
                "Output lines only for the newest request. Everything in Current edit is already done: never output it again, and never mention earlier requests in say.",
            )
            val DEFAULT_UPCOMING = listOf(
                Upcoming("Edio Spark Pro", "Plans the whole edit, scene by scene"),
                Upcoming("Edio Vision", "Sees your video, not just your words"),
                Upcoming("Edio Studio", "Long videos, podcasts and multi-cam"),
            )
        }
    }

    /** The free plan: how many new videos a week someone without Pro can make. */
    @Serializable
    data class Free(val videosPerWeek: Int = 3) {
        val perWeek: Int get() = videosPerWeek.coerceIn(0, 100)
    }

    /**
     * Lets people past the paywall without paying, e.g. testers before Play billing is set up.
     * Only works when switched [on] AND this build is no newer than [maxVersionCode], so a later
     * store build stays locked even if the switch is forgotten. [until] (yyyy-MM-dd) is the last day.
     */
    @Serializable
    data class FreeAccess(
        val on: Boolean = false,
        val maxVersionCode: Int = 0,
        val until: String? = null,
    ) {
        fun activeNow(versionCode: Int, today: String = liveToday()): Boolean {
            if (!on || versionCode > maxVersionCode) return false
            val end = until?.trim()?.takeIf { it.isNotEmpty() } ?: return true
            // A date we can't read ends it, rather than leaving it on.
            return DATE.matches(end) && today <= end
        }
    }

    /** Where anonymous usage goes (PostHog). Empty keeps the key built into the app. */
    @Serializable
    data class AnalyticsKey(val key: String? = null, val host: String? = null)

    /** Look and words of the app, changed over the air. Anything left out keeps the built-in value. */
    @Serializable
    data class Ui(
        /** Brand color as "#RRGGBB", for light and (optionally) dark mode. */
        val accent: String? = null,
        val accentDark: String? = null,
        /** Replacement words for the keys listed in ota/README.md, e.g. "home.title". */
        val text: Map<String, String> = emptyMap(),
        /** Any other words in the app: what it says now → what it should say. See [LiveWords]. */
        val words: Map<String, String> = emptyMap(),
        /** Editor tools, caption templates (by id) and sounds that are taken away for now. */
        val hideTools: List<String> = emptyList(),
        val hideTemplates: List<String> = emptyList(),
        val hideSounds: List<String> = emptyList(),
        /** Editor tools in this order (names like "Captions", "Style"); tools left out follow in their usual order. */
        val toolOrder: List<String> = emptyList(),
        /** Tools shown in the simple editor. Empty keeps the built-in set. */
        val simpleTools: List<String> = emptyList(),
        /** Promo cards on Home. */
        val banners: List<Banner> = emptyList(),
        val paywall: PaywallUi = PaywallUi(),
    ) {
        fun text(key: String): String? = text[key]?.trim()?.takeIf { it.isNotEmpty() }?.take(Live.MAX_TEXT)
    }

    @Serializable
    data class Banner(
        val id: String,
        val title: String,
        val message: String = "",
        /** https image shown on the card's left. */
        val imageUrl: String? = null,
        /** https link opened by the button. */
        val link: String? = null,
        val button: String? = null,
        val from: String? = null,
        val until: String? = null,
        val minVersionCode: Int = 0,
        val maxVersionCode: Int = Int.MAX_VALUE,
    ) {
        fun activeNow(versionCode: Int): Boolean =
            id.isNotBlank() && title.isNotBlank() && Announcement(id, title, from = from, until = until, minVersionCode = minVersionCode, maxVersionCode = maxVersionCode).activeNow(versionCode)
        val safeImage: String? get() = imageUrl?.takeIf { it.startsWith("https://") }
        val safeLink: String? get() = link?.takeIf { it.startsWith("https://") }
    }

    @Serializable
    data class PaywallUi(
        /** Plan picked when the paywall opens: "monthly", "yearly" or "ai". */
        val highlight: String? = null,
        /** Badge on the highlighted plan. Empty string hides it. */
        val badge: String? = null,
        /**
         * "What you get" lines for the Pro plans and for the AI plan (up to 6 each, 60 characters).
         * {free}, {videos}, {prompts}, {scenes} and {name} are filled in. Null keeps the built-in lines.
         */
        val pro: List<String>? = null,
        val ai: List<String>? = null,
        /** Plans shown, in this order. Empty shows all of them in the usual order. */
        val plans: List<String> = emptyList(),
        /** Seconds before the close button appears on the plans after onboarding (0 to 10). */
        val closeSeconds: Int = 5,
        /** https picture on the paywall instead of the built-in one. */
        val imageUrl: String? = null,
    ) {
        val closeMs: Long get() = closeSeconds.coerceIn(0, 10) * 1000L
        val safeImage: String? get() = imageUrl?.trim()?.takeIf { it.startsWith("https://") && it.length < 300 }

        /** [items] with only the plans listed in [plans], in that order; all of them if none of the names match. */
        fun <T> arrange(items: List<T>, name: (T) -> String): List<T> {
            if (plans.isEmpty()) return items
            return plans.mapNotNull { p -> items.firstOrNull { name(it).equals(p.trim(), true) } }.distinct().ifEmpty { items }
        }
    }

    @Serializable
    data class Flags(
        val musicRemoval: Boolean = true,
        val cameraFollow: Boolean = true,
        val brollIdeas: Boolean = true,
        val keepOffFace: Boolean = true,
        /** Off stops new videos getting full-screen scenes by themselves; they can still be added by hand. */
        val scenes: Boolean = true,
        /** Off gives new videos pop-ups instead of titles above the speaker; titles already in a video stay. */
        val titles: Boolean = true,
        /** Off stops Spark drawing new full-screen scenes from scratch; ones already in a video stay. */
        val drawnScenes: Boolean = true,
        /** Off lets the editor play the video itself instead of a light copy (see [com.reelcap.app.render.PreviewCopy]). */
        val smoothPreview: Boolean = true,
        val updatePrompts: Boolean = true,
        /** Off stops sending anonymous usage to the dashboard (events wait on the phone). */
        val cloudAnalytics: Boolean = true,
        /** Off cuts the parts without talking out of every video, also out of a game or a match (see [com.reelcap.app.audio.ActionCheck]). */
        val keepAction: Boolean = true,
        /** Off lets copies of the app that were changed and re-signed run (see [com.reelcap.app.guard.AppGuard]). */
        val guard: Boolean = true,
    )

    @Serializable
    data class Tuning(
        /** Music check: a second counts as music at this score (0.15..0.8). */
        val musicThreshold: Float = 0.3f,
        /** ... and music must be in this share of the video (0.01..0.5). */
        val musicMinShare: Float = 0.03f,
        /** How often the app looks for a newer version, in hours (1..72). */
        val updateCheckHours: Int = 6,
        /** Cut silences: the shortest pause that goes, and how much quiet stays after a word and before the next, in ms. */
        val cutPausesFrom: Int = 300,
        val keepAfterWord: Int = 110,
        val keepBeforeWord: Int = 70,
        /**
         * When the parts without talking stay in by themselves: the cuts would leave less than this share of the video
         * (0..1), and there is something to hear in this share of it (0.01..1).
         */
        val keepActionUnder: Float = 0.75f,
        val keepActionSound: Float = 0.08f,
    ) {
        val safeKeepActionUnder get() = keepActionUnder.coerceIn(0f, 1f)
        val safeKeepActionSound get() = keepActionSound.coerceIn(0.01f, 1f)
        val safeCutPausesFrom get() = cutPausesFrom.coerceIn(200, 2000)
        val safeKeepAfterWord get() = keepAfterWord.coerceIn(40, 400)
        val safeKeepBeforeWord get() = keepBeforeWord.coerceIn(30, 400)
        val safeMusicThreshold get() = musicThreshold.coerceIn(0.15f, 0.8f)
        val safeMusicMinShare get() = musicMinShare.coerceIn(0.01f, 0.5f)
        val safeUpdateCheckHours get() = updateCheckHours.coerceIn(1, 72)
    }

    /** A caption template shipped over the air. */
    @Serializable
    data class LiveTemplate(
        val id: String,
        val name: String,
        val category: String = "VIRAL",
        val style: CaptionStyle,
        val sample: String = "Your captions look like this",
        val description: String = "",
    ) {
        fun toTemplate(): CaptionTemplate? {
            if (id.isBlank() || name.isBlank()) return null
            val cat = TemplateCategory.entries.firstOrNull { it.name.equals(category, true) } ?: TemplateCategory.VIRAL
            return CaptionTemplate("live_$id", name.take(24), cat, style.copy(templateId = "live_$id", place = null), sample.take(40), description.take(80))
        }
    }

    /** A message on Home. Shown until dismissed, between the dates if given (yyyy-MM-dd). */
    @Serializable
    data class Announcement(
        val id: String,
        val title: String,
        val message: String = "",
        val from: String? = null,
        val until: String? = null,
        /** Only for builds in this range. */
        val minVersionCode: Int = 0,
        val maxVersionCode: Int = Int.MAX_VALUE,
    ) {
        fun activeNow(versionCode: Int): Boolean {
            if (versionCode !in minVersionCode..maxVersionCode) return false
            val today = liveToday()
            return (from == null || today >= from) && (until == null || today <= until)
        }
    }
}

private val EMAIL = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")
private fun https(url: String?): String? = url?.trim()?.takeIf { it.startsWith("https://") && it.length in 12..300 }
private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")
internal fun liveToday(): String = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

object Live {
    /**
     * Where the live file is read from, in order: Edio's own site first (a copy made on every
     * deploy, so it keeps working if the GitHub repo goes private), then GitHub directly.
     */
    val URLS = listOf(
        "https://reel-cap-dashboard.vercel.app/live.json",
        "https://raw.githubusercontent.com/rayan-afkkk/reel-cap/HEAD/ota/live.json",
    )
    private const val TAG = "EdioLive"

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }
    private val _config = MutableStateFlow(LiveConfig())
    val config: StateFlow<LiveConfig> = _config.asStateFlow()
    val current: LiveConfig get() = _config.value

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.reelcap.app.analytics.Analytics.coroutineErrors)
    private lateinit var cache: File
    private var lastFetch = 0L

    /** Loads the cached copy straight away; [refresh] fetches a new one. */
    fun init(context: Context) {
        cache = File(context.filesDir, "live.json")
        runCatching { if (cache.exists()) apply(parse(cache.readText())) }
            .onFailure { Log.w(TAG, "Cached live config unreadable", it) }
    }

    /** Fetches the live file if the last try was long enough ago (or [force]). Never throws. */
    fun refresh(force: Boolean = false) {
        if (!::cache.isInitialized) return
        val now = SystemClock.elapsedRealtime()
        if (!force && lastFetch != 0L && now - lastFetch < 30 * 60_000L) return
        lastFetch = now
        scope.launch {
            for (url in URLS) {
                val ok = runCatching {
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10_000
                        readTimeout = 10_000
                        setRequestProperty("Cache-Control", "no-cache")
                    }
                    try {
                        if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
                        val text = conn.inputStream.bufferedReader().use { it.readText() }
                        if (text.length > 256_000) error("Live config too big")
                        val parsed = parse(text)
                        if (!overridden) {
                            apply(parsed)
                            cache.writeText(text)
                        }
                        Log.i(TAG, "Live config from $url: min=${parsed.minVersionCode} templates=${parsed.templates.size}")
                    } finally {
                        conn.disconnect()
                    }
                }.onFailure { Log.w(TAG, "Live config not read from $url: ${it.message}") }.isSuccess
                if (ok) break
            }
        }
    }

    private fun parse(text: String): LiveConfig = json.decodeFromString(LiveConfig.serializer(), text)

    private fun apply(c: LiveConfig) {
        if (c.schema > SUPPORTED_SCHEMA) return // A newer format than this build understands: keep what we have.
        _config.value = c
        LiveWords.set(c.ui.words)
        com.reelcap.app.data.PopupDesigns.setLive(c.popups.mapNotNull { d -> runCatching { d.safe(BuildConfig.VERSION_CODE) }.getOrNull() }.take(40))
        com.reelcap.app.data.Templates.setLive(c.templates.mapNotNull { runCatching { it.toTemplate() }.getOrNull() }, c.ui.hideTemplates.map { it.trim().lowercase() }.toSet())
    }

    /** For tests and screenshot runs. */
    fun override(c: LiveConfig) { overridden = true; apply(c) }
    @Volatile private var overridden = false

    val versionCode: Int get() = BuildConfig.VERSION_CODE
    const val SUPPORTED_SCHEMA = 1
    const val MAX_TEXT = 140

    /** Parses "#RRGGBB" (or "RRGGBB") into an ARGB int, or null when it isn't one. */
    fun parseColor(hex: String?): Int? {
        val h = hex?.trim()?.removePrefix("#") ?: return null
        if (h.length != 6 || !h.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
        return (0xFF000000 or h.toLong(16)).toInt()
    }
}
