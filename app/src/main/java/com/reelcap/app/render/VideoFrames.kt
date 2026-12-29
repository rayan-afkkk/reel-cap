package com.reelcap.app.render

import android.graphics.Bitmap
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Build
import java.io.Closeable
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Pictures out of a video, from the phone's own service for that. The service can get stuck for good (seen with HDR
 * videos), and then no question to it is ever answered: imports and exports stood still. So each question has a time
 * limit here, and after one without an answer nothing is asked for a while: whoever wants a picture goes on without it.
 */
class VideoFrames(file: File) : Closeable {
    private val asker = Executors.newSingleThreadExecutor { r -> Thread(r, "edio-frames").apply { isDaemon = true } }
    private val retriever = MediaMetadataRetriever()
    @Volatile private var hdr = false
    private val open: Boolean = try {
        answer(LIMIT_S) { r ->
            r.setDataSource(file.absolutePath)
            if (Build.VERSION.SDK_INT >= 30) hdr = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER)?.toIntOrNull()
                .let { it == MediaFormat.COLOR_TRANSFER_HLG || it == MediaFormat.COLOR_TRANSFER_ST2084 }
            true
        } ?: false
    } catch (e: Throwable) {
        close()
        throw e
    }

    /** What [question] finds, or null when it finds nothing or the phone doesn't answer within [seconds] (see [stuck]). */
    fun <T : Any> ask(seconds: Long = LIMIT_S, question: (MediaMetadataRetriever) -> T?): T? = if (open) answer(seconds, question) else null

    private fun <T : Any> answer(seconds: Long, question: (MediaMetadataRetriever) -> T?): T? {
        if (stuck) return null
        val answer = asker.submit(Callable { question(retriever) })
        return try {
            answer.get(seconds, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            stuckAt = System.nanoTime()
            android.util.Log.w("EdioVideo", "No picture: the phone didn't answer")
            com.reelcap.app.analytics.Analytics.event("frames_stuck")
            null
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }

    /**
     * The frame at [timeUs]: about [w] x [h] when these are given, so a 4K video doesn't need a 33 MB bitmap. Out of an HDR
     * video it is the nearest whole frame, up to a second away: asking for one in between is what stopped the service.
     */
    fun at(timeUs: Long, option: Int = MediaMetadataRetriever.OPTION_CLOSEST, w: Int = 0, h: Int = 0): Bitmap? = ask { r ->
        val which = if (hdr) MediaMetadataRetriever.OPTION_CLOSEST_SYNC else option
        val small = if (Build.VERSION.SDK_INT >= 27 && w > 0 && h > 0) r.getScaledFrameAtTime(timeUs, which, w, h) else null
        small ?: r.getFrameAtTime(timeUs, which)
    }

    /** Doesn't wait: letting go of something that is stuck gets stuck too. */
    override fun close() {
        runCatching { asker.execute { runCatching { retriever.release() } } }
        asker.shutdown()
    }

    companion object {
        /** A long way from the last whole frame, in 4K, on a slow phone, takes a few seconds. */
        private const val LIMIT_S = 15L
        private const val REST_NS = 5 * 60 * 1_000_000_000L
        @Volatile private var stuckAt: Long? = null

        /** The phone didn't answer a moment ago. */
        val stuck: Boolean get() = stuckAt?.let { System.nanoTime() - it < REST_NS } ?: false
    }
}
