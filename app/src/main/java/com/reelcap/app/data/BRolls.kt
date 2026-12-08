package com.reelcap.app.data

import kotlin.math.min

/** A B-roll placed on the edited timeline. */
data class RenderBRoll(val b: BRoll, val startMs: Long, val endMs: Long) {
    val id: String get() = b.id
    private val dur: Long get() = (endMs - startMs).coerceAtLeast(1)

    /** Position inside the B-roll media for edited time [t]. */
    fun mediaTimeMs(t: Long): Long = b.clipStartMs + (t - startMs).coerceAtLeast(0)

    /** The move actually used: AUTO gives photos a varied move and leaves clips still. */
    val motion: BRollMotion
        get() = when {
            b.motion != BRollMotion.AUTO -> b.motion
            b.kind == BRollKind.VIDEO -> BRollMotion.NONE
            else -> AUTO_MOVES[(b.id.hashCode() and 0x7fffffff) % AUTO_MOVES.size]
        }

    private fun window(): Long = when (b.transition) {
        BRollTransition.FADE -> min(BROLL_FADE_MS, dur / 3)
        BRollTransition.CUT -> 0
        BRollTransition.ZOOM, BRollTransition.SLIDE -> min(BROLL_MOVE_MS, dur / 3)
    }

    /** 0 at the first frame, 1 once fully in. */
    private fun enter(t: Long): Float { val w = window(); return if (w <= 0) 1f else ((t - startMs).toFloat() / w).coerceIn(0f, 1f) }
    /** 1 while on screen, 0 at the last frame. */
    private fun exit(t: Long): Float { val w = window(); return if (w <= 0) 1f else ((endMs - t).toFloat() / w).coerceIn(0f, 1f) }
    private fun progress(t: Long) = ((t - startMs).toFloat() / dur).coerceIn(0f, 1f)
    private fun ease(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x)

    fun alpha(t: Long): Float = when (b.transition) {
        BRollTransition.CUT, BRollTransition.SLIDE -> 1f
        BRollTransition.FADE, BRollTransition.ZOOM -> min(enter(t), exit(t))
    }

    fun scale(t: Long): Float {
        val p = progress(t)
        val move = when (motion) {
            BRollMotion.PUSH_IN -> 1f + 0.10f * p
            BRollMotion.PULL_OUT -> 1.12f - 0.10f * p
            BRollMotion.PAN_LEFT, BRollMotion.PAN_RIGHT -> 1.12f
            BRollMotion.NONE, BRollMotion.AUTO -> 1f
        }
        val zoom = if (b.transition == BRollTransition.ZOOM) (1f + 0.22f * (1f - ease(enter(t)))) * (1f + 0.12f * (1f - ease(exit(t)))) else 1f
        return move * zoom
    }

    /** Horizontal shift as a fraction of the frame width. */
    fun offsetX(t: Long): Float {
        val p = progress(t)
        val pan = when (motion) {
            BRollMotion.PAN_LEFT -> 0.045f - 0.09f * p
            BRollMotion.PAN_RIGHT -> -0.045f + 0.09f * p
            else -> 0f
        }
        val slide = if (b.transition == BRollTransition.SLIDE) (1f - ease(enter(t))) - (1f - ease(exit(t))) else 0f
        return pan + slide
    }

    private companion object {
        val AUTO_MOVES = listOf(BRollMotion.PUSH_IN, BRollMotion.PAN_LEFT, BRollMotion.PULL_OUT, BRollMotion.PAN_RIGHT)
    }
}

const val BROLL_FADE_MS = 160L
const val BROLL_MOVE_MS = 320L

fun buildBRolls(broll: List<BRoll>, map: TimeMap): List<RenderBRoll> =
    broll.mapNotNull { b ->
        val start = map.toEdited(b.atMs)
        val end = (start + b.durationMs).coerceAtMost(map.editedDurationMs)
        if (end - start < 150) null else RenderBRoll(b, start, end)
    }.sortedBy { it.startMs }

fun List<RenderBRoll>.activeAt(t: Long): RenderBRoll? = lastOrNull { t >= it.startMs && t < it.endMs }
