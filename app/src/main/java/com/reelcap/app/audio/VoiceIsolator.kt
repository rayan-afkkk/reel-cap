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

    /**
     * [pcm] is 44.1 kHz mono. The voice alone, levelled, takes its place in the same array: a long video's sound is
     * tens of megabytes, too much to keep several copies of.
     */
    suspend fun isolate(pcm: FloatArray, onProgress: (Float) -> Unit): FloatArray =
        level(keepVoice(pcm, onProgress) { input -> run(vocals, input) to run(accompaniment, input) })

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

        /**
         * Splits [pcm] with [split] (one segment's spectrum in, the voice's and the rest's out) and writes the voice
         * over it. A segment only needs sound from its own start on, and what it finishes lies before that, so nothing
         * is overwritten that is still to be read; what the next one adds to waits in a small tail.
         */
        suspend fun keepVoice(pcm: FloatArray, onProgress: (Float) -> Unit, split: (FloatArray) -> Pair<FloatArray, FloatArray>): FloatArray {
            val n = pcm.size
            val frames = 1 + n / HOP // N/2 of silence on each side, like a centred transform
            val segments = (frames + SEG - 1) / SEG
            val re = FloatArray(N)
            val im = FloatArray(N)
            // One segment at a time: SEG frames of spectra in, masks out, back to sound by overlap-add.
            val specRe = Array(SEG) { FloatArray(BINS) }
            val specIm = Array(SEG) { FloatArray(BINS) }
            val input = FloatArray(2 * SEG * MODEL_BINS)
            val mask = FloatArray(BINS)
            val span = SEG * HOP
            val out = FloatArray(span + N)
            val weight = FloatArray(span + N)
            for (s in 0 until segments) {
                currentCoroutineContext().ensureActive()
                val first = s * SEG
                val count = min(SEG, frames - first)
                val base = first * HOP - N / 2 // where this segment starts in [pcm]
                input.fill(0f)
                for (f in 0 until count) {
                    val start = base + f * HOP
                    for (k in 0 until N) {
                        val i = start + k
                        re[k] = if (i in 0 until n) pcm[i] * WINDOW[k] else 0f
                        im[k] = 0f
                    }
                    fft(re, im, false)
                    for (b in 0 until BINS) { specRe[f][b] = re[b]; specIm[f][b] = im[b] }
                    for (b in 0 until MODEL_BINS) {
                        val mag = sqrt(re[b] * re[b] + im[b] * im[b])
                        input[f * MODEL_BINS + b] = mag // channel 0
                        input[SEG * MODEL_BINS + f * MODEL_BINS + b] = mag // channel 1: same (mono)
                    }
                }
                val (v, a) = split(input)
                for (f in 0 until count) {
                    // Soft ratio mask from both estimates (averaged over the two identical channels), sharpened.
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
                    val start = f * HOP
                    for (k in 0 until N) {
                        out[start + k] += re[k] * WINDOW[k]
                        weight[start + k] += WINDOW[k] * WINDOW[k]
                    }
                }
                // Everything before the next segment's first frame is finished; after the last one, all of it is.
                val done = if (s == segments - 1) out.size else span
                for (k in 0 until done) {
                    val i = base + k
                    if (i in 0 until n) pcm[i] = if (weight[k] > 1e-6f) out[k] / weight[k] else 0f
                }
                System.arraycopy(out, span, out, 0, N); out.fill(0f, N, out.size)
                System.arraycopy(weight, span, weight, 0, N); weight.fill(0f, N, weight.size)
                onProgress((s + 1f) / segments)
            }
            return pcm
        }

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
