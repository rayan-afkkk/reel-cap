package com.reelcap.app.render

import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Turns what the person finder says about a small copy of a frame into something the video can be cut out with.
 * Plain arithmetic on [N] x [N] squares, so it can be tested without a phone.
 *
 * The finder only answers for 256 x 256 blocks, far too coarse for hair or a collar. So per block it isn't the answer
 * itself that is used, but how that answer follows the colours around it ([fit]): four numbers that say how much each of
 * red, green and blue speaks for the person here. Applied to the full picture, the edge lands on the real edge.
 */
class PersonMask {
    /** How sure it is that each block is the person, 0..1, steadied over time. */
    val person = FloatArray(SIZE)

    /** Per block: weights for red, green and blue, and an offset. Person = r*R + g*G + b*B + offset. */
    val fit = FloatArray(SIZE * 4)

    /** The part of the picture the person takes up. */
    fun share(): Float = person.sum() / SIZE

    private var started = false
    private val fresh = FloatArray(SIZE)
    private val label = IntArray(SIZE)
    private val stack = IntArray(SIZE)
    private val a = FloatArray(SIZE)
    private val b = FloatArray(SIZE)
    private val sums = Array(13) { FloatArray(SIZE) }

    /** [scores] is the finder's answer: [CLASSES] numbers per block, the first for the background. */
    fun update(scores: FloatArray) {
        var change = 0f
        for (i in 0 until SIZE) {
            val at = i * CLASSES
            var top = scores[at]
            for (c in 1 until CLASSES) if (scores[at + c] > top) top = scores[at + c]
            var sum = 0f
            for (c in 0 until CLASSES) sum += exp(scores[at + c] - top)
            fresh[i] = 1f - exp(scores[at] - top) / sum
        }
        clean(fresh)
        for (i in 0 until SIZE) change += kotlin.math.abs(fresh[i] - person[i])
        // A little of the last frame keeps the edge from shimmering; on a new shot it would leave a ghost.
        val keep = if (!started || change / SIZE > NEW_SHOT) 0f else STEADY
        for (i in 0 until SIZE) person[i] = fresh[i] * (1 - keep) + person[i] * keep
        started = true
    }

    /** Takes out patches of wall or furniture it wasn't sure about, and the haze around them. */
    private fun clean(m: FloatArray) {
        label.fill(0)
        var count = 0
        var best = 0
        var bestSize = 0
        val good = ArrayList<Int>()
        for (start in 0 until SIZE) {
            if (m[start] <= 0.5f || label[start] != 0) continue
            count++
            var n = 0
            var sure = 0f
            var top = 0
            stack[top++] = start
            label[start] = count
            while (top > 0) {
                val i = stack[--top]
                n++
                sure += m[i]
                val x = i % N
                if (x > 0) top = visit(m, i - 1, count, top)
                if (x < N - 1) top = visit(m, i + 1, count, top)
                if (i >= N) top = visit(m, i - N, count, top)
                if (i < SIZE - N) top = visit(m, i + N, count, top)
            }
            if (n < SMALLEST) continue
            if (sure / n >= SURE) good += count
            if (n > bestSize) { bestSize = n; best = count }
        }
        if (count == 0) return
        // Nobody it is sure about: whatever is biggest is the best guess.
        if (good.isEmpty() && best != 0) good += best
        val keep = BooleanArray(count + 1).also { k -> good.forEach { k[it] = true } }
        for (i in 0 until SIZE) a[i] = if (label[i] != 0 && keep[label[i]]) 1f else 0f
        box(a, b, NEAR, NEAR)
        for (i in 0 until SIZE) if (b[i] <= 0f) m[i] = 0f
    }

    private fun visit(m: FloatArray, i: Int, n: Int, top: Int): Int {
        if (m[i] <= 0.5f || label[i] != 0) return top
        label[i] = n
        stack[top] = i
        return top + 1
    }

    /** Works out [fit] for the frame [rgb] (three numbers 0..1 per block). */
    fun fit(rgb: FloatArray) {
        // Averages of: r g b, p, rp gp bp, rr rg rb gg gb bb.
        for (i in 0 until SIZE) {
            val r = rgb[i * 3]; val g = rgb[i * 3 + 1]; val bl = rgb[i * 3 + 2]; val p = person[i]
            sums[0][i] = r; sums[1][i] = g; sums[2][i] = bl; sums[3][i] = p
            sums[4][i] = r * p; sums[5][i] = g * p; sums[6][i] = bl * p
            sums[7][i] = r * r; sums[8][i] = r * g; sums[9][i] = r * bl
            sums[10][i] = g * g; sums[11][i] = g * bl; sums[12][i] = bl * bl
        }
        for (s in sums) { box(s, a, WINDOW, WINDOW); System.arraycopy(a, 0, s, 0, SIZE) }
        for (i in 0 until SIZE) {
            val r = sums[0][i]; val g = sums[1][i]; val bl = sums[2][i]; val p = sums[3][i]
            val cr = sums[4][i] - r * p; val cg = sums[5][i] - g * p; val cb = sums[6][i] - bl * p
            val rr = sums[7][i] - r * r + SOFT; val rg = sums[8][i] - r * g; val rb = sums[9][i] - r * bl
            val gg = sums[10][i] - g * g + SOFT; val gb = sums[11][i] - g * bl; val bb = sums[12][i] - bl * bl + SOFT
            // The 3 x 3 inverse, written out.
            val i00 = gg * bb - gb * gb; val i01 = rb * gb - rg * bb; val i02 = rg * gb - rb * gg
            val det = rr * i00 + rg * i01 + rb * i02
            val k = if (det > 1e-14f) 1f / det else 0f
            val i11 = rr * bb - rb * rb; val i12 = rg * rb - rr * gb; val i22 = rr * gg - rg * rg
            val ar = (i00 * cr + i01 * cg + i02 * cb) * k
            val ag = (i01 * cr + i11 * cg + i12 * cb) * k
            val ab = (i02 * cr + i12 * cg + i22 * cb) * k
            sums[4][i] = ar; sums[5][i] = ag; sums[6][i] = ab; sums[7][i] = p - ar * r - ag * g - ab * bl
        }
        for (c in 0 until 4) {
            box(sums[4 + c], a, WINDOW, WINDOW)
            for (i in 0 until SIZE) fit[i * 4 + c] = a[i]
        }
    }

    private val soft = Array(4) { FloatArray(BACK * BACK) }
    private val softA = FloatArray(BACK * BACK)

    /**
     * The room behind the person, blurred, as [BACK] x [BACK] pixels of red, green, blue and full opacity in [out].
     * The person is left out of it, or their colours would glow around them. [aspect] is the frame's width over height.
     */
    fun blurredRoom(rgb: FloatArray, aspect: Float, out: ByteArray) {
        val f = N / BACK
        var ar = 0f; var ag = 0f; var ab = 0f; var aw = 0f
        for (y in 0 until BACK) for (x in 0 until BACK) {
            var r = 0f; var g = 0f; var bl = 0f; var w = 0f
            for (dy in 0 until f) for (dx in 0 until f) {
                val i = (y * f + dy) * N + x * f + dx
                val k = (1f - person[i]).let { it * it * it }
                r += rgb[i * 3] * k; g += rgb[i * 3 + 1] * k; bl += rgb[i * 3 + 2] * k; w += k
            }
            val o = y * BACK + x
            soft[0][o] = r; soft[1][o] = g; soft[2][o] = bl; soft[3][o] = w
            ar += r; ag += g; ab += bl; aw += w
        }
        val rx = (BLUR / sqrt(aspect)).roundToInt().coerceIn(1, 12)
        val ry = (BLUR * sqrt(aspect)).roundToInt().coerceIn(1, 12)
        for (s in soft) repeat(3) { boxOf(s, softA, BACK, rx, ry); System.arraycopy(softA, 0, s, 0, softA.size) }
        val all = if (aw > 1f) 1f / aw else 0f
        for (i in 0 until BACK * BACK) {
            // Far behind the person there is nothing to see: the colour of the room as a whole fills in.
            val w = soft[3][i] + 0.004f
            out[i * 4] = byte((soft[0][i] + ar * all * 0.004f) / w)
            out[i * 4 + 1] = byte((soft[1][i] + ag * all * 0.004f) / w)
            out[i * 4 + 2] = byte((soft[2][i] + ab * all * 0.004f) / w)
            out[i * 4 + 3] = -1
        }
    }

    private fun byte(v: Float): Byte = (v * 255f).roundToInt().coerceIn(0, 255).toByte()

    private fun box(src: FloatArray, dst: FloatArray, rx: Int, ry: Int) = boxOf(src, dst, N, rx, ry)

    private val line = FloatArray(SIZE)

    /** The average over a window around each block; past the edge the last block goes on. */
    private fun boxOf(src: FloatArray, dst: FloatArray, n: Int, rx: Int, ry: Int) {
        val kx = 1f / (2 * rx + 1)
        for (y in 0 until n) {
            val row = y * n
            var s = src[row] * (rx + 1)
            for (x in 1..rx) s += src[row + minOf(x, n - 1)]
            for (x in 0 until n) {
                line[row + x] = s * kx
                s += src[row + minOf(x + rx + 1, n - 1)] - src[row + maxOf(x - rx, 0)]
            }
        }
        val ky = 1f / (2 * ry + 1)
        for (x in 0 until n) {
            var s = line[x] * (ry + 1)
            for (y in 1..ry) s += line[minOf(y, n - 1) * n + x]
            for (y in 0 until n) {
                dst[y * n + x] = s * ky
                s += line[minOf(y + ry + 1, n - 1) * n + x] - line[maxOf(y - ry, 0) * n + x]
            }
        }
    }

    companion object {
        /** The side of the square the finder looks at. */
        const val N = 256
        const val SIZE = N * N
        /** Background, hair, body, face, clothes, things the person wears or holds. */
        const val CLASSES = 6
        /** The side of the blurred room. */
        const val BACK = 128

        // Where the cut-out goes from nothing to all of the person; the shader uses the same.
        const val FROM = 0.3f
        const val TO = 0.8f

        private const val WINDOW = 2
        private const val SOFT = 1e-3f
        private const val STEADY = 0.4f
        private const val NEW_SHOT = 0.12f
        /** A patch counts as a person from this average on; walls and chairs it took for one come in lower. */
        private const val SURE = 0.86f
        private const val SMALLEST = 60
        private const val NEAR = 4
        private const val BLUR = 4.5f
    }
}
