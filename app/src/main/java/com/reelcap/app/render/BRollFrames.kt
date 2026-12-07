package com.reelcap.app.render

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import java.io.File

/**
 * Sequential frame reader for a B-roll video during export. On API 28+ frames are decoded in
 * small batches with getFramesAtIndex (one decoder pass), otherwise one closest frame at a time.
 */
class BRollFrames(file: File, private val mediaDurationMs: Long) {
    private val retriever = MediaMetadataRetriever().apply { setDataSource(file.absolutePath) }
    private val frameCount: Int = if (Build.VERSION.SDK_INT >= 28) {
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull() ?: 0
    } else 0
    private val batch: Int
    private val cache = HashMap<Int, Bitmap>()
    private var last: Bitmap? = null

    init {
        val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1080
        val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1920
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
                retriever.getFramesAtIndex(index, n, params).forEachIndexed { k, bmp -> cache[index + k] = bmp }
                cache[index]?.let { last = it; return it }
            } else {
                retriever.getFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST)?.let { last = it; return it }
            }
        } catch (_: Exception) {
        } catch (_: OutOfMemoryError) {
            cache.clear()
        }
        return last
    }

    fun release() {
        cache.values.forEach { it.recycle() }
        cache.clear()
        try { retriever.release() } catch (_: Exception) {}
    }
}
