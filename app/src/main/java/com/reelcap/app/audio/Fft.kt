package com.reelcap.app.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Fourier transform of a fixed length [n], a power of two or a small odd number times one (6144 = 3 x 2048). Keeps its
 * tables and working space, so one of these serves thousands of frames without making garbage; not for several threads.
 */
class Fft(val n: Int) {
    private val m = Integer.lowestOneBit(n)
    private val r = n / m
    private val wr = FloatArray(n) { cos(2 * PI * it / n).toFloat() }
    private val wi = FloatArray(n) { -sin(2 * PI * it / n).toFloat() }
    private val flip = IntArray(m).also { f -> for (i in 1 until m) f[i] = (f[i shr 1] shr 1) or (if (i and 1 == 1) m shr 1 else 0) }
    private val partRe = FloatArray(n)
    private val partIm = FloatArray(n)

    init { require(n > 0 && r <= 15) { "no transform of length $n" } }

    /** In place. The inverse is scaled by 1/n. */
    fun run(re: FloatArray, im: FloatArray, inverse: Boolean = false) {
        // Every r-th sample goes in the same row; each row is transformed by itself, then they are put together.
        for (row in 0 until r) {
            val at = row * m
            for (i in 0 until m) {
                val from = flip[i] * r + row
                partRe[at + i] = re[from]
                // The inverse is the forward transform of the mirrored input, mirrored back.
                partIm[at + i] = if (inverse) -im[from] else im[from]
            }
            powerOfTwo(at)
        }
        if (r == 1) {
            System.arraycopy(partRe, 0, re, 0, n)
            System.arraycopy(partIm, 0, im, 0, n)
        } else for (k in 0 until n) {
            val col = k % m
            var a = 0f
            var b = 0f
            var t = 0
            for (row in 0 until r) {
                val x = partRe[row * m + col]
                val y = partIm[row * m + col]
                a += x * wr[t] - y * wi[t]
                b += x * wi[t] + y * wr[t]
                t += k
                if (t >= n) t -= n
            }
            re[k] = a
            im[k] = b
        }
        if (inverse) {
            val s = 1f / n
            for (i in 0 until n) { re[i] *= s; im[i] *= -s }
        }
    }

    private fun powerOfTwo(at: Int) {
        var half = 1
        while (half < m) {
            val step = n / (2 * half)
            var i = at
            while (i < at + m) {
                var t = 0
                for (k in i until i + half) {
                    val a = partRe[k + half] * wr[t] - partIm[k + half] * wi[t]
                    val b = partRe[k + half] * wi[t] + partIm[k + half] * wr[t]
                    partRe[k + half] = partRe[k] - a
                    partIm[k + half] = partIm[k] - b
                    partRe[k] += a
                    partIm[k] += b
                    t += step
                }
                i += 2 * half
            }
            half *= 2
        }
    }
}
