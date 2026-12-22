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
    private fun c(hex: Long) = hex.toInt()

    private val builtIn: List<CaptionTemplate> = listOf(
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
