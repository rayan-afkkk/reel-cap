package com.reelcap.app.render

import android.graphics.Bitmap

/** A small, very soft, slightly darker copy of a picture, for backgrounds. Works on every Android version. */
object SoftBlur {
    private const val LONG_SIDE = 96

    fun of(src: Bitmap): Bitmap? = runCatching {
        val k = LONG_SIDE.toFloat() / maxOf(src.width, src.height)
        val w = (src.width * k).toInt().coerceAtLeast(8)
        val h = (src.height * k).toInt().coerceAtLeast(8)
        val small = Bitmap.createScaledBitmap(src, w, h, true).let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        val out = blur(px, w, h, radius = LONG_SIDE / 14, passes = 3)
        for (i in out.indices) out[i] = shade(out[i], 0.72f)
        Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }.getOrNull()

    private fun shade(c: Int, k: Float): Int =
        (0xFF shl 24) or (((c shr 16 and 0xFF) * k).toInt() shl 16) or (((c shr 8 and 0xFF) * k).toInt() shl 8) or ((c and 0xFF) * k).toInt()

    /** Box blur, [passes] times over: three passes look like a real lens blur. */
    fun blur(src: IntArray, w: Int, h: Int, radius: Int, passes: Int): IntArray {
        var a = src.copyOf()
        var b = IntArray(src.size)
        repeat(passes) {
            line(a, b, w, h, radius, across = true)
            line(b, a, w, h, radius, across = false)
        }
        return a
    }

    private fun line(from: IntArray, to: IntArray, w: Int, h: Int, r: Int, across: Boolean) {
        val n = if (across) w else h
        val lines = if (across) h else w
        val step = if (across) 1 else w
        val win = 2 * r + 1
        for (l in 0 until lines) {
            val start = if (across) l * w else l
            fun at(i: Int) = from[start + i.coerceIn(0, n - 1) * step]
            var sr = 0; var sg = 0; var sb = 0
            for (i in -r..r) { val c = at(i); sr += c shr 16 and 0xFF; sg += c shr 8 and 0xFF; sb += c and 0xFF }
            for (i in 0 until n) {
                to[start + i * step] = (0xFF shl 24) or (sr / win shl 16) or (sg / win shl 8) or (sb / win)
                val add = at(i + r + 1)
                val sub = at(i - r)
                sr += (add shr 16 and 0xFF) - (sub shr 16 and 0xFF)
                sg += (add shr 8 and 0xFF) - (sub shr 8 and 0xFF)
                sb += (add and 0xFF) - (sub and 0xFF)
            }
        }
    }
}
