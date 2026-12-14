package com.reelcap.app.analytics

import android.content.Context
import android.os.SystemClock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Frame stats for one screen: how many frames, how many were janky (stutter), the slowest one. */
@Serializable
data class FrameStats(val frames: Long = 0, val janky: Long = 0, val slowestMs: Float = 0f) {
    val jankShare: Float get() = if (frames == 0L) 0f else janky / frames.toFloat()
}

/** How long a task (captioning, export…) took: count, total and the longest run. */
@Serializable
data class Timing(val count: Int = 0, val totalMs: Long = 0, val maxMs: Long = 0) {
    val averageMs: Long get() = if (count == 0) 0 else totalMs / count
}

@Serializable
data class Crash(val atMs: Long, val screen: String, val error: String)

@Serializable
data class UsageData(
    val firstSeenMs: Long = 0,
    val sessions: Int = 0,
    val totalForegroundMs: Long = 0,
    val activeDays: Set<String> = emptySet(),
    /** Time on each screen, in ms. */
    val screenMs: Map<String, Long> = emptyMap(),
    val screenVisits: Map<String, Int> = emptyMap(),
    /** Feature use: "tool_open:Captions" -> times. */
    val events: Map<String, Int> = emptyMap(),
    val frames: Map<String, FrameStats> = emptyMap(),
    val timings: Map<String, Timing> = emptyMap(),
    val crashes: List<Crash> = emptyList(),
)

/**
 * Usage analytics, kept on the phone: time per screen, what gets used, where the app stutters, how long
 * the heavy jobs take, and crashes. Nothing is sent anywhere; the Insights screen shows it.
 */
object Analytics {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val io = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "analytics").apply { isDaemon = true } }
    private val lock = Any()
    private var file: File? = null
    private var data = UsageData()
    private var dirty = false

    @Volatile var currentScreen: String = "Start"
        private set
    private var screenSince = 0L
    private var foreground = false

    fun init(context: Context) {
        val f = File(context.filesDir, "usage.json")
        synchronized(lock) {
            file = f
            data = runCatching { json.decodeFromString(UsageData.serializer(), f.readText()) }.getOrDefault(UsageData())
            if (data.firstSeenMs == 0L) data = data.copy(firstSeenMs = System.currentTimeMillis())
        }
        io.scheduleWithFixedDelay({ flush() }, 15, 15, TimeUnit.SECONDS)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                synchronized(lock) {
                    data = data.copy(crashes = (data.crashes + Crash(System.currentTimeMillis(), currentScreen, "${e.javaClass.simpleName}: ${e.message.orEmpty().take(140)}")).takeLast(30))
                    dirty = true
                }
                writeNow()
            }
            previous?.uncaughtException(t, e)
        }
    }

    /** The app came to the front. */
    fun onForeground() {
        synchronized(lock) {
            if (foreground) return
            foreground = true
            screenSince = SystemClock.elapsedRealtime()
            val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            data = data.copy(sessions = data.sessions + 1, activeDays = (data.activeDays + day).toSortedSet().toList().takeLast(400).toSet())
            dirty = true
        }
    }

    /** The app went to the background: the time on the current screen stops counting. */
    fun onBackground() {
        synchronized(lock) {
            if (!foreground) return
            closeScreen()
            foreground = false
        }
        flush()
    }

    /** A new screen is showing. */
    fun screen(name: String) {
        synchronized(lock) {
            if (name == currentScreen) return
            closeScreen()
            currentScreen = name
            screenSince = SystemClock.elapsedRealtime()
            data = data.copy(screenVisits = data.screenVisits + (name to (data.screenVisits[name] ?: 0) + 1))
            dirty = true
        }
    }

    private fun closeScreen() {
        if (!foreground || screenSince == 0L) return
        val spent = SystemClock.elapsedRealtime() - screenSince
        screenSince = SystemClock.elapsedRealtime()
        if (spent <= 0) return
        data = data.copy(
            screenMs = data.screenMs + (currentScreen to (data.screenMs[currentScreen] ?: 0) + spent),
            totalForegroundMs = data.totalForegroundMs + spent,
        )
        dirty = true
    }

    /** Something was used: a tool opened, a feature switched on, an export started. */
    fun event(name: String, detail: String? = null) {
        synchronized(lock) {
            val key = if (detail.isNullOrBlank()) name else "$name:$detail"
            data = data.copy(events = data.events + (key to (data.events[key] ?: 0) + 1))
            dirty = true
        }
    }

    /** How long a heavy task took. */
    fun timing(name: String, ms: Long) {
        synchronized(lock) {
            val t = data.timings[name] ?: Timing()
            data = data.copy(timings = data.timings + (name to Timing(t.count + 1, t.totalMs + ms, maxOf(t.maxMs, ms))))
            dirty = true
        }
    }

    /** One rendered frame on the current screen (from the frame monitor). */
    fun frame(durationMs: Float, janky: Boolean) {
        synchronized(lock) {
            // Called every frame: count in place, folded into [data] when saved or read.
            val acc = frameAcc.getOrPut(currentScreen) { FloatArray(3) }
            acc[0] += 1f
            if (janky) acc[1] += 1f
            if (durationMs > acc[2]) acc[2] = durationMs
        }
    }

    private val frameAcc = HashMap<String, FloatArray>()

    private fun foldFrames() {
        if (frameAcc.isEmpty()) return
        val merged = data.frames.toMutableMap()
        for ((screen, acc) in frameAcc) {
            val s = merged[screen] ?: FrameStats()
            merged[screen] = FrameStats(s.frames + acc[0].toLong(), s.janky + acc[1].toLong(), maxOf(s.slowestMs, acc[2]))
        }
        frameAcc.clear()
        data = data.copy(frames = merged)
        dirty = true
    }

    /** A copy of everything so far, with the current screen's time counted up to now. */
    fun snapshot(): UsageData = synchronized(lock) {
        closeScreen()
        foldFrames()
        data
    }

    fun reset() {
        synchronized(lock) {
            data = UsageData(firstSeenMs = System.currentTimeMillis())
            frameAcc.clear()
            screenSince = SystemClock.elapsedRealtime()
            dirty = true
        }
        flush()
    }

    private fun flush() = io.execute { writeNow() }

    private fun writeNow() {
        val (f, text) = synchronized(lock) {
            foldFrames()
            if (!dirty) return
            dirty = false
            file to json.encodeToString(UsageData.serializer(), data)
        }
        f ?: return
        runCatching {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(text)
            tmp.renameTo(f)
        }
    }
}
