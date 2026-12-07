package com.reelcap.app.util

import java.util.Locale
import kotlin.math.roundToLong

object Format {
    fun duration(ms: Long): String {
        val total = (ms / 1000.0).roundToLong().coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
    }

    /** "0:42.3" style for the editor clock. */
    fun clock(ms: Long): String {
        val t = ms.coerceAtLeast(0)
        val m = t / 60_000
        val s = (t % 60_000) / 1000
        val d = (t % 1000) / 100
        return String.format(Locale.US, "%d:%02d.%d", m, s, d)
    }

    fun relative(timestamp: Long, now: Long = System.currentTimeMillis()): String {
        val diff = (now - timestamp).coerceAtLeast(0) / 1000
        return when {
            diff < 60 -> "just now"
            diff < 3600 -> "${diff / 60}m ago"
            diff < 86_400 -> "${diff / 3600}h ago"
            diff < 7 * 86_400 -> "${diff / 86_400}d ago"
            else -> "${diff / (7 * 86_400)}w ago"
        }
    }

    fun bytes(b: Long): String = when {
        b >= 1_000_000_000 -> String.format(Locale.US, "%.1f GB", b / 1e9)
        b >= 1_000_000 -> "${(b / 1e6).roundToLong()} MB"
        b >= 1_000 -> "${(b / 1e3).roundToLong()} KB"
        else -> "$b B"
    }
}
