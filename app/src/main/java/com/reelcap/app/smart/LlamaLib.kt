package com.reelcap.app.smart

/** Raw JNI surface of libreelcap_llama (see src/main/cpp/llama_jni.cpp). */
object LlamaLib {
    init {
        System.loadLibrary("reelcap_llama")
    }

    fun interface TokenListener {
        /** Negative while reading the prompt (tokens read so far), then the count of tokens written. Return false to stop. */
        fun onToken(count: Int): Boolean
    }

    external fun nativeLoad(modelPath: String, nCtx: Int, nThreads: Int): Long
    external fun nativeFree(handle: Long)
    external fun nativeAbort(handle: Long)
    external fun nativeGenerate(handle: Long, prompt: String, grammar: String, maxTokens: Int, listener: TokenListener?): ByteArray?
}
