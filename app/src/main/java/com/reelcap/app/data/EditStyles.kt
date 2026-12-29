package com.reelcap.app.data

import com.reelcap.app.caption.CaptionGrouper
import com.reelcap.app.caption.EmphasisDetector
import com.reelcap.app.caption.GraphicDetector

/**
 * Whole-video edit styles: the habits a pro editor brings to a kind of video, in one tap. Each sets
 * the caption look, the colour, the pacing and which effects run; text and B-roll stay as they are.
 */
enum class EditStyle(
    val label: String, val blurb: String,
    /** The caption template that goes with it. */
    val captions: String,
) {
    CREATOR("Big titles", "Big words over your head, small clean captions", Templates.CREATOR),
    POPUPS("Pop-ups", "Cards and icons pop in, bold captions, lively camera", "bold_pop"),
    TUTORIAL("Tutorial", "Clean words, light cards, steady pace", "one_word"),
    HYPE("Hype", "Fast cuts, loud captions, punchy camera", "hormozi"),
    PODCAST("Podcast", "Calm captions, film colour, no gimmicks", "podcast_clean"),
    STORY("Story", "Warm colour, soft captions, gentle fades", "minimal_soft"),
    BUSINESS("Business", "Sharp captions, cool colour, tight cuts", "box_slide"),
    ;

    companion object {
        /** The ways a new video can be edited; titles can be switched off over the air. */
        val starts: List<EditStyle> get() = if (com.reelcap.app.update.Live.current.flags.titles) listOf(CREATOR, POPUPS) else listOf(POPUPS)

        fun byName(name: String): EditStyle? {
            fun key(s: String) = s.lowercase().filter { it.isLetter() }
            val k = key(name)
            return entries.firstOrNull { key(it.name) == k || key(it.label) == k }
        }
    }
}

/** Which of [EditStyle.starts] this video is edited in. */
val Project.startStyle: EditStyle get() = if (titlesOn) EditStyle.CREATOR else EditStyle.POPUPS

/** The one of [EditStyle.starts] this video still looks like, or null once its captions, colour or motion are something else. */
val Project.look: EditStyle? get() = startStyle.takeIf {
    it.captions == style.templateId && effects.viral && autoGraphics && grade.filter == ColorFilterKind.NONE && it in EditStyle.starts
}

object EditStyles {
    /**
     * [p] edited in one of [EditStyle.starts]: its captions, what lands on screen and how the camera moves.
     * Cuts, colour and everything the person added themselves stay.
     */
    fun start(p: Project, style: EditStyle): Project {
        val titles = style == EditStyle.CREATOR
        val s = p.withCaptionStyle(template(style, p)).copy(
            autoTitles = titles, autoGraphics = true,
            // Titles carry the energy, so nothing else jumps around them.
            effects = p.effects.copy(viral = true, emojiPops = !titles),
        )
        // Not captioned yet: the rest is added once the words are there.
        if (s.groups.isEmpty()) return s
        val zooms = s.zooms.filterNot { it.auto } + if (s.autoZoom) EmphasisDetector.autoZooms(s.groups, calm = s.titlesOn) else emptyList()
        return GraphicDetector.refreshed(s.copy(zooms = zooms.sortedBy { it.atMs })).withDerived()
    }

    /** Applies [style] to [p]. Captions moved by hand keep their spot. */
    fun apply(p: Project, style: EditStyle): Project {
        val e = p.effects
        // A video that isn't mostly talking keeps its action, whatever the style.
        val cuts = p.cutSilences || !p.allAction
        return when (style) {
            EditStyle.CREATOR, EditStyle.POPUPS -> start(p, style).let {
                it.copy(
                    grade = ColorGrade(),
                    effects = it.effects.copy(punchCuts = true, vignette = false, cinemaBars = false, progressBar = false, fadeIn = false, fadeOut = false),
                    cutSilences = cuts, cutFillers = true,
                )
            }.withDerived()
            EditStyle.TUTORIAL -> p.withCaptionStyle(template(style, p).copy(position = CaptionPosition.LOWER_THIRD, size = CaptionSize.L))
                .copy(
                    grade = ColorGrade(ColorFilterKind.GOLDEN, intensity = 0.35f, contrast = 0.08f),
                    effects = e.copy(viral = false, punchCuts = true, emojiPops = false, graphicLook = GraphicLook.LIGHT, progressBar = true, vignette = false, cinemaBars = false),
                    cutSilences = cuts, cutFillers = true,
                    // Explainer looks: lists tick off, steps get "STEP 2 / 6" labels, the title becomes a heading.
                    graphics = explainer(p.graphics),
                ).withDerived()
            // Loud captions and a jumping camera don't share the screen with titles.
            EditStyle.HYPE -> p.withCaptionStyle(template(style, p)).let { if (it.titlesOn) GraphicDetector.refreshed(it.copy(autoTitles = false)) else it }
                .copy(
                    grade = ColorGrade(ColorFilterKind.VIVID, intensity = 0.8f, contrast = 0.15f),
                    effects = e.copy(viral = true, punchCuts = true, emojiPops = true, graphicLook = GraphicLook.COLOR, vignette = false, cinemaBars = false),
                    cutSilences = cuts, cutFillers = true,
                ).withDerived()
            EditStyle.PODCAST -> p.withCaptionStyle(template(style, p))
                .copy(
                    grade = ColorGrade(ColorFilterKind.CINEMA, intensity = 0.55f),
                    effects = e.copy(viral = false, punchCuts = false, emojiPops = false, graphicLook = GraphicLook.DARK, vignette = true, cinemaBars = false, progressBar = false),
                    cutSilences = cuts, cutFillers = true,
                ).withDerived()
            EditStyle.STORY -> p.withCaptionStyle(template(style, p).copy(size = CaptionSize.L))
                .copy(
                    grade = ColorGrade(ColorFilterKind.WARM, intensity = 0.7f, saturation = -0.05f),
                    effects = e.copy(viral = false, punchCuts = false, emojiPops = false, graphicLook = GraphicLook.DARK, vignette = true, fadeIn = true, fadeOut = true, cinemaBars = false),
                    cutSilences = cuts, cutFillers = true,
                ).withDerived()
            EditStyle.BUSINESS -> p.withCaptionStyle(template(style, p))
                .copy(
                    grade = ColorGrade(ColorFilterKind.COOL, intensity = 0.45f, contrast = 0.1f),
                    effects = e.copy(viral = true, punchCuts = true, emojiPops = false, graphicLook = GraphicLook.DARK, vignette = false, cinemaBars = false),
                    cutSilences = cuts, cutFillers = true,
                ).withDerived()
        }
    }

    /** The tutorial look for pop-ups the app placed; ones the person styled themselves stay. */
    private fun explainer(graphics: List<Graphic>): List<Graphic> {
        val steps = graphics.count { it.type == GraphicType.STEP }
        return graphics.map { g ->
            when {
                g.type == GraphicType.LIST && g.design < 0 -> g.copy(design = 3)
                g.type == GraphicType.STEP && g.design < 0 -> g.copy(design = 3, fromValue = g.fromValue ?: steps.takeIf { it >= g.value.toInt() }?.toDouble())
                g.type == GraphicType.TEXT && g.design == 1 && g.atMs < 1500 -> g.copy(design = 3)
                else -> g
            }
        }
    }

    /** The captions that go with [style], keeping where the user placed captions. */
    private fun template(style: EditStyle, p: Project): CaptionStyle =
        (Templates.byId(style.captions)?.style ?: CaptionStyle(templateId = style.captions)).copy(place = p.style.place)
}

/**
 * The project with caption [style]; when the words per caption change, captions are regrouped and
 * ones moved on their own keep their spot (matched by time).
 */
fun Project.withCaptionStyle(style: CaptionStyle): Project {
    if (style.wordsPerLine == this.style.wordsPerLine) return copy(style = style)
    val placed = groups.filter { it.place != null }
    val regrouped = EmphasisDetector.markKeys(CaptionGrouper.group(groups.flatMap { it.words }, style.wordsPerLine)).map { g ->
        g.copy(place = placed.firstOrNull { g.startMs in it.startMs until it.endMs.coerceAtLeast(it.startMs + 1) }?.place)
    }
    return copy(style = style, groups = regrouped)
}
