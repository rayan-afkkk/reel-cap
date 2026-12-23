package com.reelcap.app.caption

import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.SceneKind
import com.reelcap.app.data.Word
import java.util.UUID

/**
 * Turns the strongest few moments of a video into full-screen scenes: short punchy sentences and
 * questions, two things compared, things listed, what somebody said, what the video is talking about,
 * and big amounts. Different kinds rather than the same one again. Only a few per video and well apart,
 * never over the opening seconds or the ending, because a scene works by being rare.
 */
object SceneFinder {
    /** The speaker has the screen to themselves for at least this long first. */
    const val OPEN_MS = 3500L
    /** ... and for this long at the end. */
    const val CLOSE_MS = 1200L
    /** From the end of one scene to the start of the next. */
    const val GAP_MS = 6000L
    /** About one scene per this much video. */
    const val PER_MS = 12_000L
    const val MOST = 6
    private const val SHORTEST_VIDEO_MS = 9000L

    private val NUMBERS = setOf(SceneKind.NUMBER, SceneKind.CHART)

    private class Cand(val g: Graphic, val score: Int, /** The pop-up it grows out of. */ val from: String? = null)

    /**
     * [graphics] (found in [words]) with some turned into scenes, and scenes for strong sentences added.
     * [mine] are the ones the person made: a scene of theirs counts, and nothing is placed on top of it.
     */
    fun place(words: List<Word>, graphics: List<Graphic>, mine: List<Graphic> = emptyList()): List<Graphic> {
        val first = words.firstOrNull()?.startMs ?: return graphics
        val last = words.last().endMs
        val length = last - first
        if (length < SHORTEST_VIDEO_MS) return graphics
        val cands = (graphics.filter { it.auto && it.live == null }.mapNotNull { grow(it) } + statements(words) + topics(words)).toMutableList()
        val max = (length / PER_MS).toInt().coerceIn(1, MOST)
        val chosen = mutableListOf<Cand>()
        val theirs = mine.filter { it.isScene && it.atMs in first..last }
        // Never over a pop-up or text the person placed there themselves.
        fun taken(g: Graphic) = mine.any { !it.isScene && it.atMs < g.atMs + g.durationMs && g.atMs < it.atMs + it.durationMs }
        fun near(a: Graphic, b: Graphic) = a.atMs < b.atMs + b.durationMs + GAP_MS && b.atMs < a.atMs + a.durationMs + GAP_MS
        fun kinds(g: Graphic) = (chosen.map { it.g } + theirs).count { it.design == g.design }
        fun numbers() = (chosen.map { it.g } + theirs).count { it.design in NUMBERS }
        cands.removeAll { c -> c.g.atMs < first + OPEN_MS || c.g.atMs + c.g.durationMs > last - CLOSE_MS || taken(c.g) }
        while (chosen.size + theirs.size < max && cands.isNotEmpty()) {
            cands.removeAll { c -> (chosen.map { it.g } + theirs).any { near(c.g, it) } || (c.g.design in NUMBERS && numbers() >= (max + 2) / 3) }
            // One of a kind that's already there has to be that much stronger.
            val best = cands.maxWithOrNull(compareBy<Cand> { it.score - 3 * kinds(it.g) }.thenByDescending { it.g.atMs }) ?: break
            chosen += best
            cands -= best
        }
        if (chosen.isEmpty()) return graphics
        // Every other sentence keeps the speaker on screen, so they don't all look the same.
        var turn = 0
        val scenes = chosen.sortedBy { it.g.atMs }.map { c ->
            if (c.g.design == SceneKind.WORDS && c.g.label.split(' ').size <= 6 && turn++ % 2 == 1) c.g.copy(design = SceneKind.WITH_YOU, prefix = c.g.label, label = "") else c.g
        }
        val grown = chosen.mapNotNull { it.from }.toSet()
        val kept = graphics.filterNot { it.id in grown }.mapNotNull { clear(it, scenes) }
        return (kept + scenes).sortedBy { it.atMs }
    }

    /** A pop-up of the app's own that would be on during a scene ends before it, or goes when that leaves too little. */
    private fun clear(g: Graphic, scenes: List<Graphic>): Graphic? {
        if (!g.auto || g.isScene) return g
        var out = g
        for (s in scenes) {
            val end = out.atMs + out.durationMs
            if (end <= s.atMs || out.atMs >= s.atMs + s.durationMs) continue
            val room = s.atMs - out.atMs
            if (room < 1200) return null
            out = out.copy(durationMs = room)
        }
        return out
    }

    /** The scene a pop-up would make, or null when it's better small. */
    private fun grow(g: Graphic): Cand? {
        fun scene(kind: Int, at: Long, ms: Long, reveal: Long = 0) = g.copy(
            id = id(), type = GraphicType.SCENE, design = kind, atMs = at, revealMs = reveal,
            durationMs = ms.coerceIn(Scenes.MIN_MS, 4200L), label = tidy(g.label), x = -1f, y = -1f, scale = 1f, rotation = 0f,
        )
        return when (g.type) {
            GraphicType.CHART -> if (g.fromValue == null) Cand(scene(SceneKind.NUMBER, g.atMs, 2600), 4, g.id) else {
                // When the second amount comes late, the scene waits and arrives shortly before it.
                val wait = (g.revealMs - 1300).coerceAtLeast(0)
                Cand(scene(SceneKind.CHART, g.atMs + wait, g.revealMs - wait + 2200, g.revealMs - wait), 5, g.id)
            }
            GraphicType.COUNTER -> when {
                g.prefix.isNotBlank() || g.value >= 1000 -> Cand(scene(SceneKind.NUMBER, g.atMs, 2500), 4, g.id)
                else -> null
            }
            GraphicType.PERCENT -> Cand(scene(SceneKind.NUMBER, g.atMs, 2500), 3, g.id)
            GraphicType.SOCIAL -> if (g.value >= 1000) Cand(scene(SceneKind.NUMBER, g.atMs, 2500), 4, g.id) else null
            GraphicType.COMPARE -> Cand(scene(SceneKind.VERSUS, g.atMs, g.durationMs.coerceAtLeast(2400)), 6, g.id)
            GraphicType.LIST -> Cand(scene(SceneKind.LIST, g.atMs, g.durationMs), 5, g.id)
            GraphicType.QUOTE -> Cand(scene(SceneKind.QUOTE, g.atMs, g.durationMs), 5, g.id)
            GraphicType.TOPIC -> Cand(scene(SceneKind.ICON, g.atMs, 2500), 4, g.id)
            else -> null
        }
    }

    /** Pop-up labels are in capitals; scenes set their own. */
    private fun tidy(s: String) = if (s.any { it.isLetter() } && s == s.uppercase()) s.lowercase().replaceFirstChar { it.uppercase() } else s

    /** Short sentences with a strong word in them, said without a long stop. */
    private fun statements(words: List<Word>): List<Cand> {
        val out = mutableListOf<Cand>()
        var from = 0
        for (i in words.indices) {
            val ends = i == words.lastIndex || words[i].text.trim().lastOrNull() in SENTENCE_END || words[i + 1].startMs - words[i].endMs > 650
            if (!ends) continue
            val said = words.subList(from, i + 1).filterNot { FillerWords.isFiller(it) }
            from = i + 1
            if (said.size !in 3..8) continue
            val ms = said.last().endMs - said.first().startMs
            if (ms !in 700..3300) continue
            val texts = said.map { it.text.trim() }
            // Numbers have their own scenes.
            if (texts.any { t -> t.any { it.isDigit() } }) continue
            val strong = texts.count { ViralMotion.isImpact(it) }
            val asks = texts.last().endsWith("?")
            if (strong == 0 && !(asks && texts.size >= 4)) continue
            val label = texts.joinToString(" ").trimEnd('.', ',', ';', ':', ' ')
            if (label.length > 60) continue
            val g = Graphic(
                id(), GraphicType.SCENE, (said.first().startMs - 220).coerceAtLeast(0), (ms + 220 + 650).coerceIn(1700, 4000),
                label = label, design = SceneKind.WORDS,
            )
            out += Cand(g, 2 + strong.coerceAtMost(2) + (if (asks) 1 else 0))
        }
        return out
    }

    /** What the video is about: each topic the first time it comes up. */
    private fun topics(words: List<Word>): List<Cand> = TopicDetector.detect(words, max = 12).filter { TopicDetector.concrete(it.label) }.map { t ->
        Cand(Graphic(id(), GraphicType.SCENE, (t.atMs - 120).coerceAtLeast(0), 2300, label = t.label, suffix = t.suffix, design = SceneKind.ICON), 3)
    }

    private fun id() = UUID.randomUUID().toString().take(10)
    private val SENTENCE_END = setOf('.', '!', '?', '।', '۔', '؟')
}
