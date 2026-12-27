package com.reelcap.app.data

enum class TemplateCategory(val label: String) { VIRAL("Viral"), PODCAST("Podcast"), MINIMAL("Minimal"), KARAOKE("Karaoke") }

data class CaptionTemplate(
    val id: String,
    val name: String,
    val category: TemplateCategory,
    val style: CaptionStyle,
    val sample: String,
    val description: String,
)

/** Built-in caption templates, all of them on every plan. */
object Templates {
    /** The style that goes with titles: what new videos start with. */
    const val CREATOR = "creator"

    private fun c(hex: Long) = hex.toInt()

    private val builtIn: List<CaptionTemplate> = listOf(
        CaptionTemplate(CREATOR, "Creator", TemplateCategory.VIRAL,
            CaptionStyle(CaptionStyleType.MINIMAL, CaptionFont.GEIST, c(0xFFFFD42E), uppercase = false, animation = CaptionAnimation.FADE, templateId = CREATOR,
                look = CaptionLook(CaptionLook.SPOKEN, outline = 0.04f, outlineColor = c(0xB30B0B0D), soft = 0.3f, pop = 1f)),
            "Small words, big titles", "Small and clean, leaves room for titles"),
        CaptionTemplate("creator_plate", "Live Plate", TemplateCategory.VIRAL,
            CaptionStyle(CaptionStyleType.MINIMAL, CaptionFont.GEIST, c(0xFFFFD42E), wordsPerLine = 4, uppercase = false, animation = CaptionAnimation.FADE, templateId = "creator_plate",
                look = CaptionLook(CaptionLook.SPOKEN, panel = c(0xEB0B0B0D), corner = 0.42f, soft = 0f, pop = 1f, ahead = 0.42f)),
            "Words light up as you talk", "A black plate, words wake up as they're said"),
        CaptionTemplate("bold_pop", "Bold Pop", TemplateCategory.VIRAL,
            CaptionStyle(CaptionStyleType.BOLD_POP, CaptionFont.GEIST_BLACK, c(0xFFFF8A63), templateId = "bold_pop"),
            "This is how you go viral", "Punchy words that pop on every beat"),
        CaptionTemplate("hormozi", "Money Talk", TemplateCategory.VIRAL,
            CaptionStyle(CaptionStyleType.BOLD_POP, CaptionFont.ANTON, c(0xFFFFD23F), size = CaptionSize.L, wordsPerLine = 2, templateId = "hormozi"),
            "Stop wasting your money", "Big condensed type, yellow key words"),
        CaptionTemplate("box_slide", "Box Slide", TemplateCategory.VIRAL,
            CaptionStyle(CaptionStyleType.BOX, CaptionFont.MONTSERRAT, c(0xFFFFD23D), templateId = "box_slide"),
            "Watch this until the end", "A highlight box glides between words"),
        CaptionTemplate("neon_glow", "Neon Glow", TemplateCategory.VIRAL,
            CaptionStyle(CaptionStyleType.GLOW, CaptionFont.POPPINS, c(0xFF3DD6FF), animation = CaptionAnimation.BOUNCE, templateId = "neon_glow"),
            "Nobody talks about this", "Glowing active word, bouncy entry"),
        CaptionTemplate("one_word", "One Word", TemplateCategory.VIRAL,
            CaptionStyle(CaptionStyleType.BOLD_POP, CaptionFont.BEBAS, c(0xFFFF6B4A), size = CaptionSize.XL, wordsPerLine = 1, position = CaptionPosition.MIDDLE, templateId = "one_word"),
            "One word at a time", "Single huge words, center screen"),
        CaptionTemplate("karaoke_sweep", "Karaoke", TemplateCategory.KARAOKE,
            CaptionStyle(CaptionStyleType.KARAOKE, CaptionFont.GEIST_BLACK, c(0xFFFFD23D), animation = CaptionAnimation.FADE, templateId = "karaoke_sweep"),
            "Sing along with every word", "Color sweeps through as you speak"),
        CaptionTemplate("karaoke_lime", "Sun Sweep", TemplateCategory.KARAOKE,
            CaptionStyle(CaptionStyleType.KARAOKE, CaptionFont.MONTSERRAT, c(0xFFFFD23F), wordsPerLine = 4, animation = CaptionAnimation.SLIDE, templateId = "karaoke_lime"),
            "Every word lights up on time", "Four words, yellow fill"),
        CaptionTemplate("podcast_clean", "Podcast Clean", TemplateCategory.PODCAST,
            CaptionStyle(CaptionStyleType.BOX, CaptionFont.INTER, c(0xFFFFFFFF), wordsPerLine = 4, uppercase = false, animation = CaptionAnimation.FADE, templateId = "podcast_clean"),
            "So here is what I learned", "Calm white box, sentence case"),
        CaptionTemplate("podcast_duo", "Interview", TemplateCategory.PODCAST,
            CaptionStyle(CaptionStyleType.BOLD_POP, CaptionFont.POPPINS, c(0xFFFFD23D), wordsPerLine = 4, uppercase = false, position = CaptionPosition.MIDDLE, animation = CaptionAnimation.SLIDE, templateId = "podcast_duo"),
            "That changed everything for me", "Center captions for two-shot clips"),
        CaptionTemplate("outline_pop", "Outline", TemplateCategory.MINIMAL,
            CaptionStyle(CaptionStyleType.OUTLINE, CaptionFont.GEIST_BLACK, c(0xFFFF8A63), templateId = "outline_pop"),
            "Less is more sometimes", "Hollow words, filled when spoken"),
        CaptionTemplate("minimal_soft", "Minimal", TemplateCategory.MINIMAL,
            CaptionStyle(CaptionStyleType.MINIMAL, CaptionFont.INTER, c(0xFFFFFFFF), wordsPerLine = 4, uppercase = false, animation = CaptionAnimation.FADE, templateId = "minimal_soft"),
            "Quiet captions that stay out of the way", "Small, soft, no stroke"),
        CaptionTemplate("typewriter", "Typewriter", TemplateCategory.MINIMAL,
            CaptionStyle(CaptionStyleType.MINIMAL, CaptionFont.GEIST_BLACK, c(0xFFFF8A63), wordsPerLine = 4, animation = CaptionAnimation.TYPEWRITER, position = CaptionPosition.MIDDLE, templateId = "typewriter"),
            "Words appear as you say them", "Word by word, as spoken"),
        CaptionTemplate("top_hook", "Top Story", TemplateCategory.PODCAST,
            CaptionStyle(CaptionStyleType.GLOW, CaptionFont.MONTSERRAT, c(0xFFFF6B4A), position = CaptionPosition.TOP, templateId = "top_hook"),
            "Here is the full story", "Captions up top, coral glow"),
        CaptionTemplate("marker", "Highlighter", TemplateCategory.VIRAL,
            CaptionStyle(CaptionStyleType.BOX, CaptionFont.MONTSERRAT, c(0xFFFFD23D), uppercase = false, templateId = "marker",
                look = CaptionLook(CaptionLook.MARKER, soft = 0.14f, pop = 1.03f)),
            "This part really matters", "A marker swipes over each word"),
        CaptionTemplate("comic", "Comic", TemplateCategory.VIRAL,
            CaptionStyle(CaptionStyleType.BOLD_POP, CaptionFont.ANTON, c(0xFFFFD23D), size = CaptionSize.L, wordsPerLine = 2, templateId = "comic",
                look = CaptionLook(outline = 0.09f, shadowX = 0.07f, shadowY = 0.09f, shadowColor = c(0xFFDE3C28), soft = 0f, tilt = -4f, pop = 1.12f)),
            "Wait for the ending", "Tilted type with a thick red shadow"),
        CaptionTemplate("sunset", "Sunset", TemplateCategory.VIRAL,
            CaptionStyle(CaptionStyleType.BOLD_POP, CaptionFont.POPPINS, c(0xFFFFD84A), templateId = "sunset",
                look = CaptionLook(outline = 0.05f, highlightTo = c(0xFFFF4D2E), soft = 0.16f, pop = 1.1f)),
            "Start before you feel ready", "Yellow melts into red as you speak"),
        CaptionTemplate("clean_bar", "Clean Bar", TemplateCategory.PODCAST,
            CaptionStyle(CaptionStyleType.MINIMAL, CaptionFont.INTER, c(0xFFFFD23D), wordsPerLine = 4, uppercase = false, animation = CaptionAnimation.FADE, templateId = "clean_bar",
                look = CaptionLook(panel = c(0xE6111114), corner = 0.36f, soft = 0f, pop = 1f)),
            "Here is what nobody told me", "A dark plate that reads on any video"),
        CaptionTemplate("reveal", "Reveal", TemplateCategory.MINIMAL,
            CaptionStyle(CaptionStyleType.MINIMAL, CaptionFont.GEIST_BLACK, c(0xFFFF6B4A), size = CaptionSize.L, uppercase = false, templateId = "reveal",
                look = CaptionLook(CaptionLook.UNDERLINE, soft = 0.16f, enter = "rise", pop = 1f, spacing = -0.02f)),
            "One idea at a time", "Words rise in, underlined as you say them"),
        CaptionTemplate("colour_pop", "Colour Pop", TemplateCategory.KARAOKE,
            CaptionStyle(CaptionStyleType.BOLD_POP, CaptionFont.MONTSERRAT, c(0xFFFFD23D), templateId = "colour_pop",
                look = CaptionLook(outline = 0.085f, colors = listOf(c(0xFFFFD23D), c(0xFF4CC9F0), c(0xFFFF6B4A), c(0xFF5BE38B)), pop = 1.12f)),
            "Every word gets its own colour", "Four colours take turns"),
    )

    /** Templates delivered over the air (see [com.reelcap.app.update.Live]), after the built-in ones. */
    @Volatile private var live: List<CaptionTemplate> = emptyList()

    /** Ids taken out of the lists over the air. Videos already using one keep it. */
    @Volatile private var hidden: Set<String> = emptySet()

    fun setLive(templates: List<CaptionTemplate>, hide: Set<String> = emptySet()) {
        live = templates.distinctBy { it.id }.filter { t -> builtIn.none { it.id == t.id } }
        hidden = hide
    }

    /** What people can pick from. Never empty: hiding everything is taken as a mistake. */
    val all: List<CaptionTemplate> get() = (builtIn + live).let { l -> l.filterNot { it.id in hidden }.ifEmpty { l } }

    fun byId(id: String?): CaptionTemplate? = (builtIn + live).firstOrNull { it.id == id }
}
