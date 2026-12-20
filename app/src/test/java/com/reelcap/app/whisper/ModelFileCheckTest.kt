package com.reelcap.app.whisper

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile

class ModelFileCheckTest {
    /** A sparse file of [size] bytes that starts with [head], so the test writes almost nothing to disk. */
    private fun file(head: ByteArray, size: Long): File = File.createTempFile("model", ".bin").apply {
        deleteOnExit()
        RandomAccessFile(this, "rw").use { it.write(head); it.setLength(size) }
    }

    private val ggml = byteArrayOf(0x6c, 0x6d, 0x67, 0x67)

    @Test fun aCompleteCaptionEngineFilePasses() {
        assertTrue(ModelManager.looksValid(file(ggml, WhisperModel.TINY.approxBytes), WhisperModel.TINY))
    }

    @Test fun aWifiSignInPageIsRejected() {
        val html = "<!DOCTYPE html><html>Sign in to Wi-Fi</html>".toByteArray()
        assertFalse(ModelManager.looksValid(file(html, WhisperModel.TINY.approxBytes), WhisperModel.TINY))
    }

    @Test fun aCutOffDownloadIsRejected() {
        assertFalse(ModelManager.looksValid(file(ggml, 4_000_000), WhisperModel.TINY))
        assertFalse(ModelManager.looksValid(File("/no/such/file"), WhisperModel.TINY))
    }
}
