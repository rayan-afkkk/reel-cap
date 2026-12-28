package com.reelcap.app.audio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The sound of a video as it was before its music came out, kept for the captions only. A singing voice on its own is
 * strange to the caption engine: now and then it hears no words in it at all. With a little of the song left under the
 * voice it gets a quarter fewer words wrong, and with somebody talking it makes no difference.
 */
object OriginalSound {
    /** Writes [pcm] to [file] small enough to keep: 16 bit, at the captions' rate. */
    fun keep(pcm: FloatArray, rate: Int, file: File) {
        val resampler = Resampler(rate, AudioDecoder.SAMPLE_RATE)
        file.outputStream().use { stream ->
            fun write(out: AudioDecoder.FloatBuffer) {
                val some = out.toArray()
                val bytes = ByteBuffer.allocate(some.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                for (v in some) bytes.putShort((v.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                stream.write(bytes.array())
            }
            val piece = FloatArray(PIECE)
            var at = 0
            while (at < pcm.size) {
                val n = min(PIECE, pcm.size - at)
                System.arraycopy(pcm, at, piece, 0, n)
                write(AudioDecoder.FloatBuffer().also { resampler.push(piece, n, it) })
                at += n
            }
            write(AudioDecoder.FloatBuffer().also { resampler.finish(it) })
        }
    }

    /** What [keep] wrote, if it belongs to a sound of [size] samples; null when there is none, or the video has changed since. */
    fun read(file: File, size: Int): FloatArray? = runCatching {
        if (!file.exists() || abs(file.length() / 2 - size) > AudioDecoder.SAMPLE_RATE / 2) return null
        val shorts = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        FloatArray(shorts.remaining()) { shorts.get(it) / 32768f }
    }.getOrNull()

    /** The [voice] with a little of the [original] under it. */
    fun under(voice: FloatArray, original: FloatArray): FloatArray {
        val late = lateness(voice, original)
        fun of(i: Int) = original.getOrElse(i - late) { 0f }
        // The voice was made louder when it was cleaned: the original gets the level at which its voice is as loud.
        var together = 0.0
        var alone = 0.0
        for (i in voice.indices) { val x = of(i); together += voice[i] * x; alone += x * x }
        if (alone <= 0.0 || together <= 0.0) return voice
        val g = (SHARE * together / alone).toFloat()
        val out = FloatArray(voice.size) { voice[it] + g * of(it) }
        var peak = 0f
        for (v in out) peak = max(peak, abs(v))
        if (peak > PEAK) for (i in out.indices) out[i] *= PEAK / peak
        return out
    }

    /** By how many samples the [voice] comes after the [original]: saving it to the video can push it back a little. */
    internal fun lateness(voice: FloatArray, original: FloatArray): Int {
        // Compared where the voice is loudest.
        val n = min(WINDOW, voice.size)
        var from = 0
        var most = -1.0
        for (s in 0..max(0, voice.size - n) step AudioDecoder.SAMPLE_RATE / 2) {
            var e = 0.0
            for (i in s until min(s + n, voice.size) step 4) e += voice[i] * voice[i]
            if (e > most) { most = e; from = s }
        }
        var best = 0
        var top = 0.0
        for (late in -EARLIEST..LATEST) {
            var sum = 0.0
            for (i in max(from, late) until min(from + n, min(voice.size, original.size + late))) sum += voice[i] * original[i - late]
            if (sum > top) { top = sum; best = late }
        }
        return best
    }

    private const val SHARE = 0.2
    private const val PEAK = 0.95f
    private const val PIECE = 1 shl 16
    private const val WINDOW = AudioDecoder.SAMPLE_RATE * 2
    /** 50 ms and 150 ms. */
    private const val EARLIEST = AudioDecoder.SAMPLE_RATE / 20
    private const val LATEST = AudioDecoder.SAMPLE_RATE * 3 / 20
}
