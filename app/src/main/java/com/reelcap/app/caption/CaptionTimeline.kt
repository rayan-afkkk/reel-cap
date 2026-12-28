package com.reelcap.app.caption

import com.reelcap.app.data.CaptionGroup
import com.reelcap.app.data.TimeMap
import com.reelcap.app.data.Zoom

/** A word positioned on the EDITED timeline, ready for drawing. */
data class RenderWord(val text: String, val startMs: Long, val endMs: Long, val isKey: Boolean)

data class RenderGroup(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val words: List<RenderWord>,
    /** Own placement when moved on its own; null follows the style's. */
    val place: com.reelcap.app.data.CaptionPlace? = null,
) {
    val rtl: Boolean = words.any { Transliterator.hasArabicScript(it.text) }
}

data class RenderZoom(val startMs: Long, val endMs: Long, val scale: Float)

/**
 * Immutable, render-ready captions in EDITED time. Built once per project change and shared
 * by the live preview and the export overlay so both draw exactly the same thing.
 */
class CaptionTimeline(
    val groups: List<RenderGroup>,
    val zooms: List<RenderZoom>,
    val durationMs: Long,
    val graphics: List<RenderGraphic> = emptyList(),
    /** Edited-time spans framed tighter (hard cut, no ramp): every other kept segment. */
    val punches: List<LongRange> = emptyList(),
    /** The viral pass: framing changes, push-ins, shakes, slams and flashes. Null when it's off. */
    val motion: MotionPlan? = null,
    /** Title card before the video ([0, introEndMs)) and end card after it ([outroStartMs, durationMs)). */
    val intro: com.reelcap.app.data.TitleCard? = null,
    val outro: com.reelcap.app.data.TitleCard? = null,
    val introEndMs: Long = 0,
    val outroStartMs: Long = durationMs,
    /** The shape of the frame and where the face is, for scenes that keep the speaker on screen. */
    val frame: SceneFrame = SceneFrame(),
    /** How the clips give way to one another. */
    val transitions: List<com.reelcap.app.data.RenderTransition> = emptyList(),
) {
    /** The transition playing at [t]. */
    fun transitionAt(t: Long): com.reelcap.app.data.RenderTransition? = if (transitions.isEmpty()) null else transitions.firstOrNull { it.covers(t) }

    /** Full-screen scenes, phone notifications, and the pop-ups that show over the video. */
    val scenes: List<RenderGraphic> = graphics.filter { it.g.isScene }
    val notices: List<RenderGraphic> = graphics.filter { it.g.isNotice }
    val popups: List<RenderGraphic> = graphics.filterNot { it.g.isScene || it.g.isNotice || it.g.isPicture }
    /** The person's own photos and logos: ones for a moment, and ones that stay for the whole video. */
    val pictures: List<RenderGraphic> = graphics.filter { it.g.isPicture && !it.g.always }
    val steadyPictures: List<RenderGraphic> = graphics.filter { it.g.isPicture && it.g.always }
    /** What has a place in time. */
    val timed: List<RenderGraphic> = if (steadyPictures.isEmpty()) graphics else graphics - steadyPictures.toSet()
    private val speakerScenes = scenes.filter { Scenes.keepsSpeaker(it.g) }

    /** The full-screen scene on at [t]. */
    fun sceneAt(t: Long): RenderGraphic? = scenes.lastOrNull { t >= it.startMs && t < it.endMs }

    /** The phone notification on at [t]. */
    fun noticeAt(t: Long): RenderGraphic? = notices.lastOrNull { t >= it.startMs && t < it.endMs }

    /** The title card on screen at [t], with how far into it that is and how long it lasts. */
    fun cardAt(t: Long): Triple<com.reelcap.app.data.TitleCard, Long, Long>? = when {
        intro != null && t < introEndMs -> Triple(intro, t.coerceAtLeast(0), introEndMs)
        outro != null && t >= outroStartMs -> Triple(outro, t - outroStartMs, durationMs - outroStartMs)
        else -> null
    }

    /** Whether the speaker video moves at all (zooms, punch-ins or the viral camera). */
    val hasCamera: Boolean get() = zooms.isNotEmpty() || punches.isNotEmpty() || motion != null || speakerScenes.isNotEmpty() || transitions.isNotEmpty()

    /** The camera at [t]: zooms and punch-ins, times the viral camera when it's on. */
    fun camera(t: Long, out: Camera) {
        out.reset()
        val z = zoomAt(t)
        if (motion != null) motion.camera(t, out)
        out.scale *= z
        transitionAt(t)?.let { TransitionMotion.move(it, t, out) }
        // A zoom only adds room around the shift, so the picture still covers the frame.
        // The speaker shrinking into a scene's card takes over from every other move.
        if (speakerScenes.isNotEmpty()) sceneAt(t)?.takeIf { Scenes.keepsSpeaker(it.g) }?.let { Scenes.aim(out, frame, Scenes.card(it, t), Scenes.cardRect(it.g, frame.aspect)) }
    }

    /** Group visible at [t]: the group whose span contains t, lingering up to 300 ms into gaps. */
    fun groupAt(t: Long): Pair<RenderGroup, Int>? {
        if (groups.isEmpty()) return null
        var lo = 0
        var hi = groups.lastIndex
        var idx = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (groups[mid].startMs <= t) { idx = mid; lo = mid + 1 } else hi = mid - 1
        }
        if (idx < 0) return null
        val g = groups[idx]
        val nextStart = groups.getOrNull(idx + 1)?.startMs ?: Long.MAX_VALUE
        val visibleUntil = minOf(g.endMs + LINGER_MS, nextStart)
        return if (t < visibleUntil) g to idx else null
    }

    /** Zoom factor at [t] with 250 ms ease-in-out ramps; with the viral camera, a fast snap in and a softer release. */
    fun zoomAt(t: Long): Float {
        var s = 1f
        val rampIn = if (motion != null) SNAP_MS else RAMP_MS
        for (z in zooms) {
            if (t < z.startMs - rampIn || t > z.endMs + RAMP_MS) continue
            val f = when {
                t < z.startMs -> if (motion != null) MotionPlan.easeOut((t - (z.startMs - rampIn)).toFloat() / rampIn) else easeInOut((t - (z.startMs - rampIn)).toFloat() / rampIn)
                t > z.endMs -> 1f - easeInOut((t - z.endMs).toFloat() / RAMP_MS)
                else -> 1f
            }
            s = maxOf(s, 1f + (z.scale - 1f) * f)
        }
        if (punches.isNotEmpty() && punches.any { t in it }) s *= PUNCH_SCALE
        return s
    }

    companion object {
        const val LINGER_MS = 300L
        const val RAMP_MS = 250L
        const val SNAP_MS = 90L
        const val PUNCH_SCALE = 1.12f

        fun easeInOut(x: Float): Float {
            val t = x.coerceIn(0f, 1f)
            return if (t < 0.5f) 4 * t * t * t else 1 - Math.pow((-2.0 * t + 2), 3.0).toFloat() / 2
        }

        /** Width over height of the picture [p] makes. */
        fun aspect(p: com.reelcap.app.data.Project): Float =
            p.frameAspect

        /** Everything drawn over [p]'s video, on the edited timeline [map]. */
        fun of(p: com.reelcap.app.data.Project, map: TimeMap): CaptionTimeline {
            val e = FramePlan.effects(p)
            val head = if (e.headTop >= 0f && e.headBottom > e.headTop) (e.headTop + e.headBottom) / 2f else SceneFrame().headY
            val aspect = aspect(p)
            return build(
                p.groups, p.zooms, map, p.style.uppercase, romanize = false, graphics = p.graphics,
                punchCuts = e.punchCuts, viral = e.viral, intro = p.intro, outro = p.outro, frame = SceneFrame(aspect, head),
                transitions = com.reelcap.app.data.Transitions.plan(p, map),
            )
        }

        fun build(
            groups: List<CaptionGroup>, zooms: List<Zoom>, map: TimeMap, uppercase: Boolean, romanize: Boolean,
            graphics: List<com.reelcap.app.data.Graphic> = emptyList(),
            punchCuts: Boolean = false,
            viral: Boolean = false,
            intro: com.reelcap.app.data.TitleCard? = null,
            outro: com.reelcap.app.data.TitleCard? = null,
            frame: SceneFrame = SceneFrame(),
            transitions: List<com.reelcap.app.data.RenderTransition> = emptyList(),
        ): CaptionTimeline {
            val reordered = map.segments.zipWithNext().any { (x, y) -> y.startMs < x.startMs }
            val render = groups.flatMap { g ->
                val kept = g.words.filter { map.isKept(it.startMs, it.endMs) }
                val words = kept.map { w ->
                    var text = if (romanize) Transliterator.romanize(w.text) else w.text
                    if (uppercase) text = text.uppercase()
                    val (s, e) = map.rangeOf(w.startMs, w.endMs) ?: (map.toEdited(w.startMs) to map.toEdited(w.endMs))
                    RenderWord(text, s, e.coerceAtLeast(s + 40), w.isKey)
                }
                // When clips were put in another order, a caption that spans two of them shows in two parts.
                val runs = if (!reordered) listOf(words) else buildList {
                    var run = mutableListOf<RenderWord>()
                    var lastSeg = -1
                    kept.forEachIndexed { i, w ->
                        val seg = map.indexAt(w.startMs).takeIf { it >= 0 } ?: lastSeg
                        if (run.isNotEmpty() && seg != lastSeg && seg != lastSeg + 1) { add(run); run = mutableListOf() }
                        run += words[i]
                        lastSeg = seg
                    }
                    if (run.isNotEmpty()) add(run)
                }
                runs.map { r -> r.filter { it.text.isNotBlank() } }.filter { it.isNotEmpty() }
                    .map { r -> RenderGroup(g.id, r.first().startMs, r.last().endMs, r, g.place) }
            }.sortedBy { it.startMs }
            val rz = zooms.filter { map.shows(it.atMs) }.map {
                val s = map.toEdited(it.atMs)
                RenderZoom(s, s + it.holdMs, it.scale)
            }
            val spokenWords = if (graphics.any { it.isScene }) render.flatMap { it.words } else emptyList()
            val rg = graphics.filter { it.always || map.shows(it.atMs) }.map {
                if (it.always) return@map RenderGraphic(it, map.leadMs, map.videoEndMs)
                val s = map.toEdited(it.atMs)
                if (it.isTitle) return@map title(it, map, s)
                val e = (s + it.durationMs).coerceAtMost(map.videoEndMs)
                if (!it.isScene) RenderGraphic(it, s, e)
                else RenderGraphic(it, s, e, Scenes.beats(it, spokenWords, s, e), Scenes.spoken(it, spokenWords, s, e))
            }.filter { it.endMs - it.startMs > 300 }.sortedBy { it.startMs }
            // The viral camera already changes framing at cuts, so the simpler punch-ins step aside.
            val punches = if (viral || !punchCuts || map.segments.size < 2) emptyList() else map.segments.mapIndexedNotNull { i, seg ->
                if (i % 2 == 0) null else { val s = map.toEdited(seg.startMs); s until s + seg.editedMs }
            }
            val motion = if (viral && render.isNotEmpty()) ViralMotion.plan(render, map, map.videoEndMs, calm = graphics.any { it.isTitle }) else null
            return CaptionTimeline(
                render, rz, map.editedDurationMs, rg, punches, motion,
                intro = intro.takeIf { map.leadMs > 0 }, outro = outro.takeIf { map.tailMs > 0 },
                introEndMs = map.leadMs, outroStartMs = map.videoEndMs, frame = frame, transitions = transitions,
            )
        }

        /** A title with its rows on their words after cuts and speed changes; it goes when what it's about has been said. */
        private fun title(g: com.reelcap.app.data.Graphic, map: TimeMap, s: Long): RenderGraphic {
            fun at(ms: Long) = (map.toEdited(g.atMs + ms) - s).coerceAtLeast(0)
            val beats = TitleRenderer.beats(g.rows).map(::at)
            val last = g.rows.indices.maxOfOrNull { maxOf(beats[it * 2], if (g.rows[it].mark == com.reelcap.app.data.TitleMark.NONE) 0 else beats[it * 2 + 1]) } ?: 0L
            val e = maxOf(map.toEdited(g.atMs + g.durationMs), s + minOf(last + 700, g.durationMs))
            return RenderGraphic(g, s, e.coerceAtMost(map.videoEndMs), beats)
        }

        /** A looping sample for template previews and onboarding. */
        fun sample(text: String, wordMs: Long = 380, keyIndex: Int = -1, uppercase: Boolean = true, wordsPerLine: Int = 3): CaptionTimeline {
            val tokens = text.split(" ")
            val words = tokens.mapIndexed { i, t ->
                RenderWord(if (uppercase) t.uppercase() else t, i * wordMs, (i + 1) * wordMs, i == keyIndex)
            }
            val groups = words.chunked(wordsPerLine.coerceAtLeast(1)).mapIndexed { i, ws -> RenderGroup("s$i", ws.first().startMs, ws.last().endMs, ws) }
            return CaptionTimeline(groups, emptyList(), words.size * wordMs + 600)
        }
    }
}
