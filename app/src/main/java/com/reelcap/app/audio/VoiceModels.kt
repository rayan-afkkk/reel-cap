package com.reelcap.app.audio

import android.content.Context
import com.reelcap.app.data.SetupFile
import com.reelcap.app.data.UserFacingException
import com.reelcap.app.update.Live
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** The file that tells voice from music, for music removal: fetched once, on first use, then kept on the phone. */
object VoiceModels {
    // One fixed revision: what is downloaded is exactly what was tested.
    private const val ADDRESS = "https://huggingface.co/seanghay/uvr_models/resolve/6f4fc0cfb0717c9033ffed12471a53008f145b20/UVR_MDXNET_9482.onnx"
    private const val BYTES = 29_704_436L
    private const val SHA256 = "f4f365207c56deb115bceedff3ad8fe98a751c745f9e370cecec6226b8b47184"

    private fun dir(context: Context) = File(context.filesDir, "models/voice")

    fun file(context: Context) = File(dir(context), "voice2.onnx")
    fun isReady(context: Context) = file(context).length() == BYTES

    /** Downloads the file if it isn't here yet. [onProgress] runs 0..1. */
    suspend fun ensure(context: Context, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        if (!isReady(context)) {
            val dir = dir(context).apply { mkdirs() }
            if (dir.usableSpace in 1 until BYTES + 60L * 1024 * 1024) {
                throw UserFacingException("Your phone needs about ${(BYTES / 1_000_000 + 60) / 10 * 10} MB free to remove music. Free up some space and try again.")
            }
            SetupFile.fetch(Live.current.links.safeVoiceSetup ?: ADDRESS, file(context), BYTES, SHA256, onProgress)
            // What the older versions of Edio used.
            for (old in OLD) File(dir, old).delete()
        }
        onProgress(1f)
    }

    private val OLD = listOf("vocals.fp16.onnx", "accompaniment.fp16.onnx")
}
