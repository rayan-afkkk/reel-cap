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
    val announcement: Announcement? = null,
) {
    @Serializable
    data class Flags(
        val smartEdit: Boolean = true,
        val musicRemoval: Boolean = true,
        val cameraFollow: Boolean = true,
        val brollIdeas: Boolean = true,
        val keepOffFace: Boolean = true,
        val updatePrompts: Boolean = true,
    )

    @Serializable
    data class Tuning(
        /** Music check: a second counts as music at this score (0.15..0.8). */
        val musicThreshold: Float = 0.3f,
        /** ... and music must be in this share of the video (0.01..0.5). */
        val musicMinShare: Float = 0.03f,
        /** How often the app looks for a newer version, in hours (1..72). */
        val updateCheckHours: Int = 6,
    ) {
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
            val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            return (from == null || today >= from) && (until == null || today <= until)
        }
    }
}

object Live {
    const val URL_CONFIG = "https://raw.githubusercontent.com/rayan-afkkk/reel-cap/HEAD/ota/live.json"
    private const val TAG = "EdioLive"

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }
    private val _config = MutableStateFlow(LiveConfig())
    val config: StateFlow<LiveConfig> = _config.asStateFlow()
    val current: LiveConfig get() = _config.value

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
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
            runCatching {
                val conn = (URL(URL_CONFIG).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    setRequestProperty("Cache-Control", "no-cache")
                }
                try {
                    if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
                    val text = conn.inputStream.bufferedReader().use { it.readText() }
                    if (text.length > 256_000) error("Live config too big")
                    val parsed = parse(text)
                    if (overridden) return@runCatching
                    apply(parsed)
                    cache.writeText(text)
                    Log.i(TAG, "Live config: min=${parsed.minVersionCode} templates=${parsed.templates.size} flags=${parsed.flags}")
                } finally {
                    conn.disconnect()
                }
            }.onFailure { Log.w(TAG, "Live config not updated: ${it.message}") }
        }
    }

    private fun parse(text: String): LiveConfig = json.decodeFromString(LiveConfig.serializer(), text)

    private fun apply(c: LiveConfig) {
        if (c.schema > SUPPORTED_SCHEMA) return // A newer format than this build understands: keep what we have.
        _config.value = c
        com.reelcap.app.data.Templates.setLive(c.templates.mapNotNull { runCatching { it.toTemplate() }.getOrNull() })
    }

    /** For tests and screenshot runs. */
    fun override(c: LiveConfig) { overridden = true; apply(c) }
    @Volatile private var overridden = false

    val versionCode: Int get() = BuildConfig.VERSION_CODE
    const val SUPPORTED_SCHEMA = 1
}
