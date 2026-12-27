package com.reelcap.app.whisper

/** Raw JNI surface of libreelcap_whisper (see src/main/cpp/whisper_jni.cpp). */
object WhisperLib {
    init {
        System.loadLibrary("reelcap_whisper")
    }

    fun interface ProgressListener {
        fun onProgress(progress: Int)
    }

    external fun nativeInit(modelPath: String): Long
    external fun nativeFree(handle: Long)
    /** How sure the voice detector is that someone is talking, 0..1 for each 512 samples. Needs no handle. */
    external fun nativeVoice(model: ByteArray, pcm: FloatArray, nThreads: Int): FloatArray?
    external fun nativeAbort(handle: Long)
    external fun nativeDetectLanguage(handle: Long, pcm: FloatArray, nThreads: Int): String?
    external fun nativeTranscribe(
        handle: Long,
        pcm: FloatArray,
        language: String,
        nThreads: Int,
        prompt: String?,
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
