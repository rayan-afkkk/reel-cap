package com.reelcap.app.audio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.reelcap.app.data.PhoneMedia
import com.reelcap.app.data.UserFacingException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.ByteOrder
import kotlin.concurrent.thread

/** Decodes the audio track of a media file to mono float PCM: 16 kHz by default (the caption engine's input). */
object AudioDecoder {
    const val SAMPLE_RATE = 16_000

    /** Selects the audio track and starts a decoder for it; null when the file has no sound. */
    private fun open(extractor: MediaExtractor, file: File): Pair<MediaFormat, MediaCodec>? {
        extractor.setDataSource(file.absolutePath)
        val trackIndex = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: return null
        extractor.selectTrack(trackIndex)
        val format = extractor.getTrackFormat(trackIndex)
        val codec = try {
            MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).apply {
                try {
                    configure(format, null, null, 0)
                    start()
                } catch (e: Exception) {
                    release()
                    throw e
                }
            }
        } catch (e: Exception) {
            // e.g. Dolby (AC-3) sound, which many phones can't decode.
            throw UserFacingException(
                "Your phone can't read this video's sound. Save or export it again from your camera or gallery app, then pick it again.",
                e,
            )
        }
        return format to codec
    }

    private class Opened(val track: Pair<MediaFormat, MediaCodec>?)

    suspend fun decode(file: File, targetRate: Int = SAMPLE_RATE, onProgress: (Float) -> Unit = {}): FloatArray {
        val extractor = MediaExtractor()
        val opened = try {
            PhoneMedia.ask(20_000) { Opened(open(extractor, file)) } ?: throw UserFacingException(PhoneMedia.STUCK)
        } catch (e: Exception) {
            // On a thread of its own: letting go of something that is stuck gets stuck too.
            thread(isDaemon = true) { runCatching { extractor.release() } }
            throw e
        }
        if (opened.track == null) {
            extractor.release()
            return FloatArray(0)
        }
        val (format, codec) = opened.track
        val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
        var sampleRate = (if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 0).takeIf { it > 0 } ?: 44_100
        var channels = (if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1).coerceAtLeast(1)
        var pcmFloat = false

        var resampler = Resampler(sampleRate, targetRate)
        val out = FloatBuffer()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var mono = FloatArray(8192)
        var movedAt = System.nanoTime()
        var stuck = false
        try {
            while (!outputDone) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        movedAt = System.nanoTime()
                        val buf = codec.getInputBuffer(inIndex)!!
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            if (durationUs > 0) onProgress((extractor.sampleTime.toFloat() / durationUs).coerceIn(0f, 1f))
                            extractor.advance()
                        }
                    }
                }
                val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                if (outIndex >= 0) movedAt = System.nanoTime()
                if (System.nanoTime() - movedAt > 45_000_000_000L) { stuck = true; throw UserFacingException(PhoneMedia.STUCK) }
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = codec.outputFormat
                        if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE).takeIf { it > 0 } ?: sampleRate
                        if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        pcmFloat = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        resampler = Resampler(sampleRate, targetRate)
                    }
                    outIndex >= 0 -> {
                        if (info.size > 0) {
                            val buf = codec.getOutputBuffer(outIndex)!!.order(ByteOrder.nativeOrder())
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            val frames: Int
                            if (pcmFloat) {
                                val fb = buf.asFloatBuffer()
                                frames = fb.remaining() / channels
                                if (mono.size < frames) mono = FloatArray(frames)
                                for (f in 0 until frames) {
                                    var s = 0f
                                    for (c in 0 until channels) s += fb.get()
                                    mono[f] = s / channels
                                }
                            } else {
                                val sb = buf.asShortBuffer()
                                frames = sb.remaining() / channels
                                if (mono.size < frames) mono = FloatArray(frames)
                                for (f in 0 until frames) {
                                    var s = 0f
                                    for (c in 0 until channels) s += sb.get() / 32768f
                                    mono[f] = s / channels
                                }
                            }
                            resampler.push(mono, frames, out)
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
        } finally {
            val close = {
                runCatching { codec.stop() }
                codec.release()
                extractor.release()
            }
            if (stuck) thread(isDaemon = true) { runCatching(close) } else close()
        }
        resampler.finish(out)
        onProgress(1f)
        return out.toArray()
    }

    /** Growable float array without boxing. */
    class FloatBuffer(initial: Int = 1 shl 16) {
        private var data = FloatArray(initial)
        var size = 0
            private set

        fun add(v: Float) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = v
        }

        fun toArray(): FloatArray = data.copyOf(size)
    }
}
