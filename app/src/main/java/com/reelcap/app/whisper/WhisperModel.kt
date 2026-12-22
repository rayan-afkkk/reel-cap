package com.reelcap.app.whisper

enum class WhisperModel(val label: String, val fileName: String, val approxBytes: Long, val blurb: String) {
    TINY("Fast", "ggml-tiny.bin", 77_691_713L, "Quickest, good for clear English"),
    BASE("Balanced", "ggml-base.bin", 147_951_465L, "Recommended for most videos"),
    SMALL("Accurate", "ggml-small.bin", 487_601_967L, "Best for accents and other languages");

    val url: String get() = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/$fileName"
    val sizeLabel: String get() = "${approxBytes / 1_000_000} MB"
}
