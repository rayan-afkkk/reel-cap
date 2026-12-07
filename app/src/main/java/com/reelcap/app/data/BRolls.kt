package com.reelcap.app.data

import kotlin.math.min

/** A B-roll placed on the edited timeline. */
data class RenderBRoll(val b: BRoll, val startMs: Long, val endMs: Long) {
    val id: String get() = b.id

    /** Position inside the B-roll media for edited time [t]. */
    fun mediaTimeMs(t: Long): Long = b.clipStartMs + (t - startMs).coerceAtLeast(0)

    /** Quick cross-fade in and out. */
    fun alpha(t: Long): Float {
        val fade = min(BROLL_FADE_MS, (endMs - startMs) / 3)
        if (fade <= 0) return 1f
        val a = ((t - startMs).toFloat() / fade).coerceIn(0f, 1f)
        val b = ((endMs - t).toFloat() / fade).coerceIn(0f, 1f)
        return min(a, b)
    }

    /** Slow push-in on photos (Ken Burns); video clips stay at 1. */
    fun scale(t: Long): Float {
        if (b.kind != BRollKind.IMAGE) return 1f
        val p = ((t - startMs).toFloat() / (endMs - startMs).coerceAtLeast(1)).coerceIn(0f, 1f)
        return 1f + 0.08f * p
    }
}

const val BROLL_FADE_MS = 160L

fun buildBRolls(broll: List<BRoll>, map: TimeMap): List<RenderBRoll> =
    broll.mapNotNull { b ->
        val start = map.toEdited(b.atMs)
        val end = (start + b.durationMs).coerceAtMost(map.editedDurationMs)
        if (end - start < 150) null else RenderBRoll(b, start, end)
    }.sortedBy { it.startMs }

fun List<RenderBRoll>.activeAt(t: Long): RenderBRoll? = lastOrNull { t >= it.startMs && t < it.endMs }
