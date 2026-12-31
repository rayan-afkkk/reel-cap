package com.reelcap.app.render

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One look at a small copy of a frame: its colours (three numbers 0..1 per block) and how much of each block is the person. */
class PersonLook(val rgb: FloatArray, val person: FloatArray)

/**
 * What never moves in a shot, and whether it goes with the person. A stack of books on the desk is a person to the finder
 * in one frame and a wall in the next; what stands still gets one answer for the whole shot, from a few looks spread over it.
 */
class StillParts internal constructor(internal val mean: FloatArray, internal val answer: FloatArray, internal val weight: FloatArray) {
    companion object {
        private const val QUIET = 0.02f
        private const val NEAR = 2
        /** Undecided patches narrower than this are the edge of somebody who sways, not a thing. */
        private const val THICK = 4

        /** From [looks] at blocks of [w] x [h]. Null when nothing can be said, as with a camera in the hand. */
        fun of(w: Int, h: Int, looks: List<PersonLook>): StillParts? {
            if (looks.size < 4) return null
            val size = w * h
            val n = looks.size.toFloat()
            val mean = FloatArray(size * 3)
            val usual = FloatArray(size)
            for (l in looks) {
                for (i in mean.indices) mean[i] += l.rgb[i] / n
                for (i in usual.indices) usual[i] += l.person[i] / n
            }
            val moved = FloatArray(size)
            for (i in 0 until size) {
                var most = 0f
                for (c in 0..2) {
                    var v = 0f
                    for (l in looks) { val d = l.rgb[i * 3 + c] - mean[i * 3 + c]; v += d * d }
                    if (v > most) most = v
                }
                moved[i] = sqrt(most / n)
            }
            val blur = Blur(w, h)
            val a = FloatArray(size)
            blur.box(moved, a, NEAR, NEAR)
            val still = BooleanArray(size) { a[it] < QUIET }
            if (still.count { it } < size / 20) return null
            // Undecided and still: only where it is a whole patch.
            val open = FloatArray(size) { if (still[it] && usual[it] in 0.08f..0.92f) 1f else 0f }
            blur.box(open, a, THICK, THICK)
            val core = FloatArray(size) { if (a[it] > 0.9999f) 1f else 0f }
            blur.box(core, a, THICK + 1, THICK + 1)
            val use = FloatArray(size) { i -> if (still[i] && (open[i] == 0f || a[i] > 1e-4f)) 1f else 0f }
            // Softly in from its own edge.
            blur.box(use, a, 1, 1)
            for (i in 0 until size) use[i] = if (a[i] > 0.9999f) 1f else 0f
            blur.box(use, a, 1, 1)
            val answer = FloatArray(size) { if (usual[it] > 0.5f) 1f else 0f }
            val soft = FloatArray(size)
            blur.box(answer, soft, 1, 1)
            return StillParts(mean, soft, a.copyOf())
        }
    }
}

/**
 * Turns what the person finder says about a small copy of a frame ([w] x [h] blocks) into something the video can be cut
 * out with: how much of each block is the person, and the colours of the person and of the room around each block, so
 * nothing of the old room is left in the edge. Plain arithmetic, so it can be tested without a phone.
 */
class PersonMask(val w: Int, val h: Int, private val still: StillParts? = null) {
    val size = w * h
    /** How much of each block is the person, 0..1, steadied over time. */
    val person = FloatArray(size)

    /** Half as many blocks each way: the colour the person has near each one, then the colour of the room there. Four bytes each. */
    val tintW = w / 2
    val tintH = h / 2
    val own = ByteArray(tintW * tintH * 4)
    val around = ByteArray(tintW * tintH * 4)

    /** The room out of focus, see [blurRoom]. */
    val roomW = w / 4
    val roomH = h / 4
    val room = ByteArray(roomW * roomH * 4)

    /** The part of the picture the person takes up. */
    fun share(): Float = person.sum() / size

    private var started = false
    private val fresh = FloatArray(size)
    private val last = FloatArray(size * 3)
    private val label = IntArray(size)
    private val stack = IntArray(size)
    private val a = FloatArray(size)
    private val b = FloatArray(size)
    private val blur = Blur(w, h)

    /** [found] is the finder's answer, for this frame or one just before it; [rgb] are the colours of this frame. */
    fun update(found: FloatArray, rgb: FloatArray) {
        if (still == null) System.arraycopy(found, 0, fresh, 0, size) else {
            // As long as a place looks the way it always does, the answer for the whole shot counts.
            apart(rgb, still.mean, a)
            blur.box(a, b, 2, 2)
            for (i in 0 until size) {
                val k = still.weight[i] * (1f - step(b[i], 0.03f, 0.06f))
                fresh[i] = found[i] * (1f - k) + still.answer[i] * k
            }
        }
        clean(fresh)
        var change = 0f
        for (i in 0 until size) change += abs(fresh[i] - person[i])
        if (!started || change / size > NEW_SHOT) System.arraycopy(fresh, 0, person, 0, size) else {
            // A little of the last frame keeps the edge from shimmering, but not where something moves: it would leave a ghost.
            apart(rgb, last, a)
            blur.box(a, b, 2, 2)
            for (i in 0 until size) {
                val keep = STEADY * (1f - step(b[i], 0.012f, 0.04f))
                person[i] = fresh[i] * (1f - keep) + person[i] * keep
            }
        }
        System.arraycopy(rgb, 0, last, 0, last.size)
        started = true
    }

    private fun apart(x: FloatArray, y: FloatArray, out: FloatArray) {
        for (i in 0 until size) {
            val o = i * 3
            out[i] = maxOf(abs(x[o] - y[o]), abs(x[o + 1] - y[o + 1]), abs(x[o + 2] - y[o + 2]))
        }
    }

    private val smallest = size * 15 / 10_000

    /** Takes out loose bits of wall or plants, and the haze around them. */
    private fun clean(m: FloatArray) {
        label.fill(0)
        var count = 0
        var best = 0
        var bestSize = 0
        val good = ArrayList<Int>()
        for (start in 0 until size) {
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
                val x = i % w
                if (x > 0) top = visit(m, i - 1, count, top)
                if (x < w - 1) top = visit(m, i + 1, count, top)
                if (i >= w) top = visit(m, i - w, count, top)
                if (i < size - w) top = visit(m, i + w, count, top)
            }
            if (n >= smallest && sure / n >= SURE) good += count
            if (n > bestSize) { bestSize = n; best = count }
        }
        if (count == 0) return
        // The biggest piece is the person, however unsure.
        if (best !in good) good += best
        val keep = BooleanArray(count + 1).also { k -> good.forEach { k[it] = true } }
        for (i in 0 until size) a[i] = if (label[i] != 0 && keep[label[i]]) 1f else 0f
        blur.box(a, b, NEAR, NEAR)
        for (i in 0 until size) if (b[i] <= 1e-5f) m[i] = 0f
    }

    private fun visit(m: FloatArray, i: Int, n: Int, top: Int): Int {
        if (m[i] <= 0.5f || label[i] != 0) return top
        label[i] = n
        stack[top] = i
        return top + 1
    }

    /** The smallest rectangle with all of the person in it, in blocks: left, top, right, bottom. Null when there is nobody. */
    fun bounds(): IntArray? {
        var l = w; var t = h; var r = -1; var bt = -1
        for (y in 0 until h) for (x in 0 until w) if (person[y * w + x] > 0.05f) {
            if (x < l) l = x
            if (x > r) r = x
            if (y < t) t = y
            bt = y
        }
        return if (r < 0) null else intArrayOf(l, t, r + 1, bt + 1)
    }

    private val tint = Array(8) { FloatArray(tintW * tintH) }
    private val wide = Array(8) { FloatArray(tintW * tintH) }
    private val tintBlur = Blur(tintW, tintH)

    /** Works out [own] and [around] for the frame [rgb]. */
    fun tints(rgb: FloatArray) {
        for (s in tint) s.fill(0f)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val o = (y / 2) * tintW + x / 2
            // Only what is clearly the person, and clearly not, says anything about their colours.
            val p = step(person[i], 0.5f, 1f)
            val q = step(1f - person[i], 0.5f, 1f)
            for (c in 0..2) { val v = rgb[i * 3 + c]; tint[c][o] += v * p; tint[4 + c][o] += v * q }
            tint[3][o] += p
            tint[7][o] += q
        }
        for (k in tint.indices) {
            repeat(2) { tintBlur.box(tint[k], wide[k], CLOSE, CLOSE); System.arraycopy(wide[k], 0, tint[k], 0, tint[k].size) }
            // Further in there is none of the other to see close by, so a wider view fills in.
            repeat(2) { tintBlur.box(wide[k], wide[k], FAR, FAR) }
        }
        for (i in 0 until tintW * tintH) {
            for (side in 0..1) {
                val k = side * 4
                val out = if (side == 0) own else around
                val sum = tint[k + 3][i] + wide[k + 3][i] * 0.05f + 1e-5f
                for (c in 0..2) out[i * 4 + c] = byte((tint[k + c][i] + wide[k + c][i] * 0.05f) / sum)
                out[i * 4 + 3] = -1
            }
        }
    }

    private val soft = Array(4) { FloatArray(roomW * roomH) }
    private val roomBlur = Blur(roomW, roomH)

    /**
     * Fills [room] with the room behind the person, blurred, as red, green, blue and full opacity. The person is left out
     * of it, or their colours would glow around them.
     */
    fun blurRoom(rgb: FloatArray) {
        var ar = 0f; var ag = 0f; var ab = 0f; var aw = 0f
        for (y in 0 until roomH) for (x in 0 until roomW) {
            var r = 0f; var g = 0f; var bl = 0f; var k = 0f
            for (dy in 0..3) for (dx in 0..3) {
                val i = (y * 4 + dy) * w + x * 4 + dx
                val v = (1f - person[i]).let { it * it * it }
                r += rgb[i * 3] * v; g += rgb[i * 3 + 1] * v; bl += rgb[i * 3 + 2] * v; k += v
            }
            val o = y * roomW + x
            soft[0][o] = r; soft[1][o] = g; soft[2][o] = bl; soft[3][o] = k
            ar += r; ag += g; ab += bl; aw += k
        }
        val far = (BLUR * sqrt(roomW * roomH.toFloat())).roundToInt().coerceAtLeast(1)
        for (s in soft) repeat(3) { roomBlur.box(s, s, far, far) }
        val all = if (aw > 1f) 1f / aw else 0f
        for (i in 0 until roomW * roomH) {
            // Far behind the person there is nothing to see: the colour of the room as a whole fills in.
            val k = soft[3][i] + 0.004f
            room[i * 4] = byte((soft[0][i] + ar * all * 0.004f) / k)
            room[i * 4 + 1] = byte((soft[1][i] + ag * all * 0.004f) / k)
            room[i * 4 + 2] = byte((soft[2][i] + ab * all * 0.004f) / k)
            room[i * 4 + 3] = -1
        }
    }

    private fun byte(v: Float): Byte = (v * 255f).roundToInt().coerceIn(0, 255).toByte()

    companion object {
        // Where the cut-out goes from nothing to all of the person; the shaders use the same.
        const val FROM = 0.1f
        const val TO = 0.9f

        private const val STEADY = 0.3f
        private const val NEW_SHOT = 0.12f
        /** A loose piece counts as the person's too (a hand, when the arm is out of the picture) from this average on. */
        private const val SURE = 0.86f
        private const val NEAR = 4
        private const val CLOSE = 3
        private const val FAR = 12
        private const val BLUR = 0.035f

        /** Blocks in a look at one frame, and in the closer ones that decide about [StillParts]. */
        private const val BLOCKS = 288 * 512
        private const val CLOSER = 384 * 672

        /** The size to look at a frame of [aspect] at: its own shape, in steps the finder can work with. */
        fun blocks(aspect: Float, closer: Boolean = false): Pair<Int, Int> {
            val all = if (closer) CLOSER else BLOCKS
            fun side(v: Double) = (v / 32).roundToInt().coerceIn(6, 28) * 32
            return side(sqrt(all.toDouble() * aspect)) to side(sqrt(all.toDouble() / aspect))
        }

        internal fun step(v: Float, from: Float, to: Float): Float {
            val x = ((v - from) / (to - from)).coerceIn(0f, 1f)
            return x * x * (3f - 2f * x)
        }

        /** [src] of [w] x [h] blocks as [toW] x [toH] of them. */
        fun resize(src: FloatArray, w: Int, h: Int, toW: Int, toH: Int): FloatArray {
            if (w == toW && h == toH) return src.copyOf()
            val out = FloatArray(toW * toH)
            for (y in 0 until toH) {
                val fy = ((y + 0.5f) * h / toH - 0.5f).coerceIn(0f, h - 1f)
                val y0 = fy.toInt(); val y1 = minOf(y0 + 1, h - 1); val ky = fy - y0
                for (x in 0 until toW) {
                    val fx = ((x + 0.5f) * w / toW - 0.5f).coerceIn(0f, w - 1f)
                    val x0 = fx.toInt(); val x1 = minOf(x0 + 1, w - 1); val kx = fx - x0
                    val top = src[y0 * w + x0] * (1 - kx) + src[y0 * w + x1] * kx
                    val low = src[y1 * w + x0] * (1 - kx) + src[y1 * w + x1] * kx
                    out[y * toW + x] = top * (1 - ky) + low * ky
                }
            }
            return out
        }
    }
}

/** Averages over a window around each of [w] x [h] blocks; past the edge the last block goes on. */
internal class Blur(private val w: Int, private val h: Int) {
    private val line = FloatArray(w * h)
    private val sum = FloatArray(w)

    /** [src] and [dst] may be the same. */
    fun box(src: FloatArray, dst: FloatArray, rx: Int, ry: Int) {
        val kx = 1f / (2 * rx + 1)
        for (y in 0 until h) {
            val row = y * w
            var s = src[row] * (rx + 1)
            for (x in 1..rx) s += src[row + minOf(x, w - 1)]
            for (x in 0 until w) {
                line[row + x] = s * kx
                s += src[row + minOf(x + rx + 1, w - 1)] - src[row + maxOf(x - rx, 0)]
            }
        }
        // Row by row here too: jumping down the columns is slow.
        val ky = 1f / (2 * ry + 1)
        for (x in 0 until w) sum[x] = line[x] * (ry + 1)
        for (y in 1..ry) { val row = minOf(y, h - 1) * w; for (x in 0 until w) sum[x] += line[row + x] }
        for (y in 0 until h) {
            val row = y * w
            val next = minOf(y + ry + 1, h - 1) * w
            val gone = maxOf(y - ry, 0) * w
            for (x in 0 until w) {
                dst[row + x] = sum[x] * ky
                sum[x] += line[next + x] - line[gone + x]
            }
        }
    }
}
