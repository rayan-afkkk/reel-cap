package com.reelcap.app.render

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import com.reelcap.app.data.PhoneMedia
import com.reelcap.app.data.UserFacingException
import java.io.File

/**
 * Sequential frame reader for a B-roll video during export. On API 28+ frames are decoded in
 * small batches with getFramesAtIndex (one decoder pass), otherwise one closest frame at a time.
 */
class BRollFrames(file: File, private val mediaDurationMs: Long) {
    private val frames = VideoFrames(file)
    private val frameCount: Int = if (Build.VERSION.SDK_INT >= 28) {
        number(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT) ?: 0
    } else 0
    private val batch: Int
    private val cache = HashMap<Int, Bitmap>()
    private var last: Bitmap? = null

    init {
        val w = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH) ?: 1080
        val h = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT) ?: 1920
        // Keep a batch under ~48 MB of RGB_565 frames.
        batch = (48_000_000 / (w.toLong() * h * 2)).toInt().coerceIn(1, 12)
    }

    fun frameAt(mediaMs: Long): Bitmap? {
        val t = mediaMs.coerceIn(0, (mediaDurationMs - 1).coerceAtLeast(0))
        try {
            if (frameCount > 0 && Build.VERSION.SDK_INT >= 28) {
                val index = ((t.toDouble() / mediaDurationMs.coerceAtLeast(1)) * frameCount).toInt().coerceIn(0, frameCount - 1)
                cache[index]?.let { last = it; return it }
                cache.values.forEach { if (it !== last) it.recycle() }
                cache.clear()
                val n = batch.coerceAtMost(frameCount - index)
                val params = MediaMetadataRetriever.BitmapParams().apply { preferredConfig = Bitmap.Config.RGB_565 }
                frames.ask(40) { it.getFramesAtIndex(index, n, params) }?.forEachIndexed { k, bmp -> cache[index + k] = bmp }
                cache[index]?.let { last = it; return it }
            } else {
                frames.at(t * 1000)?.let { last = it; return it }
            }
        } catch (_: Exception) {
        } catch (_: OutOfMemoryError) {
            cache.clear()
        }
        // Better no reel than one with a clip standing still in it.
        if (VideoFrames.stuck) throw UserFacingException(PhoneMedia.STUCK)
        return last
    }

    private fun number(key: Int): Int? = frames.ask { it.extractMetadata(key) }?.toIntOrNull()

    fun release() {
        cache.values.forEach { it.recycle() }
        cache.clear()
        frames.close()
    }
}
