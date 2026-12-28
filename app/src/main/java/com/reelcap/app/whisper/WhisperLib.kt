package com.reelcap.app.whisper

/**
 * What the phone's processor can do. From about 2018 on they multiply small numbers several times faster, with
 * instructions that older ones don't know and stop the app on.
 */
internal object Cores {
    fun fast(): Boolean = try {
        "arm64-v8a" in android.os.Build.SUPPORTED_64_BIT_ABIS && android.os.Process.is64Bit() && fast(java.io.File("/proc/cpuinfo").readText())
    } catch (e: Exception) {
        false
    }

    /** Every core has to have them: work moves between the large and the small ones. */
    fun fast(cpuinfo: String): Boolean {
        val cores = cpuinfo.lineSequence().filter { it.startsWith("Features") }.map { it.substringAfter(':').trim().split(' ').toSet() }.toList()
        return cores.isNotEmpty() && cores.all { "asimddp" in it && "asimdhp" in it && "fphp" in it }
    }
}

/** Raw JNI surface of libreelcap_whisper (see src/main/cpp/whisper_jni.cpp). */
object WhisperLib {
    /** Whether this phone runs the faster build of the engine. */
    val fast: Boolean = Cores.fast() && runCatching { System.loadLibrary("reelcap_whisper_fast") }.isSuccess

    init {
        if (!fast) System.loadLibrary("reelcap_whisper")
    }

    fun interface ProgressListener {
        fun onProgress(progress: Int)
    }

    external fun nativeInit(modelPath: String): Long
    external fun nativeFree(handle: Long)
    /** How sure the voice detector is that someone is talking, 0..1 for each 512 samples. Needs no handle. */
    external fun nativeVoice(model: ByteArray, pcm: FloatArray): FloatArray?
    external fun nativeAbort(handle: Long)
    /** How likely each language is, by its number, over the 30 s stretches of [pcm] beginning at [starts]. */
    external fun nativeLanguages(handle: Long, pcm: FloatArray, starts: IntArray, nThreads: Int): FloatArray?
    external fun nativeLanguageCode(id: Int): String?
    external fun nativeTranscribe(
        handle: Long,
        pcm: FloatArray,
        language: String,
        nThreads: Int,
        prompt: String?,
        beam: Int,
        noSpeech: Float,
        listener: ProgressListener?,
    ): Int
    external fun nativeDetectedLanguage(handle: Long): String?
    external fun nativeSegmentCount(handle: Long): Int
    external fun nativeSegmentText(handle: Long, index: Int): ByteArray
    external fun nativeSegmentT0(handle: Long, index: Int): Long
    external fun nativeSegmentT1(handle: Long, index: Int): Long
    external fun nativeSegmentProb(handle: Long, index: Int): Float
    external fun nativeSystemInfo(): String
}
