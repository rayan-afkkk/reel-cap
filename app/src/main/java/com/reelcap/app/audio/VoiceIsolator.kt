package com.reelcap.app.audio

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/**
 * Takes the music away from a voice, spoken or sung, on the phone. The sound is cut into pieces of about six seconds;
 * a network (MDX-Net) that has learned what voices look like in a spectrum draws the voice's own part of each, and
 * only that is turned back into sound. What it leaves of the beat in the gaps is cleaned up by [VoiceLevel].
 */
class VoiceIsolator(model: File) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(max(1, min(4, Runtime.getRuntime().availableProcessors() - 1)))
    }
    private val session = env.createSession(model.absolutePath, options)
    private val shape: Shape = session.metadata.customMetadata.let { m ->
        fun read(key: String, other: Int) = m[key]?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: other
        Shape(read("n_fft", 6144), read("dim_f", 2048), read("dim_t", 256))
    }
    private val input: FloatBuffer = ByteBuffer.allocateDirect(shape.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    /**
     * [pcm] is 44.1 kHz mono. The voice alone, as loud as a finished reel, takes its place in the same array: a long
     * video's sound is tens of megabytes, too much to keep several copies of.
     */
    suspend fun isolate(pcm: FloatArray, onProgress: (Float) -> Unit): FloatArray =
        VoiceLevel.finish(keepVoice(pcm, shape, onProgress, ::voiceOf), SAMPLE_RATE)

    /** The voice's part of the spectrum [spec], in its place. */
    private fun voiceOf(spec: FloatArray) {
        input.rewind(); input.put(spec); input.rewind()
        OnnxTensor.createTensor(env, input, longArrayOf(1, 4, shape.bins.toLong(), shape.frames.toLong())).use { x ->
            session.run(mapOf(session.inputNames.first() to x)).use { r -> (r[0] as OnnxTensor).floatBuffer.get(spec) }
        }
    }

    override fun close() {
        session.close()
        options.close()
    }

    /** What the network takes at once: [frames] spectra of [fft] samples each, of which the lowest [bins]. */
    class Shape(val fft: Int, val bins: Int, val frames: Int) {
        /** Left and right, each as real and imaginary parts. */
        val size get() = 4 * bins * frames
        val samples get() = HOP * (frames - 1)
    }

    companion object {
        const val SAMPLE_RATE = 44_100
        private const val HOP = 1024

        /**
         * Runs [pcm] through [voiceOf] piece by piece and writes the voice over it. The pieces overlap by a quarter and
         * fade into each other. A piece only reads sound from its own start on, and what it finishes lies before the
         * next one's start, so nothing is overwritten that is still to be read; what overlaps waits in a small tail.
         */
        suspend fun keepVoice(pcm: FloatArray, shape: Shape, onProgress: (Float) -> Unit, voiceOf: (FloatArray) -> Unit): FloatArray {
            val n = pcm.size
            if (n == 0) return pcm
            val N = shape.fft
            val piece = shape.samples
            val step = piece * 3 / 4
            // The first piece starts early, so that the video's first word isn't at an edge.
            val lead = piece / 8
            val pieces = max(1, (n + lead - (piece - step) + step - 1) / step + 1)
            val fft = Fft(N)
            val hann = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / N)).toFloat() }
            val re = FloatArray(N)
            val im = FloatArray(N)
            val spec = FloatArray(shape.size)
            val sound = FloatArray(piece + N)
            val weight = FloatArray(piece + N)
            // Each piece fades in and out over the overlap; at least a little everywhere, so nothing is divided by nothing.
            val fade = FloatArray(piece) { min(1f, (min(it, piece - 1 - it) + 1f) / (piece - step)) }
            val out = FloatArray(piece)
            val sum = FloatArray(piece)
            fun at(c: Int, b: Int, f: Int) = (c * shape.bins + b) * shape.frames + f
            for (p in 0 until pieces) {
                currentCoroutineContext().ensureActive()
                val base = p * step - lead
                for (f in 0 until shape.frames) {
                    val start = base + f * HOP - N / 2
                    for (k in 0 until N) {
                        val i = start + k
                        re[k] = if (i in 0 until n && i >= base && i < base + piece) pcm[i] * hann[k] else 0f
                        im[k] = 0f
                    }
                    fft.run(re, im)
                    // Below 20 Hz there is no voice. Left and right are the same.
                    for (b in 3 until shape.bins) {
                        spec[at(0, b, f)] = re[b]; spec[at(1, b, f)] = im[b]
                        spec[at(2, b, f)] = re[b]; spec[at(3, b, f)] = im[b]
                    }
                    for (b in 0 until 3) for (c in 0 until 4) spec[at(c, b, f)] = 0f
                }
                voiceOf(spec)
                sound.fill(0f)
                weight.fill(0f)
                for (f in 0 until shape.frames) {
                    re.fill(0f)
                    im.fill(0f)
                    for (b in 0 until shape.bins) {
                        val x = (spec[at(0, b, f)] + spec[at(2, b, f)]) / 2
                        val y = (spec[at(1, b, f)] + spec[at(3, b, f)]) / 2
                        re[b] = x; im[b] = y
                        if (b > 0) { re[N - b] = x; im[N - b] = -y }
                    }
                    fft.run(re, im, inverse = true)
                    for (k in 0 until N) {
                        sound[f * HOP + k] += re[k] * hann[k]
                        weight[f * HOP + k] += hann[k] * hann[k]
                    }
                }
                for (k in 0 until piece) {
                    val w = weight[k + N / 2]
                    out[k] += (if (w > 1e-6f) sound[k + N / 2] / w else 0f) * fade[k]
                    sum[k] += fade[k]
                }
                // Everything before the next piece's start is finished; after the last one, all of it is.
                val done = if (p == pieces - 1) piece else step
                for (k in 0 until done) {
                    val i = base + k
                    if (i in 0 until n) pcm[i] = out[k] / sum[k]
                }
                System.arraycopy(out, step, out, 0, piece - step); out.fill(0f, piece - step, piece)
                System.arraycopy(sum, step, sum, 0, piece - step); sum.fill(0f, piece - step, piece)
                onProgress((p + 1f) / pieces)
            }
            return pcm
        }
    }
}
