package com.reelcap.app.render

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import com.reelcap.app.audio.AudioDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

/**
 * The same video in a file that says how long it is and where everything in it is. Some recorders and downloads save a
 * video in pieces instead, without either: it plays from the start, but nothing can jump in it, and every cut is a jump.
 */
object PlainCopy {
    /** [source] in a tidy file, picture and sound untouched: quick, and nothing is lost. */
    suspend fun write(source: File, out: File, onProgress: (Float) -> Unit = {}) {
        val sound = withContext(Dispatchers.IO) { trackOf(source, "audio/") }
        if (sound == null || sound == MediaFormat.MIMETYPE_AUDIO_AAC) return copyTracks(source, out, onProgress)
        // Sound of a kind that can't go in as it is.
        AudioReplacer.replace(source, AudioDecoder.decode(source, 44_100) { onProgress(it * 0.3f) }, 44_100, out) { onProgress(0.3f + it * 0.7f) }
    }

    private fun trackOf(file: File, kind: String): String? {
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(file.absolutePath)
            (0 until ex.trackCount).firstNotNullOfOrNull { i -> ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.takeIf { it.startsWith(kind) } }
        } finally {
            ex.release()
        }
    }

    /** The first picture and the first sound of [source], packet by packet, into a new file that knows where everything is. */
    private suspend fun copyTracks(source: File, out: File, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val ex = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            ex.setDataSource(source.absolutePath)
            val m = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
            val into = HashMap<Int, Int>()
            var durationUs = 0L
            var room = 4 shl 20
            for (kind in listOf("video/", "audio/")) {
                val i = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(kind) == true } ?: continue
                val f = ex.getTrackFormat(i)
                if (kind == "video/" && f.containsKey(MediaFormat.KEY_ROTATION)) m.setOrientationHint(f.getInteger(MediaFormat.KEY_ROTATION))
                if (f.containsKey(MediaFormat.KEY_DURATION)) durationUs = maxOf(durationUs, f.getLong(MediaFormat.KEY_DURATION))
                if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) room = maxOf(room, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                into[i] = m.addTrack(f)
                ex.selectTrack(i)
            }
            m.start()
            var buf = ByteBuffer.allocate(room.coerceAtMost(64 shl 20))
            val info = MediaCodec.BufferInfo()
            while (true) {
                currentCoroutineContext().ensureActive()
                val track = into[ex.sampleTrackIndex] ?: break
                if (Build.VERSION.SDK_INT >= 28 && ex.sampleSize > buf.capacity()) buf = ByteBuffer.allocate((ex.sampleSize + 4096).coerceAtMost(64L shl 20).toInt())
                val size = try {
                    ex.readSampleData(buf, 0)
                } catch (e: IllegalArgumentException) {
                    if (buf.capacity() >= 64 shl 20) throw e
                    buf = ByteBuffer.allocate(buf.capacity() * 2)
                    continue
                }
                if (size < 0) break
                val at = ex.sampleTime.coerceAtLeast(0)
                info.set(0, size, at, if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                m.writeSampleData(track, buf, info)
                if (durationUs > 0) onProgress((at.toFloat() / durationUs).coerceIn(0f, 1f))
                ex.advance()
            }
            m.stop()
        } finally {
            runCatching { muxer?.release() }
            ex.release()
        }
    }
}
