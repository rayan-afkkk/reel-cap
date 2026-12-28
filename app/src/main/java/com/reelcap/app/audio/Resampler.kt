package com.reelcap.app.audio

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Changes the sample rate of a sound that comes in pieces. What the new rate can't hold is filtered out first: left in,
 * it folds back as a hiss over the s, sh and t sounds that tell words apart.
 */
class Resampler(srcRate: Int, dstRate: Int) {
    private val g = gcd(srcRate, dstRate)
    private val up = dstRate / g // output positions repeat after this many samples
    private val down = srcRate / g
    private val same = srcRate == dstRate
    private val ratio = max(1.0, srcRate.toDouble() / dstRate)
    private val half = ceil(ZEROS * ratio).toInt()
    private val taps = 2 * half
    private val phases = min(up, MOST_PHASES)
    private val table = if (same) FloatArray(0) else FloatArray(phases * taps).also { t ->
        val cut = ROLL_OFF / ratio
        for (p in 0 until phases) {
            var sum = 0.0
            for (k in 0 until taps) {
                // How far this input sample lies from the output sample.
                val d = k - half + 1 - p.toDouble() / phases
                val x = d * cut
                val sinc = if (x == 0.0) 1.0 else sin(PI * x) / (PI * x)
                val w = d / half
                val window = if (w <= -1 || w >= 1) 0.0 else 0.42 + 0.5 * cos(PI * w) + 0.08 * cos(2 * PI * w)
                val v = sinc * window
                t[p * taps + k] = v.toFloat()
                sum += v
            }
            for (k in 0 until taps) t[p * taps + k] = (t[p * taps + k] / sum).toFloat()
        }
    }

    // The input still needed, starting with silence so the first output sample has something before it.
    private var held = FloatArray(16_384)
    private var size = if (same) 0 else half - 1
    private var at = 0 // where in [held] the window of the next output sample starts
    private var phase = 0 // between two input samples, in 1/up

    fun push(input: FloatArray, n: Int, out: AudioDecoder.FloatBuffer) {
        if (same) { for (i in 0 until n) out.add(input[i]); return }
        if (size + n > held.size) held = held.copyOf(max(held.size * 2, size + n))
        System.arraycopy(input, 0, held, size, n)
        size += n
        while (at + taps <= size) {
            val row = (if (phases == up) phase else (phase.toLong() * phases / up).toInt()) * taps
            var s = 0f
            for (k in 0 until taps) s += held[at + k] * table[row + k]
            out.add(s)
            phase += down
            at += phase / up
            phase %= up
        }
        val drop = min(at, size)
        if (drop > 0) {
            System.arraycopy(held, drop, held, 0, size - drop)
            size -= drop
            at -= drop
        }
    }

    /** The last few samples, which waited for sound that doesn't come any more. */
    fun finish(out: AudioDecoder.FloatBuffer) { if (!same) push(FloatArray(half), half, out) }

    private companion object {
        const val ZEROS = 16
        const val ROLL_OFF = 0.95
        const val MOST_PHASES = 640
        fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
    }
}
