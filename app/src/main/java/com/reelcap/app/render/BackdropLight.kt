package com.reelcap.app.render

import com.reelcap.app.data.Backdrop
import com.reelcap.app.data.BackdropKind

/** How a plain background is lit: its colour behind the person, and at the corners. Used by the video and by the little picture of it in the editor. */
object BackdropLight {
    private val STUDIO_IN = floatArrayOf(0.33f, 0.35f, 0.40f)
    private val STUDIO_OUT = floatArrayOf(0.075f, 0.082f, 0.10f)

    /** Red, green and blue (0..1) in the middle, then at the edge. */
    fun of(b: Backdrop): Pair<FloatArray, FloatArray> {
        if (b.kind != BackdropKind.COLOR) return STUDIO_IN to STUDIO_OUT
        val c = floatArrayOf((b.color shr 16 and 255) / 255f, (b.color shr 8 and 255) / 255f, (b.color and 255) / 255f)
        // White, black and the green of a green screen are asked for exactly as they are.
        if (flat(c)) return c to c
        return FloatArray(3) { (c[it] * 1.04f + 0.03f).coerceAtMost(1f) } to FloatArray(3) { c[it] * 0.78f }
    }

    private fun flat(c: FloatArray): Boolean =
        c.all { it > 0.97f } || c.all { it < 0.03f } || (c[1] > 0.69f && c[0] < 0.2f && c[2] < 0.4f)

    fun argb(c: FloatArray): Int = (255 shl 24) or ((c[0] * 255).toInt() shl 16) or ((c[1] * 255).toInt() shl 8) or (c[2] * 255).toInt()
}
