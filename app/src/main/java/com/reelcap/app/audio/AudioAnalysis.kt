package com.reelcap.app.audio

import com.reelcap.app.data.Segment
import com.reelcap.app.data.Word
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.log10
import kotlin.math.sqrt

/** RMS-based analysis on 16 kHz mono PCM: silences, per-word loudness and waveform peaks. */
object AudioAnalysis {
    private const val SR = AudioDecoder.SAMPLE_RATE
    private const val WINDOW_MS = 30
    private const val MIN_SILENCE_MS = 500L
    const val PADDING_MS = 120L
    private const val TIGHT_MIN_SILENCE_MS = 300L
    private const val TIGHT_PADDING_MS = 75L

    fun rmsDb(pcm: FloatArray, from: Int, to: Int): Float {
        if (to <= from) return -120f
        var sum = 0.0
        for (i in from until to) sum += pcm[i] * pcm[i]
        val rms = sqrt(sum / (to - from))
        return if (rms <= 1e-9) -120f else (20 * log10(rms)).toFloat()
    }

    /**
     * Silence ranges to cut: windows below [thresholdDb] for longer than 500 ms, shrunk by
     * 120 ms on each side so speech never feels clipped. Word spans are never cut.
     */
    fun detectSilences(pcm: FloatArray, thresholdDb: Float, words: List<Word>, tight: Boolean = false): List<Segment> {
        if (pcm.isEmpty()) return emptyList()
        // Tight pacing cuts every pause from 300 ms and leaves a short breath, like a jump-cut edit.
        val minSilence = if (tight) TIGHT_MIN_SILENCE_MS else MIN_SILENCE_MS
        val pad = if (tight) TIGHT_PADDING_MS else PADDING_MS
        val guard = if (tight) 40 else 60
        val win = SR * WINDOW_MS / 1000
        val windows = pcm.size / win
        val raw = mutableListOf<Segment>()
        var runStart = -1
        for (w in 0..windows) {
            val silent = w < windows && rmsDb(pcm, w * win, (w + 1) * win) < thresholdDb
            if (silent && runStart < 0) runStart = w
            if (!silent && runStart >= 0) {
                val s = runStart.toLong() * WINDOW_MS
                val e = w.toLong() * WINDOW_MS
                if (e - s > minSilence) raw += Segment(s + pad, e - pad)
                runStart = -1
            }
        }
        // Never cut inside a word (whisper timings can overlap low-energy speech).
        val protectedSpans = words.map { Segment(it.startMs - guard, it.endMs + guard) }.sortedBy { it.startMs }
        val result = mutableListOf<Segment>()
        for (sil in raw) {
            var pieces = listOf(sil)
            for (p in protectedSpans) {
                if (p.startMs >= sil.endMs) break
                if (p.endMs <= sil.startMs) continue
                pieces = pieces.flatMap { piece ->
                    if (p.endMs <= piece.startMs || p.startMs >= piece.endMs) listOf(piece)
                    else listOfNotNull(
                        Segment(piece.startMs, p.startMs).takeIf { it.durationMs > 0 },
                        Segment(p.endMs, piece.endMs).takeIf { it.durationMs > 0 },
                    )
                }
            }
            result += pieces.filter { it.durationMs >= minSilence - 2 * pad }
        }
        return result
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
