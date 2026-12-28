package com.reelcap.app.whisper

enum class WhisperModel(val label: String, val fileName: String, val approxBytes: Long, val blurb: String) {
    TINY("Fast", "ggml-tiny.bin", 77_691_713L, "Quickest, good for clear English"),
    BASE("Balanced", "ggml-base.bin", 147_951_465L, "Recommended for most videos"),
    SMALL("Accurate", "ggml-small-q5_1.bin", 190_085_487L, "Best for accents and other languages");

    /** What earlier versions of Edio downloaded for this quality: larger, and just as good. It stays in use where it is. */
    val oldFileName: String? get() = if (this == SMALL) "ggml-small.bin" else null

    val url: String get() = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/$fileName"
    val sizeLabel: String get() = "${approxBytes / 1_000_000} MB"
}
