package com.reelcap.app.smart

/** The download that powers Smart edit. */
object SmartPack {
    const val FILE_NAME = "smart-edit-v1.gguf"
    const val URL = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf"
    const val APPROX_BYTES = 1_117_000_000L
    val sizeLabel: String get() = "${APPROX_BYTES / 1_000_000} MB"
}
