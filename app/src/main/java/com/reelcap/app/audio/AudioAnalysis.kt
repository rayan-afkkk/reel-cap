package com.reelcap.app.audio

import com.reelcap.app.data.Word
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.log10
import kotlin.math.sqrt

/** RMS-based analysis on 16 kHz mono PCM: per-word loudness and waveform peaks. */
object AudioAnalysis {
    private const val SR = AudioDecoder.SAMPLE_RATE

    fun rmsDb(pcm: FloatArray, from: Int, to: Int): Float {
        if (to <= from) return -120f
        var sum = 0.0
        for (i in from until to) sum += pcm[i] * pcm[i]
        val rms = sqrt(sum / (to - from))
        return if (rms <= 1e-9) -120f else (20 * log10(rms)).toFloat()
    }

    /** Annotates each word with its RMS loudness (dB + 120 so louder = bigger positive). */
    fun annotateRms(pcm: FloatArray, words: List<Word>): List<Word> = words.map { w ->
        val from = (w.startMs * SR / 1000).toInt().coerceIn(0, pcm.size)
        val to = (w.endMs * SR / 1000).toInt().coerceIn(from, pcm.size)
        w.copy(rms = rmsDb(pcm, from, to) + 120f)
    }

    /** Peak per 20 ms bucket, normalised 0..1. */
    fun waveform(pcm: FloatArray, bucketMs: Int = 20): FloatArray {
        val bucket = SR * bucketMs / 1000
        val n = (pcm.size + bucket - 1) / bucket
        val peaks = FloatArray(n)
        var max = 1e-6f
        for (b in 0 until n) {
            var p = 0f
            val end = minOf(pcm.size, (b + 1) * bucket)
            for (i in b * bucket until end) { val a = kotlin.math.abs(pcm[i]); if (a > p) p = a }
            peaks[b] = p
            if (p > max) max = p
        }
        for (b in 0 until n) peaks[b] = sqrt(peaks[b] / max) // perceptual curve
        return peaks
    }

    fun writeFloats(file: File, data: FloatArray) {
        DataOutputStream(file.outputStream().buffered(1 shl 16)).use { out ->
            out.writeInt(data.size)
            data.forEach { out.writeFloat(it) }
        }
    }

    fun readFloats(file: File): FloatArray? = runCatching {
        DataInputStream(file.inputStream().buffered(1 shl 16)).use { input ->
            val n = input.readInt()
            FloatArray(n) { input.readFloat() }
        }
    }.getOrNull()
}
