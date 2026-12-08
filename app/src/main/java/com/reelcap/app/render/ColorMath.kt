package com.reelcap.app.render

import com.reelcap.app.data.ColorFilterKind
import com.reelcap.app.data.ColorGrade

/**
 * Builds the color matrix for a [ColorGrade]. One source of truth for the preview (Android
 * ColorMatrix) and export (Media3 RgbMatrix), so both look the same.
 *
 * Matrices are 4x5 row-major like android.graphics.ColorMatrix, with offsets in 0..1 units.
 */
object ColorMath {
    private const val LR = 0.2126f
    private const val LG = 0.7152f
    private const val LB = 0.0722f

    fun identity() = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    private fun saturation(s: Float): FloatArray {
        val i = 1f - s
        return floatArrayOf(
            LR * i + s, LG * i, LB * i, 0f, 0f,
            LR * i, LG * i + s, LB * i, 0f, 0f,
            LR * i, LG * i, LB * i + s, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    private fun contrast(c: Float): FloatArray {
        val o = 0.5f * (1f - c)
        return floatArrayOf(
            c, 0f, 0f, 0f, o,
            0f, c, 0f, 0f, o,
            0f, 0f, c, 0f, o,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    private fun scale(r: Float, g: Float, b: Float, offset: Float = 0f) = floatArrayOf(
        r, 0f, 0f, 0f, offset,
        0f, g, 0f, 0f, offset,
        0f, 0f, b, 0f, offset,
        0f, 0f, 0f, 1f, 0f,
    )

    /** Result applies [a] first, then [b]. */
    private fun then(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (r in 0 until 4) {
            for (c in 0 until 5) {
                var v = if (c == 4) b[r * 5 + 4] else 0f
                for (k in 0 until 4) v += b[r * 5 + k] * a[k * 5 + c]
                out[r * 5 + c] = v
            }
        }
        return out
    }

    private fun chain(vararg m: FloatArray) = m.fold(identity()) { acc, x -> then(acc, x) }

    private fun lerp(a: FloatArray, b: FloatArray, t: Float) = FloatArray(20) { a[it] + (b[it] - a[it]) * t }

    fun preset(kind: ColorFilterKind): FloatArray = when (kind) {
        ColorFilterKind.NONE -> identity()
        ColorFilterKind.VIVID -> chain(saturation(1.4f), contrast(1.12f))
        ColorFilterKind.WARM -> chain(scale(1.08f, 1.01f, 0.88f), saturation(1.08f))
        ColorFilterKind.COOL -> chain(scale(0.92f, 1.0f, 1.1f), saturation(0.96f))
        ColorFilterKind.GOLDEN -> chain(scale(1.1f, 1.03f, 0.8f, 0.015f), contrast(1.05f), saturation(1.1f))
        ColorFilterKind.CINEMA -> chain(contrast(1.18f), saturation(0.82f), scale(1.04f, 1.0f, 0.97f, -0.015f))
        ColorFilterKind.FADE -> chain(contrast(0.82f), saturation(0.85f), scale(1f, 1f, 1f, 0.05f))
        ColorFilterKind.MATTE -> chain(contrast(0.9f), saturation(0.7f), scale(1.02f, 1.0f, 0.97f, 0.03f))
        ColorFilterKind.MONO -> chain(saturation(0f), contrast(1.08f))
        ColorFilterKind.NOIR -> chain(saturation(0f), contrast(1.45f), scale(1f, 1f, 1f, -0.03f))
    }

    fun matrix(g: ColorGrade): FloatArray {
        val base = lerp(identity(), preset(g.filter), g.intensity.coerceIn(0f, 1f))
        val w = g.warmth.coerceIn(-1f, 1f)
        return chain(
            base,
            scale(1f + 0.12f * w, 1f + 0.02f * w, 1f - 0.14f * w),
            saturation(1f + g.saturation.coerceIn(-1f, 1f)),
            contrast(1f + 0.4f * g.contrast.coerceIn(-1f, 1f)),
            scale(1f, 1f, 1f, 0.16f * g.brightness.coerceIn(-1f, 1f)),
        )
    }

    /** For android.graphics.ColorMatrix / Compose ColorMatrix: offsets in 0..255. */
    fun forAndroid(m: FloatArray): FloatArray = m.copyOf().also { for (r in 0 until 4) it[r * 5 + 4] *= 255f }

    /** For Media3 RgbMatrix: 4x4 column-major, applied to (r, g, b, 1); the 4th column holds offsets. */
    fun forMedia3(m: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (r in 0 until 3) {
            for (c in 0 until 3) out[c * 4 + r] = m[r * 5 + c]
            out[12 + r] = m[r * 5 + 4]
        }
        out[15] = 1f
        return out
    }
}
