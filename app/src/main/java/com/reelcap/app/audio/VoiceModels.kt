package com.reelcap.app.audio

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** The voice-separation files for music removal: fetched once, on first use, then kept on the phone. */
object VoiceModels {
    private const val URL_ARCHIVE =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/source-separation-models/sherpa-onnx-spleeter-2stems-fp16.tar.bz2"
    private const val ARCHIVE_BYTES = 35_271_738L
    const val VOCALS = "vocals.fp16.onnx"
    const val ACCOMPANIMENT = "accompaniment.fp16.onnx"

    fun dir(context: Context) = File(context.filesDir, "models/voice")
    fun vocals(context: Context) = File(dir(context), VOCALS)
    fun accompaniment(context: Context) = File(dir(context), ACCOMPANIMENT)
    fun isReady(context: Context) = vocals(context).length() > 1_000_000 && accompaniment(context).length() > 1_000_000

    /** Downloads and unpacks the files if they aren't here yet. [onProgress] runs 0..1. */
    suspend fun ensure(context: Context, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        if (isReady(context)) { onProgress(1f); return@withContext }
        val dir = dir(context).apply { mkdirs() }
        val archive = File(context.cacheDir, "voice-models.tar.bz2")
        try {
            val conn = (URL(URL_ARCHIVE).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
            }
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: ARCHIVE_BYTES
            conn.inputStream.use { input ->
                archive.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    var done = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val r = input.read(buf)
                        if (r < 0) break
                        out.write(buf, 0, r)
                        done += r
                        onProgress((done.toFloat() / total * 0.9f).coerceAtMost(0.9f))
                    }
                }
            }
            TarArchiveInputStream(BZip2CompressorInputStream(archive.inputStream().buffered())).use { tar ->
                while (true) {
                    val e = tar.nextEntry ?: break
                    val name = e.name.substringAfterLast('/')
                    if (e.isDirectory || (name != VOCALS && name != ACCOMPANIMENT)) continue
                    val tmp = File(dir, "$name.part")
                    tmp.outputStream().use { tar.copyTo(it) }
                    if (!tmp.renameTo(File(dir, name))) throw IOException("Couldn't save $name")
                }
            }
            if (!isReady(context)) throw IOException("Setup files were incomplete")
            onProgress(1f)
        } finally {
            archive.delete()
        }
    }
}
