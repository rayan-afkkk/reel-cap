package com.reelcap.app.smart

/** The download that powers Smart edit. */
object SmartPack {
    const val FILE_NAME = "smart-edit-v2.gguf"
    const val URL = "https://huggingface.co/unsloth/Qwen3-1.7B-GGUF/resolve/main/Qwen3-1.7B-Q4_K_M.gguf"
    const val APPROX_BYTES = 1_107_409_472L
    /** Earlier pack files, removed so they don't take up space. */
    val OLD_FILES = listOf("smart-edit-v1.gguf", "smart-edit-v1.gguf.part")
    val sizeLabel: String get() = if (APPROX_BYTES >= 1_000_000_000) "%.1f GB".format(java.util.Locale.US, APPROX_BYTES / 1e9) else "${APPROX_BYTES / 1_000_000} MB"
}
