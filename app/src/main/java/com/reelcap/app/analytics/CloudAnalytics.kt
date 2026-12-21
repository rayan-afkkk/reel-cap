package com.reelcap.app.analytics

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import com.reelcap.app.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Anonymous usage events sent to PostHog, so the app's owner can see what people use and where it
 * struggles. No account, no name, no video or sound: a random install id, the event and a few details
 * (screen, tool, how long, phone model, app version). Nothing is sent until the person allows it in the
 * consent pop-up; events from before they answer wait on the phone and are dropped if they say no.
 * They can change their answer in Settings.
 *
 * Events wait in a small file and go out in batches. The PostHog key comes from the build
 * (POSTHOG_KEY) or from the live config (`analytics.key`), so it can be added over the air.
 */
object CloudAnalytics {
    private const val MAX_QUEUE = 500
    private const val BATCH = 100

    private val json = Json { ignoreUnknownKeys = true }
    private val io = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "cloud-analytics").apply { isDaemon = true } }
    private val lock = Any()
    private val queue = ArrayList<JsonObject>()
    private var file: File? = null
    private var prefs: SharedPreferences? = null
    private var installId = ""
    private var sessionId = UUID.randomUUID().toString()
    private var base: Map<String, JsonElement> = emptyMap()

    private val _enabled = MutableStateFlow(false)
    /** The person's choice: share anonymous usage or not. Off until they allow it. */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _asked = MutableStateFlow(true)
    /** Whether the person has answered the consent pop-up (or set the switch in Settings). */
    val asked: StateFlow<Boolean> = _asked.asStateFlow()

    fun init(context: Context) {
        val p = context.getSharedPreferences("cloud_analytics", Context.MODE_PRIVATE)
        prefs = p
        _asked.value = p.getBoolean("usage_asked", false)
        _enabled.value = _asked.value && p.getBoolean("share_usage", false)
        installId = p.getString("install_id", null) ?: UUID.randomUUID().toString().also { p.edit().putString("install_id", it).apply() }
        base = mapOf(
            "app_version" to JsonPrimitive(BuildConfig.VERSION_NAME),
            "version_code" to JsonPrimitive(BuildConfig.VERSION_CODE),
            "build" to JsonPrimitive(BuildConfig.BUILD_TYPE),
            "\$os" to JsonPrimitive("Android"),
            "\$os_version" to JsonPrimitive(Build.VERSION.RELEASE),
            "\$device_manufacturer" to JsonPrimitive(Build.MANUFACTURER),
            "\$device_model" to JsonPrimitive(Build.MODEL),
            "\$locale" to JsonPrimitive(Locale.getDefault().toLanguageTag()),
            "\$lib" to JsonPrimitive("edio-android"),
            // Events only: no person profiles, nothing tied to who someone is.
            "\$process_person_profile" to JsonPrimitive(false),
        )
        val f = File(context.filesDir, "cloud_events.jsonl")
        synchronized(lock) {
            file = f
            runCatching {
                if (f.exists()) f.readLines().takeLast(MAX_QUEUE).forEach { line ->
                    runCatching { queue += json.parseToJsonElement(line).jsonObject }
                }
            }
        }
        io.scheduleWithFixedDelay({ send() }, 20, 60, TimeUnit.SECONDS)
    }

    fun setEnabled(on: Boolean) {
        _enabled.value = on
        _asked.value = true
        prefs?.edit()?.putBoolean("share_usage", on)?.putBoolean("usage_asked", true)?.apply()
        if (!on) synchronized(lock) { queue.clear(); file?.delete() }
    }

    /** Back to "not asked yet" (debug runs only). */
    fun resetConsent() {
        _asked.value = false
        _enabled.value = false
        prefs?.edit()?.putBoolean("usage_asked", false)?.putBoolean("share_usage", false)?.apply()
    }

    /** A new visit to the app: events after this share a session id. */
    fun newSession() { sessionId = UUID.randomUUID().toString() }

    fun capture(event: String, props: Map<String, Any?> = emptyMap()) {
        // Before the person answers, events wait on the phone; after a no, nothing is kept.
        if (BuildConfig.CLOUD_ANALYTICS_OFF || (_asked.value && !_enabled.value)) return
        val e = buildJsonObject {
            put("event", event)
            put("distinct_id", installId)
            put("timestamp", Instant.now().toString())
            put("properties", buildJsonObject {
                base.forEach { (k, v) -> put(k, v) }
                put("\$session_id", sessionId)
                props.forEach { (k, v) -> put(k, v.toJson()) }
            })
        }
        synchronized(lock) {
            queue += e
            while (queue.size > MAX_QUEUE) queue.removeAt(0)
        }
    }

    /** Write the waiting events to disk now (the app is closing or crashing). */
    fun persistNow() = synchronized(lock) { writeQueue() }

    /** Send waiting events in the background. */
    fun flush() = io.execute { send() }

    private fun Any?.toJson(): JsonElement = when (this) {
        null -> JsonNull
        is Number -> JsonPrimitive(this)
        is Boolean -> JsonPrimitive(this)
        else -> JsonPrimitive(toString().take(200))
    }

    private fun key(): String =
        com.reelcap.app.update.Live.config.value.analytics.key?.trim()?.takeIf { it.isNotEmpty() } ?: BuildConfig.POSTHOG_KEY

    private fun host(): String =
        (com.reelcap.app.update.Live.config.value.analytics.host?.trim()?.takeIf { it.startsWith("https://") } ?: BuildConfig.POSTHOG_HOST).trimEnd('/')

    private fun send() {
        if (!_enabled.value || BuildConfig.CLOUD_ANALYTICS_OFF || !com.reelcap.app.update.Live.config.value.flags.cloudAnalytics) {
            persistNow(); return
        }
        val key = key()
        if (key.isEmpty()) { persistNow(); return }
        while (true) {
            val batch = synchronized(lock) { queue.take(BATCH) }
            if (batch.isEmpty()) break
            val body = buildJsonObject {
                put("api_key", key)
                put("batch", kotlinx.serialization.json.JsonArray(batch))
            }.toString()
            if (!post("${host()}/batch/", body)) break
            synchronized(lock) { repeat(batch.size.coerceAtMost(queue.size)) { queue.removeAt(0) } }
        }
        persistNow()
    }

    private fun post(url: String, body: String): Boolean = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toByteArray()) }
        val code = c.responseCode
        c.disconnect()
        code in 200..299
    }.getOrDefault(false)

    private fun writeQueue() {
        val f = file ?: return
        runCatching {
            if (queue.isEmpty()) { f.delete(); return }
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(queue.joinToString("\n") { it.toString() })
            tmp.renameTo(f)
        }
    }
}
