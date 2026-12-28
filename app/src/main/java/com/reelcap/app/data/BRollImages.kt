package com.reelcap.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import java.io.File
import kotlin.math.max

/** Photo decoding for B-roll: software bitmaps (drawable on any Canvas), EXIF-rotated on API 28+. */
object BRollImages {

    fun decode(file: File, maxSide: Int): Bitmap? = try {
        if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val longest = max(info.size.width, info.size.height)
                if (longest > maxSide) {
                    val s = maxSide.toFloat() / longest
                    decoder.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
                }
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    /** Cut out, like most logos: a good part of the edge can be seen through. */
    fun seeThrough(b: Bitmap): Boolean {
        if (!b.hasAlpha()) return false
        var open = 0
        var all = 0
        for (x in 0 until b.width) for (y in intArrayOf(0, b.height - 1)) { all++; if (b.getPixel(x, y) ushr 24 < 128) open++ }
        for (y in 0 until b.height) for (x in intArrayOf(0, b.width - 1)) { all++; if (b.getPixel(x, y) ushr 24 < 128) open++ }
        return open * 4 > all
    }

    fun size(file: File): Pair<Int, Int> = try {
        if (Build.VERSION.SDK_INT >= 28) {
            var w = 0
            var h = 0
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                w = info.size.width; h = info.size.height
                decoder.setTargetSize(1, 1)
            }
            w to h
        } else {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, o)
            o.outWidth to o.outHeight
        }
    } catch (_: Exception) {
        0 to 0
    }
}
