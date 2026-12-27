package com.reelcap.app.data

import kotlinx.serialization.Serializable

/** How one clip gives way to the next. Each is made by moving or covering the picture around the cut itself. */
@Serializable
enum class TransitionKind(val label: String) {
    NONE("None"), FADE("Fade"), FLASH("Flash"), ZOOM("Zoom"), SWIPE("Swipe"), SPIN("Spin"), WIPE("Wipe"), DOORS("Doors"),
}

/** The transition into the clip that starts at [atMs] (SOURCE time). */
@Serializable
data class ClipTransition(val atMs: Long, val kind: TransitionKind)

/** A transition on the edited timeline: the cut is at [atMs], and it lasts [halfMs] on each side of it. */
data class RenderTransition(val atMs: Long, val halfMs: Long, val kind: TransitionKind) {
    fun covers(t: Long): Boolean = t > atMs - halfMs && t < atMs + halfMs

    /** 0 at either end, 1 on the cut. */
    fun closeness(t: Long): Float = (1f - kotlin.math.abs(t - atMs).toFloat() / halfMs.coerceAtLeast(1)).coerceIn(0f, 1f)
}

object Transitions {
    const val HALF_MS = 280L

    /** Where the transitions of [p] play on [map]. One under B-roll is left out: nothing changes on screen there. */
    fun plan(p: Project, map: TimeMap): List<RenderTransition> {
        if (p.transitions.isEmpty()) return emptyList()
        val clips = p.orderedClips()
        if (clips.size < 2) return emptyList()
        val brolls = buildBRolls(p.broll, map)
        val spans = clips.mapNotNull { map.rangeOf(it.startMs, it.endMs)?.let { r -> Triple(it, r.first, r.second) } }
        return spans.zipWithNext { a, b ->
            val kind = p.transitions.lastOrNull { it.atMs == b.first.startMs }?.kind ?: TransitionKind.NONE
            val at = b.second
            // Never past the middle of a short clip, so two transitions don't run into each other.
            val half = minOf(HALF_MS, (a.third - a.second) / 2, (b.third - b.second) / 2)
            if (kind == TransitionKind.NONE || half < 60 || brolls.any { at > it.startMs && at < it.endMs }) null else RenderTransition(at, half, kind)
        }.filterNotNull()
    }
}
