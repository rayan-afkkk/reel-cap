package com.reelcap.app.data

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Fetches a file a feature needs once, the first time it is used. Call it off the main thread. */
object SetupFile {
    /**
     * Downloads [url] into [out], which is there only once all of it arrived. [bytes] is about how big it is; with [sha256]
     * it must be exactly that file. [onProgress] runs 0..1.
     */
    suspend fun fetch(url: String, out: File, bytes: Long, sha256: String? = null, onProgress: (Float) -> Unit) {
        out.parentFile?.mkdirs()
        val part = File(out.parentFile, out.name + ".part")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
        }
        try {
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
            val length = conn.contentLengthLong
            val total = length.takeIf { it > 0 } ?: bytes
            val hash = MessageDigest.getInstance("SHA-256")
            var done = 0L
            conn.inputStream.use { input ->
                part.outputStream().use { file ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val r = input.read(buf)
                        if (r < 0) break
                        file.write(buf, 0, r)
                        hash.update(buf, 0, r)
                        done += r
                        onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
            if (length > 0 && done < length) throw IOException("The download was cut off")
            if (sha256 != null && hash.digest().joinToString("") { "%02x".format(it) } != sha256) throw IOException("The download isn't the right file")
            if (!part.renameTo(out)) throw IOException("Couldn't save ${out.name}")
        } finally {
            conn.disconnect()
            part.delete()
        }
    }
}
