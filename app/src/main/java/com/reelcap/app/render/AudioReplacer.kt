package com.reelcap.app.render

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Writes a copy of a video with its sound replaced: the picture is copied as is, the new sound is encoded to AAC. The two
 * are written side by side: with all the sound at the end of the file, playing a long video meant jumping back and forth.
 */
object AudioReplacer {
    suspend fun replace(video: File, pcm: FloatArray, sampleRate: Int, out: File, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var muxerRef: MediaMuxer? = null
        var encoderRef: MediaCodec? = null
        try {
            extractor.setDataSource(video.absolutePath)
            val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxerRef = it }
            val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).also { encoderRef = it }
            // Picture track: copied untouched, keeping its rotation.
            val videoTrack = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: error("No video track")
            val vFormat = extractor.getTrackFormat(videoTrack)
            if (vFormat.containsKey(MediaFormat.KEY_ROTATION)) muxer.setOrientationHint(vFormat.getInteger(MediaFormat.KEY_ROTATION))
            val muxVideo = muxer.addTrack(vFormat)

            val aFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
            }
            encoder.configure(aFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            // Encode the new sound first (the muxer needs both tracks before it starts), keeping the packets.
            val packets = ArrayList<Pair<ByteArray, MediaCodec.BufferInfo>>()
            var muxAudioFormat: MediaFormat? = null
            val info = MediaCodec.BufferInfo()
            var pos = 0
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val i = encoder.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = encoder.getInputBuffer(i)!!.order(ByteOrder.nativeOrder())
                        buf.clear()
                        val samples = minOf(buf.remaining() / 2, pcm.size - pos)
                        if (samples <= 0) {
                            encoder.queueInputBuffer(i, 0, 0, pts(pos, sampleRate), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val sb = buf.asShortBuffer()
                            for (k in 0 until samples) sb.put((pcm[pos + k].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                            encoder.queueInputBuffer(i, 0, samples * 2, pts(pos, sampleRate), 0)
                            pos += samples
                            onProgress(pos.toFloat() / pcm.size * 0.7f)
                        }
                    }
                }
                val o = encoder.dequeueOutputBuffer(info, 10_000)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> muxAudioFormat = encoder.outputFormat
                    o >= 0 -> {
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                            val b = encoder.getOutputBuffer(o)!!
                            b.position(info.offset); b.limit(info.offset + info.size)
                            val bytes = ByteArray(info.size).also { b.get(it) }
                            packets += bytes to MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) }
                        }
                        encoder.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            val muxAudio = muxer.addTrack(muxAudioFormat ?: encoder.outputFormat)
            muxer.start()

            extractor.selectTrack(videoTrack)
            var buf = ByteBuffer.allocate(vFormat.takeIf { it.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE) }?.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)?.coerceAtLeast(1 shl 20) ?: (4 shl 20))
            val vInfo = MediaCodec.BufferInfo()
            val durationUs = if (vFormat.containsKey(MediaFormat.KEY_DURATION)) vFormat.getLong(MediaFormat.KEY_DURATION) else 0L
            var next = 0
            fun soundUpTo(us: Long) {
                while (next < packets.size && packets[next].second.presentationTimeUs <= us) {
                    val (bytes, i) = packets[next++]
                    if (i.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 && i.size == 0) continue
                    muxer.writeSampleData(muxAudio, ByteBuffer.wrap(bytes), i)
                }
            }
            while (true) {
                currentCoroutineContext().ensureActive()
                // Some phones record key frames bigger than the file says (4K, high bitrate): make room and read again.
                if (Build.VERSION.SDK_INT >= 28 && extractor.sampleSize > buf.capacity()) {
                    buf = ByteBuffer.allocate((extractor.sampleSize + 4096).coerceAtMost(64L shl 20).toInt())
                }
                val size = try {
                    extractor.readSampleData(buf, 0)
                } catch (e: IllegalArgumentException) {
                    if (buf.capacity() >= 64 shl 20) throw e
                    buf = ByteBuffer.allocate(buf.capacity() * 2)
                    continue
                }
                if (size < 0) break
                val keyFrame = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                soundUpTo(extractor.sampleTime)
                vInfo.set(0, size, extractor.sampleTime, if (keyFrame) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(muxVideo, buf, vInfo)
                if (durationUs > 0) onProgress(0.7f + 0.3f * (extractor.sampleTime.toFloat() / durationUs).coerceIn(0f, 1f))
                extractor.advance()
            }
            soundUpTo(Long.MAX_VALUE)
            muxer.stop()
            onProgress(1f)
        } finally {
            runCatching { encoderRef?.stop() }
            runCatching { encoderRef?.release() }
            runCatching { muxerRef?.release() }
            extractor.release()
        }
    }

    private fun pts(sample: Int, rate: Int): Long = sample * 1_000_000L / rate
}
