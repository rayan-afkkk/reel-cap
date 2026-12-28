package com.reelcap.app.render

import android.content.Context
import com.reelcap.app.data.SetupFile
import com.reelcap.app.data.UserFacingException
import com.reelcap.app.update.Live
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** The file that finds the person in a picture: fetched once, the first time a background is changed, then kept on the phone. */
object PersonModel {
    private const val URL_BUILT_IN =
        "https://storage.googleapis.com/mediapipe-models/image_segmenter/selfie_multiclass_256x256/float32/1/selfie_multiclass_256x256.tflite"
    private const val BYTES = 16_371_837L
    private const val SHA_256 = "c6748b1253a99067ef71f7e26ca71096cd449baefa8f101900ea23016507e0e0"

    fun file(context: Context) = File(context.filesDir, "models/person/people.tflite")
    fun isReady(context: Context) = file(context).length() > 1_000_000

    suspend fun ensure(context: Context, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        if (isReady(context)) return@withContext
        val out = file(context)
        out.parentFile?.mkdirs()
        if ((out.parentFile?.usableSpace ?: 0L) in 1 until 60L * 1024 * 1024) {
            throw UserFacingException("Your phone needs about 60 MB free to change the background. Free up some space and try again.")
        }
        val moved = Live.current.links.safePersonSetup
        SetupFile.fetch(moved ?: URL_BUILT_IN, out, BYTES, if (moved == null) SHA_256 else null, onProgress)
    }
}
