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

    /** [compactMemory] keeps the model's memory in 8 bits: half the RAM, for long chats. */
    external fun nativeLoad(modelPath: String, nCtx: Int, nThreads: Int, compactMemory: Boolean): Long
    external fun nativeFree(handle: Long)
    external fun nativeAbort(handle: Long)
    /** Reads [prompt] from an empty memory and writes a reply under [grammar]. */
    external fun nativeGenerate(handle: Long, prompt: String, grammar: String, maxTokens: Int, listener: TokenListener?): ByteArray?
    /** Keeps the first [keep] tokens (all when negative), reads [text] after them, writes a reply. */
    external fun nativeContinue(handle: Long, keep: Int, text: String, grammar: String, maxTokens: Int, listener: TokenListener?): ByteArray?
    /** Tokens in memory now. */
    external fun nativeTokens(handle: Long): Int
    /** Saves the first [count] tokens of memory to [path] (anything after is dropped). */
    external fun nativeSave(handle: Long, path: String, count: Int): Boolean
    /** Restores a memory saved by [nativeSave]; the tokens in it, or -1. */
    external fun nativeRestore(handle: Long, path: String): Int
}
