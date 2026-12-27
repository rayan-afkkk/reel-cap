package com.reelcap.app.render

import android.content.Context
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.MediaExtractorCompat
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.reelcap.app.analytics.Analytics
import com.reelcap.app.data.Project
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.data.Segment
import com.reelcap.app.di.AppScope
import com.reelcap.app.update.Live
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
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

    /** Named after the video as it is now, so a copy of an earlier one (before a clip was added) is never played. */
    private fun fileFor(id: String): File {
        val source = repo.sourceFile(id)
        return File(dir, "${id}_${source.length()}_${source.lastModified()}.mp4")
    }

    /** What to play or look at: the copy when there is one, or else the video itself. */
    fun best(id: String): File =
        fileFor(id).takeIf { Live.current.flags.smoothPreview && it.length() > 0 && it.name !in refused } ?: repo.sourceFile(id)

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
        val file = fileFor(p.id)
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
            making[p.id] = Making(file.name, scope.launch { oneAtATime.withLock { makeWhenFree(p, file) } })
        }
    }

    private val busy = MutableStateFlow(0)

    /** Runs [work] (an export, joining clips) with the phone's video chip to itself: a copy being made starts over after it. */
    suspend fun <T> pausedFor(work: suspend () -> T): T {
        busy.update { it + 1 }
        try {
            return work()
        } finally {
            busy.update { it - 1 }
        }
    }

    private suspend fun makeWhenFree(p: Project, file: File) {
        while (true) {
            busy.first { it == 0 }
            val finished = coroutineScope {
                val work = async { make(p, file); true }
                val watch = launch { busy.first { it > 0 }; work.cancel() }
                try {
                    work.await()
                } catch (e: CancellationException) {
                    currentCoroutineContext().ensureActive() // cancelled from outside, not by [watch]
                    false
                } finally {
                    watch.cancel()
                }
            }
            if (finished) return
        }
    }

    /** Waits for the copy that is being made for [id], but no longer than [limitMs]: it goes on by itself after that. */
    suspend fun await(id: String, limitMs: Long, onProgress: suspend (Float) -> Unit) {
        withTimeoutOrNull(limitMs) {
            while (making[id]?.job?.isActive == true && busy.value == 0) {
                onProgress(progress)
                delay(250)
            }
        }
    }

    private suspend fun make(p: Project, file: File) {
        progress = 0f
        val started = android.os.SystemClock.elapsedRealtime()
        val part = File(dir, file.name + PART)
        try {
            withContext(Dispatchers.IO) { dir.mkdirs(); tidy(p.id) }
            val bytes = p.durationMs * BITS / 8 / 1000
            if (dir.usableSpace in 1 until bytes * 2 + 300L * 1024 * 1024) return
            encode(p, part)
            withContext(Dispatchers.IO) {
                val ms = durationOf(part)
                if (kotlin.math.abs(ms - p.durationMs) > 700 + p.durationMs / 100) throw IllegalStateException("copy is $ms ms, video ${p.durationMs} ms")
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

    /** Drops half-made copies, copies of an older version of [id]'s video, those of deleted projects, and the oldest ones past [MAX_BYTES]. */
    private fun tidy(id: String) {
        val keep = fileFor(id).name.let { setOf(it, it + SOUND) }
        var total = 0L
        dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }.forEach { f ->
            val owner = f.name.substringBefore('_')
            total += f.length()
            if (f.name.endsWith(PART) || (owner == id && f.name !in keep) || !repo.dir(owner).exists() || total > MAX_BYTES) f.delete()
        }
    }

    private suspend fun encode(p: Project, out: File) = withContext(Dispatchers.Main) {
        val source = repo.sourceFile(p.id)
        val fps = withContext(Dispatchers.IO) { frameRateOf(source) }
        val scale = minOf(1f, SHORT_SIDE.toFloat() / minOf(p.displayWidth, p.displayHeight))
        val (w, h) = EncoderSize.of(((p.displayWidth * scale).toInt() / 2 * 2).coerceAtLeast(2), ((p.displayHeight * scale).toInt() / 2 * 2).coerceAtLeast(2))
        val video = buildList<Effect> {
            // Drawn right up to the edges: the editor lays it exactly where the video would be.
            add(Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_STRETCH_TO_FIT))
            if (fps > FPS + 10) add(FrameDropEffect.createSimpleFrameDropEffect(fps, FPS))
        }
        val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(source)))
            .setEffects(androidx.media3.transformer.Effects(emptyList(), video))
            .build()
        val composition = Composition.Builder(EditedMediaItemSequence(listOf(item)))
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .build()
        val encoders = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder()
                    .setBitrate((BITS * w * h / (SHORT_SIDE * SHORT_SIDE * 16L / 9)).toInt().coerceIn(1_500_000, BITS.toInt()))
                    .setiFrameIntervalSeconds(KEY_FRAME_EVERY_S)
                    .build(),
            )
            .setEnableFallback(true)
            .build()
        val done = CompletableDeferred<Unit>()
        val transformer = Transformer.Builder(context)
            .withAnyDecoder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(encoders)
            .setMaxDelayBetweenMuxerSamplesMs(ExportPipeline.MAX_WAIT_MS)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) { done.complete(Unit) }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { done.completeExceptionally(exportException) }
            })
            .build()
        transformer.start(composition, out.absolutePath)
        coroutineScope {
            val poller = launch {
                val holder = ProgressHolder()
                while (isActive) {
                    if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress = holder.progress / 100f
                    delay(300)
                }
            }
            try {
                done.await()
            } catch (c: CancellationException) {
                transformer.cancel()
                throw c
            } finally {
                poller.cancel()
            }
        }
    }

    private fun durationOf(f: File): Long {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(f.absolutePath)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally {
            runCatching { r.release() }
        }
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
