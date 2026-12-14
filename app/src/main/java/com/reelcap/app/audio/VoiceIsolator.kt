package com.reelcap.app.audio

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Removes music from a voice recording, on the device: splits the sound into voice and everything else
 * and keeps the voice. Works on 44.1 kHz audio in short-time spectra: two small separation networks
 * (voice, accompaniment) estimate each part, and a soft mask built from both keeps the voice.
 */
class VoiceIsolator(vocalsModel: File, accompanimentModel: File) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(max(1, min(4, Runtime.getRuntime().availableProcessors() - 1)))
    }
    private val vocals = env.createSession(vocalsModel.absolutePath, options)
    private val accompaniment = env.createSession(accompanimentModel.absolutePath, options)

    /** [pcm] is 44.1 kHz mono; returns the voice alone, same length, levelled. */
    suspend fun isolate(pcm: FloatArray, onProgress: (Float) -> Unit): FloatArray {
        val n = pcm.size
        val padded = FloatArray(n + N) // N/2 of silence on each side, like a centred transform
        System.arraycopy(pcm, 0, padded, N / 2, n)
        val frames = 1 + (padded.size - N) / HOP
        val out = FloatArray(padded.size + N)
        val weight = FloatArray(padded.size + N)
        val segments = (frames + SEG - 1) / SEG

        val re = FloatArray(N)
        val im = FloatArray(N)
        // One segment at a time: SEG frames of spectra in, masks out, back to sound by overlap-add.
        val specRe = Array(SEG) { FloatArray(BINS) }
        val specIm = Array(SEG) { FloatArray(BINS) }
        val input = FloatArray(2 * SEG * MODEL_BINS)
        for (s in 0 until segments) {
            currentCoroutineContext().ensureActive()
            val first = s * SEG
            val count = min(SEG, frames - first)
            input.fill(0f)
            for (f in 0 until count) {
                val start = (first + f) * HOP
                for (k in 0 until N) { re[k] = padded[start + k] * WINDOW[k]; im[k] = 0f }
                fft(re, im, false)
                for (b in 0 until BINS) { specRe[f][b] = re[b]; specIm[f][b] = im[b] }
                for (b in 0 until MODEL_BINS) {
                    val mag = sqrt(re[b] * re[b] + im[b] * im[b])
                    input[f * MODEL_BINS + b] = mag // channel 0
                    input[SEG * MODEL_BINS + f * MODEL_BINS + b] = mag // channel 1: same (mono)
                }
            }
            val v = run(vocals, input)
            val a = run(accompaniment, input)
            for (f in 0 until count) {
                // Soft ratio mask from both estimates (averaged over the two identical channels), sharpened.
                val mask = FloatArray(BINS)
                for (b in 0 until MODEL_BINS) {
                    val i0 = f * MODEL_BINS + b
                    val i1 = SEG * MODEL_BINS + i0
                    val vv = (v[i0] * v[i0] + v[i1] * v[i1]) / 2f
                    val aa = (a[i0] * a[i0] + a[i1] * a[i1]) / 2f
                    val m = (vv + EPS / 2) / (vv + aa + EPS)
                    mask[b] = m * m
                }
                for (b in MODEL_BINS until BINS) mask[b] = mask[MODEL_BINS - 1]
                // Back to sound: masked spectrum, conjugate-symmetric, inverse transform, windowed overlap-add.
                for (b in 0 until BINS) { re[b] = specRe[f][b] * mask[b]; im[b] = specIm[f][b] * mask[b] }
                for (b in 1 until N / 2) { re[N - b] = re[b]; im[N - b] = -im[b] }
                fft(re, im, true)
                val start = (first + f) * HOP
                for (k in 0 until N) {
                    out[start + k] += re[k] * WINDOW[k]
                    weight[start + k] += WINDOW[k] * WINDOW[k]
                }
            }
            onProgress((s + 1f) / segments)
        }
        val voice = FloatArray(n)
        for (i in 0 until n) {
            val w = weight[i + N / 2]
            voice[i] = if (w > 1e-6f) out[i + N / 2] / w else 0f
        }
        return level(voice)
    }

    private fun run(session: OrtSession, input: FloatArray): FloatArray {
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(2, 1, SEG.toLong(), MODEL_BINS.toLong())).use { x ->
            session.run(mapOf(session.inputNames.first() to x)).use { r ->
                val t = r[0] as OnnxTensor
                val fb = t.floatBuffer
                return FloatArray(fb.remaining()).also { fb.get(it) }
            }
        }
    }

    override fun close() {
        vocals.close()
        accompaniment.close()
        options.close()
    }

    companion object {
        const val SAMPLE_RATE = 44_100
        private const val N = 4096
        private const val HOP = 1024
        private const val BINS = N / 2 + 1
        private const val MODEL_BINS = 1024
        private const val SEG = 512
        private const val EPS = 1e-10f
        private val WINDOW = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / N)).toFloat() }

        /** Brings speech up to a steady level (about -20 dBFS), never clipping. */
        fun level(x: FloatArray): FloatArray {
            var sum = 0.0
            var peak = 0f
            for (v in x) { sum += v * v; peak = max(peak, kotlin.math.abs(v)) }
            val rms = sqrt(sum / x.size.coerceAtLeast(1)).toFloat()
            if (rms < 1e-5f) return x
            val gain = min(0.1f / rms, 0.95f / peak.coerceAtLeast(1e-6f))
            for (i in x.indices) x[i] *= gain
            return x
        }

        /** In-place radix-2 complex FFT (size a power of two). Inverse is scaled by 1/n. */
        fun fft(re: FloatArray, im: FloatArray, inverse: Boolean) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
                j = j xor bit
                if (i < j) {
                    var t = re[i]; re[i] = re[j]; re[j] = t
                    t = im[i]; im[i] = im[j]; im[j] = t
                }
            }
            var len = 2
            while (len <= n) {
                val ang = 2 * PI / len * if (inverse) 1 else -1
                val wr = cos(ang).toFloat()
                val wi = sin(ang).toFloat()
                var i = 0
                while (i < n) {
                    var cr = 1f
                    var ci = 0f
                    for (k in 0 until len / 2) {
                        val a = i + k
                        val b = a + len / 2
                        val xr = re[b] * cr - im[b] * ci
                        val xi = re[b] * ci + im[b] * cr
                        re[b] = re[a] - xr; im[b] = im[a] - xi
                        re[a] += xr; im[a] += xi
                        val nr = cr * wr - ci * wi
                        ci = cr * wi + ci * wr
                        cr = nr
                    }
                    i += len
                }
                len = len shl 1
            }
            if (inverse) for (i in 0 until n) { re[i] /= n; im[i] /= n }
        }
    }
}
