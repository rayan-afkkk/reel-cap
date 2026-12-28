package com.reelcap.app.render

import android.content.Context
import android.media.MediaFormat
import androidx.media3.common.Effect
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.MediaExtractorCompat
import com.reelcap.app.analytics.Analytics
import com.reelcap.app.data.Project
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.data.Segment
import com.reelcap.app.di.AppScope
import com.reelcap.app.update.Live
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A light copy of each project's video, for the editor to play: 720p, at most 30 frames a second, with a frame to start
 * from every half second. At every cut and every touch of the timeline the player has to work through the video from the
 * last such frame; in the video itself that can be ten seconds back, in 4K, and there the preview stood still. Exports,
 * saved frames and everything else that is kept use the video itself.
 *
 * The copies live in the cache: the phone may delete them, and then the editor plays the video and a new one is made.
 */
@Singleton
class PreviewCopy @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: ProjectRepository,
    @AppScope private val scope: CoroutineScope,
) {
    private class Making(val name: String, val job: Job)

    private val dir get() = File(context.cacheDir, "preview")
    private val oneAtATime = Mutex()
    private val making = ConcurrentHashMap<String, Making>()
    /** Copies this phone couldn't make, or couldn't play. */
    private val refused = ConcurrentHashMap.newKeySet<String>()
    private val sounds = ConcurrentHashMap<String, LongArray>()

    private val _made = MutableStateFlow(0)
    /** Goes up each time a copy is finished. */
    val made: StateFlow<Int> = _made.asStateFlow()

    @Volatile private var progress = 0f

    /** Named after the video [p] shows now, so a copy of an earlier one (before a clip was added, or with another background) is never played. */
    private fun fileFor(p: Project): File = fileFor(p.id, repo.videoFile(p))

    private fun fileFor(id: String, video: File) = File(dir, "${id}_${video.length()}_${video.lastModified()}.mp4")

    /** What to play or look at: the copy when there is one, or else the video itself. */
    fun best(p: Project): File =
        fileFor(p).takeIf { Live.current.flags.smoothPreview && it.length() > 0 && it.name !in refused } ?: repo.videoFile(p)

    /** The parts [keep] of [file] (from [best]) for the player. In a copy they follow each other without a stop. */
    fun cuts(file: File, keep: List<Segment>): List<Cut> = CutPoints.of(keep, if (isCopy(file)) sound(file) else null)

    /** When each packet of sound in a copy starts, written next to it when it was made. */
    private fun sound(copy: File): LongArray? = sounds[copy.name] ?: try {
        val b = ByteBuffer.wrap(soundFile(copy).readBytes()).asLongBuffer()
        LongArray(b.remaining()).also { b.get(it); sounds[copy.name] = it }
    } catch (_: Exception) {
        null
    }

    private fun soundFile(copy: File) = File(dir, copy.name + SOUND)

    /** Read the way the player reads it: other readers can count the start of the sound differently. */
    private fun listSound(video: File, out: File) {
        val ex = MediaExtractorCompat(context)
        try {
            ex.setDataSource(video.absolutePath)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            val times = ArrayList<Long>()
            if (track != null) {
                ex.selectTrack(track)
                while (true) {
                    val t = ex.sampleTime
                    if (t < 0) break
                    times += t
                    if (!ex.advance()) break
                }
                if (times.isEmpty()) return
            }
            val b = ByteBuffer.allocate(times.size * 8)
            times.sorted().forEach { b.putLong(it) }
            out.writeBytes(b.array())
        } finally {
            ex.release()
        }
    }

    fun isCopy(file: File?): Boolean = file != null && file.parentFile == dir

    /** This copy doesn't play here: from now on it's the video itself. */
    fun refuse(file: File) {
        if (!isCopy(file)) return
        // A copy that is only gone (the cache was cleared) can be made again.
        if (file.exists()) { refused += file.name; Analytics.event("preview_copy_refused") }
        file.delete()
        soundFile(file).delete()
    }

    /** Makes the copy for [p] in the background, unless it is there or on its way. */
    fun start(p: Project) {
        if (!Live.current.flags.smoothPreview || p.durationMs <= 0 || p.displayWidth <= 0 || p.displayHeight <= 0) return
        if (!repo.sourceFile(p.id).exists()) return
        // Kept from here on: by the time the copy is made the project may show another video.
        val video = repo.videoFile(p)
        val file = fileFor(p.id, video)
        if (file.name in refused) return
        if (file.length() > 0) {
            // Opened again: not one of the old ones that get cleared away.
            for (f in listOf(file, soundFile(file))) f.setLastModified(System.currentTimeMillis())
            return
        }
        synchronized(making) {
            val now = making[p.id]
            if (now != null && now.job.isActive) {
                if (now.name == file.name) return
                now.job.cancel()
            }
            making[p.id] = Making(file.name, scope.launch { oneAtATime.withLock { giveWay.run { make(p, video, file) } } })
        }
    }

    private val giveWay = GiveWay()

    /** Runs [work] (an export, joining clips) with the phone's video chip to itself: a copy being made starts over after it. */
    suspend fun <T> pausedFor(work: suspend () -> T): T = giveWay.first(work)

    /** Waits for the copy that is being made for [id], but no longer than [limitMs]: it goes on by itself after that. */
    suspend fun await(id: String, limitMs: Long, onProgress: suspend (Float) -> Unit) {
        withTimeoutOrNull(limitMs) {
            while (making[id]?.job?.isActive == true && giveWay.isFree) {
                onProgress(progress)
                delay(250)
            }
        }
    }

    private suspend fun make(p: Project, video: File, file: File) {
        progress = 0f
        val started = android.os.SystemClock.elapsedRealtime()
        val part = File(dir, file.name + PART)
        try {
            withContext(Dispatchers.IO) { dir.mkdirs(); tidy(p) }
            val bytes = p.durationMs * BITS / 8 / 1000
            if (dir.usableSpace in 1 until bytes * 2 + 300L * 1024 * 1024) return
            encode(p, video, part)
            withContext(Dispatchers.IO) {
                checkLength(part, p.durationMs)
                if (!repo.dir(p.id).exists()) return@withContext
                try {
                    listSound(part, soundFile(file))
                } catch (e: Exception) {
                    // Without the list the player stops for a moment at each cut, as it does with the video itself.
                    android.util.Log.w("EdioPlayer", "No sound list", e)
                }
                if (!part.renameTo(file)) throw java.io.IOException("Couldn't keep the copy")
            }
            val took = android.os.SystemClock.elapsedRealtime() - started
            android.util.Log.i("EdioPlayer", "copy of ${p.durationMs / 1000} s ready in $took ms, ${file.length() / 1024} KB")
            Analytics.timing("Preview copy", took)
            _made.value++
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // The editor plays the video itself, as before.
            android.util.Log.w("EdioPlayer", "No preview copy", e)
            if (!com.reelcap.app.data.UserErrors.isNoSpace(e)) refused += file.name
            Analytics.error(e, "preview copy")
        } finally {
            part.delete()
        }
    }

    /** Drops half-made copies, copies of an older version of [p]'s video (the one as filmed is kept: a background can be taken off again), those of deleted projects, and the oldest ones past [MAX_BYTES]. */
    private fun tidy(p: Project) {
        val id = p.id
        val keep = listOf(fileFor(p), fileFor(id, repo.sourceFile(id))).flatMap { listOf(it.name, it.name + SOUND) }.toSet()
        var total = 0L
        dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }.forEach { f ->
            val owner = f.name.substringBefore('_')
            total += f.length()
            if (f.name.endsWith(PART) || (owner == id && f.name !in keep) || !repo.dir(owner).exists() || total > MAX_BYTES) f.delete()
        }
    }

    private suspend fun encode(p: Project, source: File, out: File) {
        val fps = withContext(Dispatchers.IO) { frameRateOf(source) }
        val scale = minOf(1f, SHORT_SIDE.toFloat() / minOf(p.displayWidth, p.displayHeight))
        val (w, h) = EncoderSize.of(((p.displayWidth * scale).toInt() / 2 * 2).coerceAtLeast(2), ((p.displayHeight * scale).toInt() / 2 * 2).coerceAtLeast(2))
        val video = buildList<Effect> {
            // Drawn right up to the edges: the editor lays it exactly where the video would be.
            add(Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_STRETCH_TO_FIT))
            if (fps > FPS + 10) add(FrameDropEffect.createSimpleFrameDropEffect(fps, FPS))
        }
        rewriteVideo(context, source, out, video, (BITS * w * h / (SHORT_SIDE * SHORT_SIDE * 16L / 9)).toInt().coerceIn(1_500_000, BITS.toInt()), KEY_FRAME_EVERY_S) { progress = it }
    }

    private companion object {
        const val PART = ".part"
        const val SOUND = ".sound"
        const val SHORT_SIDE = 720
        const val FPS = 30f
        const val KEY_FRAME_EVERY_S = 0.5f
        /** Bits a second at 720 x 1280. */
        const val BITS = 6_000_000L
        const val MAX_BYTES = 600L * 1024 * 1024
    }
}
