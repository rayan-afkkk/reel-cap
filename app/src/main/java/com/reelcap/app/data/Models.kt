package com.reelcap.app.data

import kotlinx.serialization.Serializable

/** A transcribed word. Times are in SOURCE video time (before any cuts). */
@Serializable
data class Word(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val prob: Float = 1f,
    val isKey: Boolean = false,
    val rms: Float = 0f,
)

/** A caption shown on screen at once (2–4 words). Times in SOURCE time. */
@Serializable
data class CaptionGroup(
    val id: String,
    val words: List<Word>,
    /** Where this one caption sits, if it was moved on its own; null follows the project's placement. */
    val place: CaptionPlace? = null,
) {
    val startMs: Long get() = words.firstOrNull()?.startMs ?: 0
    val endMs: Long get() = words.lastOrNull()?.endMs ?: 0
    val text: String get() = words.joinToString(" ") { it.text }
}

@Serializable
data class Segment(val startMs: Long, val endMs: Long, val speed: Float = 1f) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0)
    /** How long this part lasts once played at [speed]. */
    val editedMs: Long get() = if (speed == 1f) durationMs else (durationMs / speed).toLong()
    operator fun contains(t: Long) = t in startMs until endMs
}

/** A zoom punch-in centred on [atMs] (SOURCE time). */
@Serializable
data class Zoom(
    val id: String,
    val atMs: Long,
    val holdMs: Long = 700,
    val scale: Float = 1.15f,
    val auto: Boolean = true,
)

/** A sound effect placed on the video, at [atMs] of the source video. */
@Serializable
data class SoundCue(
    val id: String,
    val kind: String,
    val atMs: Long,
    val volume: Float = 1f,
)

/**
 * The sound effects Edio offers: made from shaped noise and clicks (scripts/make_sfx.py), with no
 * notes or melody, so none of them is music. Files live in assets/sfx/<id>.m4a.
 */
object SoundEffects {
    data class Effect(val id: String, val label: String)

    val all = listOf(
        Effect("whoosh", "Whoosh"),
        Effect("swoosh", "Swoosh"),
        Effect("pop", "Pop"),
        Effect("click", "Click"),
        Effect("tap", "Tap"),
        Effect("camera", "Camera"),
        Effect("impact", "Impact"),
        Effect("riser", "Riser"),
        Effect("typing", "Typing"),
        Effect("paper", "Paper"),
        Effect("glitch", "Glitch"),
    )

    /** The ones people can pick (some may be taken away over the air). */
    val offered: List<Effect> get() {
        val hide = com.reelcap.app.update.Live.current.ui.hideSounds.map { it.trim().lowercase() }
        return if (hide.isEmpty()) all else all.filterNot { it.id in hide }.ifEmpty { all }
    }

    fun label(id: String) = all.firstOrNull { it.id == id }?.label ?: id.replaceFirstChar { it.uppercase() }
    fun asset(id: String) = "sfx/$id.m4a"
}

enum class Status { DRAFT, EXPORTED }

enum class Stage { IMPORTING, PROCESSING, READY, FAILED }

enum class CaptionStyleType(val label: String) {
    BOLD_POP("Bold Pop"), KARAOKE("Karaoke"), MINIMAL("Minimal"), OUTLINE("Outline"), BOX("Box"), GLOW("Glow")
}

enum class CaptionFont(val label: String) {
    GEIST_BLACK("Geist Black"), GEIST("Geist"), MONTSERRAT("Montserrat"), ANTON("Anton"), BEBAS("Bebas Neue"), POPPINS("Poppins"), INTER("Inter Black")
}

enum class CaptionSize(val label: String, val factor: Float) {
    S("S", 0.82f), M("M", 1f), L("L", 1.18f), XL("XL", 1.4f)
}

enum class CaptionPosition(val label: String, val yFraction: Float) {
    TOP("Top", 0.22f), MIDDLE("Middle", 0.5f), LOWER_THIRD("Lower third", 0.72f)
}

/**
 * Where captions sit on the frame: centre as fractions of the frame ([x] across, [y] down) and a size
 * multiplier on top of [CaptionSize].
 */
@Serializable
data class CaptionPlace(val x: Float = 0.5f, val y: Float = 0.72f, val scale: Float = 1f) {
    fun clamped() = CaptionPlace(x.coerceIn(0.12f, 0.88f), y.coerceIn(0.08f, 0.92f), scale.coerceIn(MIN_SCALE, MAX_SCALE))

    companion object {
        const val MIN_SCALE = 0.5f
        const val MAX_SCALE = 2.2f
    }
}

enum class CaptionAnimation(val label: String) {
    POP("Pop"), BOUNCE("Bounce"), FADE("Fade"), SLIDE("Slide"), TYPEWRITER("Typewriter")
}

@Serializable
data class CaptionStyle(
    val type: CaptionStyleType = CaptionStyleType.BOLD_POP,
    val font: CaptionFont = CaptionFont.GEIST_BLACK,
    @Serializable(with = ColorInt::class) val highlightColor: Int = 0xFFFF8A63.toInt(),
    @Serializable(with = ColorInt::class) val textColor: Int = 0xFFFFFFFF.toInt(),
    val size: CaptionSize = CaptionSize.M,
    val position: CaptionPosition = CaptionPosition.LOWER_THIRD,
    val wordsPerLine: Int = 3,
    val uppercase: Boolean = true,
    val animation: CaptionAnimation = CaptionAnimation.POP,
    val templateId: String? = null,
    /** Free placement for all captions (dragged on the preview); null uses [position]. */
    val place: CaptionPlace? = null,
    /** A recipe for how the words are drawn, instead of [type]. New ones can arrive over the air. */
    val look: CaptionLook? = null,
) {
    /** Where every caption sits unless one was moved on its own. */
    val basePlace: CaptionPlace get() = place ?: CaptionPlace(y = position.yFraction)
}

@Serializable
data class Effects(
    /**
     * The viral pass: the camera jumps between wide, tight and off-centre framings at cuts and every couple
     * of seconds, creeps in between, opens with a quick zoom-out; strong words land with a shake and a
     * big-word slam; section breaks flash. On for new projects.
     */
    val viral: Boolean = true,
    val emojiPops: Boolean = true,
    val progressBar: Boolean = false,
    val hookText: String = "",
    val hookDurationMs: Long = 2800,
    val graphicLook: GraphicLook = GraphicLook.AUTO,
    val vignette: Boolean = false,
    val fadeIn: Boolean = false,
    val fadeOut: Boolean = false,
    /** Black letterbox bars top and bottom. */
    val cinemaBars: Boolean = false,
    /** Alternate a tight and wide framing at every cut so jump cuts feel intentional. */
    val punchCuts: Boolean = false,
    /** Camera follow: the frame pans (and if needed zooms) to keep the speaker framed as they move. */
    val follow: Boolean = false,
    /** Where the speaker's head usually is, top and bottom, as fractions of the frame height; -1 when not known. */
    val headTop: Float = -1f,
    val headBottom: Float = -1f,
    /** A small icon or handle that stays in one corner through the whole video, when the person asks for one. */
    val badge: CornerBadge? = null,
)

enum class Corner(val label: String) {
    TOP_LEFT("top left"), TOP_RIGHT("top right"), BOTTOM_LEFT("bottom left"), BOTTOM_RIGHT("bottom right");

    val left: Boolean get() = this == TOP_LEFT || this == BOTTOM_LEFT
    val top: Boolean get() = this == TOP_LEFT || this == TOP_RIGHT

    companion object {
        /** "top-right", "Bottom Left", "left"…; null when it names no corner. */
        fun parse(text: String): Corner? {
            val t = text.lowercase()
            if (listOf("top", "bottom", "left", "right").none { it in t }) return null
            val top = "bottom" !in t
            return if ("left" in t) (if (top) TOP_LEFT else BOTTOM_LEFT) else (if (top) TOP_RIGHT else BOTTOM_RIGHT)
        }
    }
}

/** [icon] is a TopicIcons name, [text] a short handle; at least one is set. [bg] is white when null. */
@Serializable
data class CornerBadge(val icon: String = "", val text: String = "", val corner: Corner = Corner.TOP_RIGHT, val bg: Int? = null)

/**
 * Where the speaker's face is through the video, for camera follow: face centres as fractions of the
 * upright frame, sampled every [stepMs] of SOURCE time; -1 where no face was found.
 */
@Serializable
data class SubjectTrack(val stepMs: Long, val x: List<Float>, val y: List<Float>)

enum class ColorFilterKind(val label: String) {
    NONE("Original"), VIVID("Vivid"), WARM("Warm"), COOL("Cool"), GOLDEN("Golden"),
    CINEMA("Cinema"), FADE("Fade"), MATTE("Matte"), MONO("B&W"), NOIR("Noir"),
}

/** Color look for the main video: a preset filter plus fine adjustments, each -1..1 (0 = untouched). */
@Serializable
data class ColorGrade(
    val filter: ColorFilterKind = ColorFilterKind.NONE,
    val intensity: Float = 1f,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
) {
    val isIdentity: Boolean get() = (filter == ColorFilterKind.NONE || intensity <= 0f) &&
        brightness == 0f && contrast == 0f && saturation == 0f && warmth == 0f
}

@Serializable
data class AudioSettings(val volume: Float = 1f, val keepOriginal: Boolean = true)

enum class Resolution(val label: String, val shortSide: Int) { P720("720p", 720), P1080("1080p", 1080), P2160("4K", 2160) }

@Serializable
data class ExportSettings(
    val resolution: Resolution = Resolution.P1080,
    val fps: Int = 30,
    /** AUTO keeps the video's own shape: portrait fills 9:16, landscape stays landscape. */
    val frame: FrameMode = FrameMode.AUTO,
)

@Serializable
enum class FrameMode(val label: String) { AUTO("Auto"), VERTICAL("9:16"), ORIGINAL("Original"), PORTRAIT("4:5"), SQUARE("1:1"), WIDE("16:9") }

enum class Language(val code: String, val label: String) {
    AUTO("auto", "Auto"), ENGLISH("en", "English"),
    FRENCH("fr", "French"), GERMAN("de", "German"), HINDI("hi", "Hindi"), INDONESIAN("id", "Indonesian"), ITALIAN("it", "Italian"),
    PORTUGUESE("pt", "Portuguese"), SPANISH("es", "Spanish"), TURKISH("tr", "Turkish"), URDU("ur", "Urdu");

    companion object {
        /** Languages whose captions can be written in A to Z letters or their own. */
        fun twoScripts(language: Language, detected: String? = null) =
            language == HINDI || language == URDU || (language == AUTO && (detected == HINDI.code || detected == URDU.code))
    }
}

/** How Urdu/Hindi captions are written. */
enum class ScriptMode(val label: String) { ROMAN("A to Z"), NATIVE("Original") }

@Serializable
enum class GraphicType(val label: String, val designs: List<String>) {
    CHART("Chart", listOf("Bars", "Line", "Candles")),
    COUNTER("Counter", listOf("Card", "Big", "Ticker")),
    PERCENT("Percent", listOf("Ring", "Bar", "Gauge")),
    /** A step number; [Graphic.fromValue] is the number of steps for "STEP 2 / 6". */
    STEP("Step", listOf("Badge", "Numeral", "Checklist", "Step label")),
    CALLOUT("Callout", listOf("Tag", "Highlight", "Bubble")),
    /** Free text. Heading, Full card and Prompt show [Graphic.prefix] as a small line above, if set; a notification is described in NoticeRenderer. */
    TEXT("Text", listOf("Bold", "Box", "Outline", "Heading", "Full card", "Prompt", "Notification", "Sticker")),
    /** Two things side by side: names in [Graphic.label] as "A | B", amounts in fromValue (A) and value (B). */
    COMPARE("Compare", listOf("Versus", "Before/After", "Bars")),
    /** A score: value out of fromValue (5 or 10 when unset). */
    RATING("Rating", listOf("Stars", "Score", "Meter")),
    /** Followers, likes or views counting up; label is a handle or short text. */
    SOCIAL("Social", listOf("Followers", "Likes", "Views")),
    /** A few items revealed one by one; label holds one item per line. */
    LIST("List", listOf("Bullets", "Cards", "Numbered", "Ticks")),
    /** "Follow for more" style prompt, usually at the end. */
    CTA("Call to action", listOf("Follow", "Subscribe", "Save")),
    /** A quote on screen; label is the quote, prefix the name. */
    QUOTE("Quote", listOf("Card", "Big", "Post")),
    TOPIC("Topic", listOf("Glass", "Burst", "Icon pop", "Sticker", "Tag", "Card", "Stack")),
    /**
     * A full-screen scene: the picture becomes an animated scene for a moment while the voice goes on.
     * What each design reads is listed in [SceneKind].
     */
    SCENE("Scene", listOf("Big words", "Number", "Chart", "List", "Versus", "Quote", "With you", "Topic")),
    /** Words above the speaker that land as they're said, made of [Graphic.rows]. */
    TITLE("Title", listOf("Bold", "Clean")),
    /** The person's own photo or logo, [Graphic.file]; [Graphic.value] is its width over its height. */
    IMAGE("Picture", listOf("Plain", "Rounded", "Circle", "Full frame")),
    ;

    /** Shows its text as typed (not forced to capitals) and allows longer text. */
    val freeform: Boolean get() = this == TEXT || this == LIST || this == QUOTE || this == CTA || this == COMPARE || this == SOCIAL || this == TOPIC || this == SCENE || this == TITLE
    /** Has a number the user can edit. */
    val numeric: Boolean get() = this != IMAGE && this != CALLOUT && this != TEXT && this != LIST && this != CTA && this != QUOTE && this != TOPIC && this != SCENE && this != TITLE
}

/** What one row of a title looks like. */
@Serializable
enum class TitleKind(val label: String) {
    /** Tall white capitals. */
    LINE("White"),
    /** Bigger, in the highlight colour. */
    BIG("Colour"),
    SMALL("Small"),
    /** A little label over the words, like "STEP 01". */
    CHIP("Label"),
    /** A tilted tag that stamps in. */
    STAMP("Stamp"),
    /** A dark pill, with an icon if there is one. */
    PILL("Dark pill"),
    /** A white card with an icon. */
    CARD("White card"),
    /** A dark pill with a red cross, or a green tick. */
    NO("Crossed"),
    YES("Ticked"),
    /** An icon on a tile, with its name under it if there is one. */
    ICON("Icon"),
    /** Stars out of five: the text is the score. */
    STARS("Stars"),
    /** A bar in as many parts as the number in the text. */
    BAR("Bar"),
    /** Numbered dots, "2/3" lights up the second of three; "0/3" none. */
    DOTS("Dots"),
    /** A phone notification: "Mum: where are you?" */
    NOTE("Message"),
    /** An arrow, then the text in the highlight colour. */
    TO("Arrow");

    /** Drawn in tall capitals. */
    val display: Boolean get() = this == LINE || this == BIG || this == SMALL || this == STAMP || this == TO
}

/** A line drawn by hand over a row: under the words, or through them. */
@Serializable
enum class TitleMark(val label: String) { NONE("No line"), UNDERLINE("Underline"), STRIKE("Crossed out") }

/** One row of a title. [atMs] and [markMs] count from the start of the title, in SOURCE time, so each row stays on its word. */
@Serializable
data class TitleRow(
    val text: String,
    val kind: TitleKind = TitleKind.LINE,
    val atMs: Long = 0,
    /** A TopicIcons name, for the kinds that show one. */
    val icon: String = "",
    val mark: TitleMark = TitleMark.NONE,
    val markMs: Long = 0,
    /** Next to the row before it instead of under it. */
    val beside: Boolean = false,
)

/** The full-screen scenes, as [Graphic.design] of a [GraphicType.SCENE], and the fields each one shows. */
object SceneKind {
    /** [Graphic.label] in words that fill the frame, each landing as it's said. */
    const val WORDS = 0
    /** [Graphic.value] counting up (from fromValue), label under it. */
    const val NUMBER = 1
    /** A line climbing from fromValue to value; label is the title. */
    const val CHART = 2
    /** Items, one per line in label, under the title in [Graphic.prefix]. */
    const val LIST = 3
    /** "A | B" in label, with amounts in fromValue (A) and value (B) if there are any. */
    const val VERSUS = 4
    /** label is the quote, prefix the name. */
    const val QUOTE = 5
    /** The speaker shrinks into a card, next to the title (prefix) and points (label, one per line). */
    const val WITH_YOU = 6
    /** What's being talked about: the icon named in [Graphic.suffix] drawing itself, huge, with label under it. */
    const val ICON = 7
    /** Drawn from scratch by Spark for this one moment: [Graphic.art] is the drawing, label its name. Not in the list to pick from. */
    const val DRAWN = 8
}

/** Colour theme for all motion graphics in a project. */
enum class GraphicLook(val label: String) { AUTO("Auto"), DARK("Dark"), LIGHT("Light"), COLOR("Color") }

/**
 * An animated pop-up graphic (chart, counter, ring, step badge, callout). [atMs] is in SOURCE
 * time so it stays on the words that triggered it.
 */
@Serializable
data class Graphic(
    val id: String,
    val type: GraphicType,
    val atMs: Long,
    val durationMs: Long = 2400,
    val value: Double = 0.0,
    /** Starting value for "from X to Y" charts, or the low end of a range counter ("3–4 months"). */
    val fromValue: Double? = null,
    /** Charts: how long after appearing the card climbs from [fromValue] to [value] (when the second amount is spoken). */
    val revealMs: Long = 0,
    val prefix: String = "",
    val suffix: String = "",
    val label: String = "",
    val auto: Boolean = true,
    /** Centre on screen as a fraction of width/height; negative = default spot. */
    val x: Float = -1f,
    val y: Float = -1f,
    /** User resize and rotation (degrees), set by dragging on the preview. */
    val scale: Float = 1f,
    val rotation: Float = 0f,
    /** Which look of this type (see [GraphicType.designs]); negative = picked automatically per graphic. */
    val design: Int = -1,
    /** How fast its animation plays: 2 comes in, counts and goes out twice as fast; 0.5 at half speed. */
    val animSpeed: Float = 1f,
    /** A design that came over the air, kept with the video; it takes the place of [design]. */
    val live: PopupDesign? = null,
    /** Background of a scene or a text's box, or a title's highlight; null follows the project look. */
    val tint: Int? = null,
    /** Colour and typeface of a text; null is the design's own. */
    val ink: Int? = null,
    val font: CaptionFont? = null,
    /** A scene Spark drew itself, see [com.reelcap.app.caption.SceneArt]. */
    val art: String? = null,
    /** What a title is made of, top to bottom. */
    val rows: List<TitleRow> = emptyList(),
    /** A picture: its file in the project's pictures folder. */
    val file: String = "",
    /** A picture that stays for the whole video, however that is cut; [atMs] and [durationMs] then say nothing. */
    val always: Boolean = false,
    /** A scene with the speaker cut out and standing in front of it. */
    val front: Boolean = false,
) {
    /** The person's own photo or logo, on a layer of its own under the captions. */
    val isPicture: Boolean get() = type == GraphicType.IMAGE
    val fillsFrame: Boolean get() = isPicture && design == PICTURE_FULL
    val isScene: Boolean get() = type == GraphicType.SCENE
    /** Takes the whole frame, so there is nothing to drag or resize. */
    val wholeFrame: Boolean get() = isScene || fillsFrame
    val isTitle: Boolean get() = type == GraphicType.TITLE
    /** A phone notification, on a layer of its own over everything else. */
    val isNotice: Boolean get() = type == GraphicType.TEXT && design == NOTICE_DESIGN && live == null
    /** An emoji on its own, drawn big. */
    val isSticker: Boolean get() = type == GraphicType.TEXT && design == STICKER_DESIGN && live == null
    /** Words typed onto the video: a text that isn't a sticker or a notification. */
    val isText: Boolean get() = type == GraphicType.TEXT && !isNotice && !isSticker
    /** A card over the video: not a title, a scene or a plain text. */
    val isPopUp: Boolean get() = !isTitle && !isScene && !isPicture && type != GraphicType.TEXT
}

/** Places in the designs of [GraphicType.IMAGE]. */
const val PICTURE_PLAIN = 0
const val PICTURE_ROUNDED = 1
const val PICTURE_CIRCLE = 2
const val PICTURE_FULL = 3

/**
 * A photo or logo the person gave this project, in the chat or with the Picture tool. Its place in [Project.pictures]
 * is the number the chat calls it by. It shows only where a [Graphic] or the [Backdrop] uses it.
 */
@Serializable
data class Picture(val file: String, val width: Int, val height: Int, val seeThrough: Boolean = false) {
    val aspect: Float get() = width.coerceAtLeast(1).toFloat() / height.coerceAtLeast(1)
}

@Serializable
enum class BackdropKind { STUDIO, COLOR, PICTURE, BLUR }

/** What is behind the person instead of the room they were filmed in. */
@Serializable
data class Backdrop(
    val kind: BackdropKind = BackdropKind.STUDIO,
    /** For [BackdropKind.COLOR]. */
    val color: Int = 0,
    /** For [BackdropKind.PICTURE]: a file in the project's pictures folder. */
    val file: String = "",
) {
    /** Says which one it is, in letters a file name can have. */
    val code: String get() = when (kind) {
        BackdropKind.COLOR -> "c" + Integer.toHexString(color)
        BackdropKind.PICTURE -> "p" + file.substringBeforeLast('.')
        BackdropKind.BLUR -> "blur"
        BackdropKind.STUDIO -> "studio"
    }
}

/** What is behind the person in one part of the video, in SOURCE time; null is the room as filmed. */
@Serializable
data class BackdropPart(val startMs: Long, val endMs: Long, val backdrop: Backdrop? = null)

/** A new background with the time it is there for, in SOURCE time. */
data class BackdropSpan(val fromMs: Long, val toMs: Long, val backdrop: Backdrop)

/** What is behind the person all through the video: one background for all of it, and other ones for parts. */
object BackdropParts {
    /** Every new background there is to make, in order and never two at once. The later of two parts is on top. */
    fun spans(whole: Backdrop?, parts: List<BackdropPart>, durationMs: Long): List<BackdropSpan> {
        val edges = (listOf(0L, durationMs) + parts.flatMap { listOf(it.startMs, it.endMs) }).map { it.coerceIn(0, durationMs) }.distinct().sorted()
        val out = mutableListOf<BackdropSpan>()
        edges.zipWithNext { a, b ->
            val mid = (a + b) / 2
            val part = parts.lastOrNull { mid >= it.startMs && mid < it.endMs }
            val what = (if (part != null) part.backdrop else whole) ?: return@zipWithNext
            val last = out.lastOrNull()
            if (last != null && last.toMs == a && last.backdrop == what) out[out.lastIndex] = last.copy(toMs = b) else out += BackdropSpan(a, b, what)
        }
        return out
    }

    /** [parts] with [b] behind the person from [fromMs] to [toMs], over a video that has [whole] everywhere else. */
    fun with(parts: List<BackdropPart>, whole: Backdrop?, b: Backdrop?, fromMs: Long, toMs: Long): List<BackdropPart> {
        val cut = parts.flatMap { p ->
            if (p.endMs <= fromMs || p.startMs >= toMs) listOf(p)
            else listOf(p.copy(endMs = fromMs), p.copy(startMs = toMs)).filter { it.endMs - it.startMs >= SHORTEST_MS }
        }
        val all = (if (b == whole) cut else cut + BackdropPart(fromMs, toMs, b)).sortedBy { it.startMs }
        // Two in a row with the same one are one.
        val out = mutableListOf<BackdropPart>()
        for (p in all) {
            val last = out.lastOrNull()
            if (last != null && last.backdrop == p.backdrop && p.startMs - last.endMs <= SHORTEST_MS) out[out.lastIndex] = last.copy(endMs = p.endMs) else out += p
        }
        return out
    }

    /** Names the video made with [spans]. The same for a duplicate of the project, and another one once the video itself changes. */
    fun key(spans: List<BackdropSpan>, videoBytes: Long, durationMs: Long): String {
        val one = spans.singleOrNull()?.takeIf { it.fromMs <= 0 && it.toMs >= durationMs }
        val what = one?.backdrop?.code ?: ("s" + spans.joinToString(";") { "${it.fromMs}-${it.toMs}-${it.backdrop.code}" }.let { t ->
            java.security.MessageDigest.getInstance("SHA-256").digest(t.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
        })
        return "$MADE_BY${what}_${videoBytes.toString(36)}_${durationMs.toString(36)}"
    }

    /** Goes up when backgrounds are made in a better way, so the ones made before are made again. */
    private const val MADE_BY = "2"
    const val SHORTEST_MS = 200L
}

/** The place of "Notification" in the designs of [GraphicType.TEXT]. */
const val NOTICE_DESIGN = 6

/** The place of "Sticker" there. */
const val STICKER_DESIGN = 7

@Serializable
enum class BRollKind { VIDEO, IMAGE }

/** Camera move over the B-roll while it's on screen. AUTO varies photos and keeps clips still. */
@Serializable
enum class BRollMotion(val label: String) { AUTO("Auto"), PUSH_IN("Push in"), PULL_OUT("Pull out"), PAN_LEFT("Pan left"), PAN_RIGHT("Pan right"), NONE("Still") }

/** How the B-roll comes in and goes out. */
@Serializable
enum class BRollTransition(val label: String) { FADE("Fade"), CUT("Cut"), ZOOM("Zoom"), SLIDE("Slide") }

/**
 * A cutaway clip or photo shown full-frame over the talking video while the voice keeps playing.
 * [atMs] is anchored in SOURCE time (like zooms) so cuts keep it on the same words;
 * [durationMs] is how long it stays on screen in the edited video. B-roll is always muted.
 */
@Serializable
data class BRoll(
    val id: String,
    val kind: BRollKind,
    /** File name inside the project's broll/ folder. */
    val file: String,
    val atMs: Long = 0,
    val durationMs: Long = 3000,
    /** Where playback starts inside a video clip. */
    val clipStartMs: Long = 0,
    /** Length of the media (0 for photos). */
    val mediaDurationMs: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val motion: BRollMotion = BRollMotion.AUTO,
    val transition: BRollTransition = BRollTransition.FADE,
) {
    val maxDurationMs: Long get() = if (kind == BRollKind.VIDEO) (mediaDurationMs - clipStartMs).coerceAtLeast(300) else 15_000
}

/**
 * A full-screen title card that plays before the video starts ([Project.intro]) or after it ends
 * ([Project.outro]). It adds time to the reel; it never covers the speaker. Only added when asked for.
 */
@Serializable
data class TitleCard(
    val title: String,
    val sub: String = "",
    val durationMs: Long = 2000,
    /** Background colour (ARGB); null is the built-in near-black. */
    val bg: Int? = null,
    /** Title colour (ARGB); null picks white or ink to suit [bg]. */
    val ink: Int? = null,
) {
    fun clamped() = copy(title = title.take(80), sub = sub.take(80), durationMs = durationMs.coerceIn(MIN_MS, MAX_MS))

    /** The background as drawn. */
    val background: Int get() = bg ?: DEFAULT_BG

    /** The title colour as drawn: the chosen one, or white on dark grounds and ink on light ones. */
    val textColor: Int get() = ink ?: if (CardColors.light(background)) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()

    companion object {
        const val MIN_MS = 800L
        const val MAX_MS = 6000L
        const val DEFAULT_BG = 0xFF111114.toInt()
    }
}

/** Colours for title cards: a named palette for the chat and the editor, and hex codes. */
object CardColors {
    /** Picker swatches, in order; the first is the default. */
    val SWATCHES: List<Pair<String, Int>> = listOf(
        "black" to 0xFF111114, "white" to 0xFFFFFFFF, "red" to 0xFFE0301E, "orange" to 0xFFFF7A1A,
        "yellow" to 0xFFFFD23F, "green" to 0xFF1E9E5A, "teal" to 0xFF0F8B8D, "blue" to 0xFF2563EB,
        "navy" to 0xFF14213D, "purple" to 0xFF6D28D9, "pink" to 0xFFFF4F8B, "brown" to 0xFF6B4423,
        "grey" to 0xFF6B7280, "cream" to 0xFFF4EBDD, "gold" to 0xFFC9A227, "maroon" to 0xFF7A1424,
    ).map { it.first to it.second.toInt() }

    private val ALIASES = mapOf(
        "gray" to "grey", "silver" to "grey", "beige" to "cream", "violet" to "purple", "sky" to "blue",
        "darkblue" to "navy", "golden" to "gold", "crimson" to "maroon", "rose" to "pink",
        "lime" to "green", "mint" to "teal", "cyan" to "teal", "dark" to "black", "light" to "white",
        // Urdu / Hindi in Roman script.
        "kala" to "black", "kaala" to "black", "safed" to "white", "laal" to "red", "lal" to "red", "neela" to "blue",
        "hara" to "green", "peela" to "yellow", "narangi" to "orange", "gulabi" to "pink", "jamni" to "purple",
    )

    /** "#RRGGBB", "RRGGBB" or a colour name, as ARGB; null when it isn't one. */
    fun parse(text: String?): Int? {
        val t = text?.trim()?.lowercase()?.replace(" ", "")?.replace("-", "")?.replace("_", "") ?: return null
        if (t.isEmpty()) return null
        val hex = t.removePrefix("#")
        if (hex.length == 6 && hex.all { it.isDigit() || it in 'a'..'f' }) return (0xFF000000 or hex.toLong(16)).toInt()
        named(t)?.let { return it }
        // "dark green", "light blue", "deep red": a shade of a named colour.
        for ((prefix, toward, amount) in SHADES) {
            if (t.startsWith(prefix)) named(t.removePrefix(prefix))?.let { return mix(it, toward, amount) }
        }
        return null
    }

    private fun named(t: String): Int? = (ALIASES[t] ?: t).let { n -> SWATCHES.firstOrNull { it.first == n }?.second }

    private val SHADES = listOf(
        Triple("dark", 0xFF000000.toInt(), 0.45f), Triple("deep", 0xFF000000.toInt(), 0.35f),
        Triple("light", 0xFFFFFFFF.toInt(), 0.45f), Triple("pale", 0xFFFFFFFF.toInt(), 0.6f),
        Triple("bright", 0xFFFFFFFF.toInt(), 0.12f),
    )

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(sh: Int) = (((a shr sh) and 0xFF) * (1 - t) + ((b shr sh) and 0xFF) * t).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** True when dark text reads better than white on [argb]. */
    fun light(argb: Int): Boolean {
        val r = (argb shr 16 and 0xFF) / 255.0; val g = (argb shr 8 and 0xFF) / 255.0; val b = (argb and 0xFF) / 255.0
        return 0.299 * r + 0.587 * g + 0.114 * b > 0.62
    }

    fun hex(argb: Int): String = String.format(java.util.Locale.US, "#%06X", argb and 0xFFFFFF)
}

/** Video left between two cuts that is shorter than this only flashes. */
private const val BLINK_MS = 140L

@Serializable
data class Project(
    val id: String,
    val name: String,
    val sourceUri: String,
    val createdAt: Long,
    val updatedAt: Long,
    val durationMs: Long,
    val status: Status = Status.DRAFT,
    val stage: Stage = Stage.IMPORTING,
    val words: List<Word> = emptyList(),
    val groups: List<CaptionGroup> = emptyList(),
    /** Effective timeline: trim ∩ (not silence when cutSilences) ∩ (not filler when cutFillers). Kept in sync by [withDerived]. */
    val keepSegments: List<Segment> = emptyList(),
    val zooms: List<Zoom> = emptyList(),
    /** Sound effects placed by hand (Sounds tool). */
    val sfx: List<SoundCue> = emptyList(),
    val broll: List<BRoll> = emptyList(),
    val graphics: List<Graphic> = emptyList(),
    val autoGraphics: Boolean = true,
    val graphicsDetected: Boolean = false,
    /** Topic pop-ups were added (projects made before them get them once on open). */
    val topicsDetected: Boolean = false,
    /** Turn the strongest moments into full-screen scenes. Off for projects made before them, so a finished edit doesn't change. */
    val autoScenes: Boolean = false,
    /** Titles above the speaker instead of pop-ups. Off for projects made before them, so a finished edit doesn't change. */
    val autoTitles: Boolean = false,
    /** The "add B-roll to these moments" prompt was shown for this project. */
    val brollPrompted: Boolean = false,
    val style: CaptionStyle = CaptionStyle(),
    val export: ExportSettings = ExportSettings(),
    val effects: Effects = Effects(),
    val grade: ColorGrade = ColorGrade(),
    val audio: AudioSettings = AudioSettings(),
    val silences: List<Segment> = emptyList(),
    val cutSilences: Boolean = true,
    /** The person set [cutSilences] themselves for this video, so the app leaves it as it is. */
    val cutsChosen: Boolean = false,
    /** Parts where what happens matters as much as the talking (a game, a match): pauses in there are not cut. In SOURCE ms. */
    val action: List<Segment> = emptyList(),
    /** Also cut "um", "uh" and repeated words. */
    val cutFillers: Boolean = true,
    /** Cut pauses from 300 ms (not just long ones) for jump-cut pacing. */
    val tightPacing: Boolean = true,
    val autoZoom: Boolean = true,
    val trim: Segment? = null,
    /** Where the user split the video into clips (SOURCE ms). */
    val splits: List<Long> = emptyList(),
    /** Clips the user deleted (SOURCE ranges). */
    val removed: List<Segment> = emptyList(),
    /** Clips the user sped up or slowed down (SOURCE ranges with their speed). */
    val speeds: List<Segment> = emptyList(),
    /** Clips the user made louder or quieter, or moved, resized, turned or mirrored in the frame. */
    val looks: List<ClipLook> = emptyList(),
    /** How clips give way to one another. */
    val transitions: List<ClipTransition> = emptyList(),
    /** The whole video inside the frame, and what shows around it. */
    val canvas: CanvasSettings = CanvasSettings(),
    /** The order the user dragged the clips into, by each clip's SOURCE start. Empty means as filmed. */
    val order: List<Long> = emptyList(),
    val language: Language = Language.AUTO,
    val script: ScriptMode = ScriptMode.ROMAN,
    val detectedLanguage: String? = null,
    val fileName: String = "",
    val sizeBytes: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val rotation: Int = 0,
    val lastExportUri: String? = null,
    val errorMessage: String? = null,
    /** The edit brief was shown for this project (it opens by itself once). */
    val briefSeen: Boolean = false,
    /** Face positions for camera follow; null until tracked. */
    val track: SubjectTrack? = null,
    /** The video has music, so it can't be edited (Edio only edits voice videos). */
    val musicBlocked: Boolean = false,
    /** The music was removed in Edio (only the voice was kept). */
    val musicRemoved: Boolean = false,
    /** Chosen "Remove music" on the + menu: take the music out right after import, before captioning. */
    val removeMusic: Boolean = false,
    /** Title card before the video, and end card after it (each adds time). */
    val intro: TitleCard? = null,
    val outro: TitleCard? = null,
    /** Another background behind the person; null is the room as filmed. */
    val backdrop: Backdrop? = null,
    /** Parts of the video that have another one than [backdrop]. */
    val backdropParts: List<BackdropPart> = emptyList(),
    /** The photos and logos the person gave this project. */
    val pictures: List<Picture> = emptyList(),
) {
    val leadMs: Long get() = intro?.durationMs ?: 0
    val tailMs: Long get() = outro?.durationMs ?: 0

    /** Scenes are added by themselves in this video (unless they're switched off for everyone). */
    val scenesOn: Boolean get() = autoScenes && com.reelcap.app.update.Live.current.flags.scenes

    /** Titles above the speaker are written by themselves in this video. */
    val titlesOn: Boolean get() = autoTitles && com.reelcap.app.update.Live.current.flags.titles

    /** Every new background in this video, with when it is there (SOURCE ms). */
    fun backdropSpans(): List<BackdropSpan> = if (backdrop == null && backdropParts.isEmpty()) emptyList() else BackdropParts.spans(backdrop, backdropParts, durationMs)

    /** Whether [pic] is behind the person somewhere. */
    fun uses(pic: Picture): Boolean = backdrop?.file == pic.file || backdropParts.any { it.backdrop?.file == pic.file }

    /** This project with [b] behind the person: in one part (SOURCE ms), or in all of it. */
    fun withBackdrop(b: Backdrop?, part: LongRange? = null): Project {
        val from = part?.first?.coerceIn(0, durationMs) ?: 0
        val to = part?.last?.coerceIn(0, durationMs) ?: durationMs
        if (part == null || (from <= 0 && to >= durationMs)) return copy(backdrop = b, backdropParts = emptyList())
        if (to - from < BackdropParts.SHORTEST_MS) return this
        return copy(backdropParts = BackdropParts.with(backdropParts, backdrop, b, from, to))
    }

    /** The edited timeline: cards, cuts and speeds. */
    fun timeMap(): TimeMap = TimeMap(keepSegments, leadMs, tailMs)

    /** The pauses there are to cut: all but the ones in [action]. */
    private val pauses: List<Segment> get() = if (action.isEmpty()) silences else silences.filter { s ->
        val mid = (s.startMs + s.endMs) / 2
        action.none { mid in it.startMs until it.endMs }
    }

    /** The whole video is one the app didn't take for talking, so [cutSilences] was left off. */
    val allAction: Boolean get() = action.any { it.startMs <= 0 && it.endMs >= durationMs - 500 }

    /** Turns the pause cuts on or off. On also cuts a video the app had left alone: the person knows best. */
    fun cuttingPauses(on: Boolean): Project = copy(cutSilences = on, cutsChosen = true, action = if (on && allAction) emptyList() else action).withDerived()

    /** The pauses inside the trimmed part, each only as far as it lies in there. */
    fun pausesInTrim(): List<Segment> {
        val t = trim ?: return pauses
        return pauses.mapNotNull { s -> Segment(maxOf(s.startMs, t.startMs), minOf(s.endMs, t.endMs)).takeIf { it.endMs > it.startMs } }
    }

    /** Recomputes [keepSegments] from trim and silences. */
    fun withDerived(): Project = copy(keepSegments = computeKeepSegments())

    fun computeKeepSegments(): List<Segment> {
        val bounds = trim ?: Segment(0, durationMs)
        val fillerCuts = if (cutFillers) com.reelcap.app.caption.FillerWords.spans(groups.flatMap { it.words }.ifEmpty { words }) else emptyList()
        val cuts = (if (cutSilences) pauses else emptyList()) + fillerCuts + removed
        val result = mutableListOf<Segment>()
        var cursor = bounds.startMs
        for (cut in cuts.sortedBy { it.startMs }) {
            if (cut.endMs <= cursor) continue
            if (cut.startMs >= bounds.endMs) break
            if (cut.startMs > cursor) result += Segment(cursor, cut.startMs)
            cursor = maxOf(cursor, cut.endMs)
        }
        if (cursor < bounds.endMs) result += Segment(cursor, bounds.endMs)
        // A blink of video left between two cuts (the breath after an "um") only flashes: it goes too. A clip the
        // person made themselves stays, however short.
        val mine = (removed.flatMap { listOf(it.startMs, it.endMs) } + splits + bounds.startMs + bounds.endMs).toSet()
        val kept = result.filter { it.durationMs >= if (it.startMs in mine || it.endMs in mine) 40 else BLINK_MS }.ifEmpty { listOf(bounds) }
        // Break the kept parts where a speed or a volume starts or ends, and where the user split, so each part
        // belongs to one clip (clips can be played faster, louder or in another order).
        val edges = (speeds.flatMap { listOf(it.startMs, it.endMs) } + looks.filter { it.volume != 1f }.flatMap { listOf(it.startMs, it.endMs) } + if (order.isEmpty()) emptyList() else splits).distinct().sorted()
        val parts = if (edges.isEmpty()) kept else kept.flatMap { seg ->
            val inner = edges.filter { it > seg.startMs && it < seg.endMs }
            (listOf(seg.startMs) + inner + seg.endMs).zipWithNext { a, b -> Segment(a, b, speedAt((a + b) / 2)) }
        }.filter { it.durationMs >= 40 }.ifEmpty { kept }
        if (order.isEmpty()) return parts
        val ordered = orderedClips()
        return parts.sortedBy { seg -> ordered.indexOfFirst { (seg.startMs + seg.endMs) / 2 in it }.let { if (it < 0) Int.MAX_VALUE else it } }
    }

    /**
     * The clips in the order they play. A clip the saved order doesn't name (one made by a later split)
     * plays right after the clip it was split from.
     */
    fun orderedClips(): List<Segment> {
        val cs = clips()
        if (order.isEmpty()) return cs
        val result = order.mapNotNull { st -> cs.firstOrNull { it.startMs == st } }.distinct().toMutableList()
        cs.forEachIndexed { i, c ->
            if (result.none { it.startMs == c.startMs }) {
                val prev = (i - 1 downTo 0).map { cs[it] }.firstOrNull { p -> result.any { it.startMs == p.startMs } }
                result.add(if (prev == null) 0 else result.indexOfFirst { it.startMs == prev.startMs } + 1, c)
            }
        }
        return result
    }

    /** The speed the user set for the clip around a source time. */
    fun speedAt(sourceMs: Long): Float = speeds.lastOrNull { sourceMs in it }?.speed ?: 1f

    /** How the clip around a source time is framed and heard, if that was changed. */
    fun lookAt(sourceMs: Long): ClipLook? = looks.lastOrNull { sourceMs >= it.startMs && sourceMs < it.endMs }

    /** How loud the voice is at a source time: the whole video's volume times the clip's own. */
    fun volumeAt(sourceMs: Long): Float = if (!audio.keepOriginal) 0f else audio.volume * (lookAt(sourceMs)?.volume ?: 1f)

    /** The user's clips: the trimmed video cut at each split, in SOURCE time with their speed. Deleted clips are left out. */
    fun clips(): List<Segment> {
        val b = trim ?: Segment(0, durationMs)
        val points = (listOf(b.startMs) + splits.filter { it > b.startMs + 100 && it < b.endMs - 100 }.sorted() + b.endMs).distinct()
        return points.zipWithNext { a, c -> Segment(a, c, speedAt((a + c) / 2)) }
            .filterNot { c -> removed.any { (c.startMs + c.endMs) / 2 in it } }
    }

    /** It never became anything to edit (music in it, or a video this phone can't read): it shouldn't cost a free video. */
    val neverMade: Boolean get() = stage == Stage.FAILED && (musicBlocked || (words.isEmpty() && groups.isEmpty()))

    val displayWidth: Int get() = if (rotation % 180 == 0) width else height
    val displayHeight: Int get() = if (rotation % 180 == 0) height else width
    val isLandscape: Boolean get() = displayWidth > displayHeight && displayHeight > 0
    /** Width over height of the video itself. */
    val videoAspect: Float get() = displayWidth.coerceAtLeast(1).toFloat() / displayHeight.coerceAtLeast(1)
    /** Whether the edit and export use a 9:16 frame (cropping a landscape video). */
    val fillsVertical: Boolean get() = export.frame == FrameMode.VERTICAL || (export.frame == FrameMode.AUTO && !isLandscape)
    /** Width over height of the frame the reel is made in. */
    val frameAspect: Float get() = when (export.frame) {
        FrameMode.PORTRAIT -> 4f / 5f
        FrameMode.SQUARE -> 1f
        FrameMode.WIDE -> 16f / 9f
        else -> if (fillsVertical) 9f / 16f else videoAspect
    }
    /** The shape picked, with AUTO as what it means for this video. */
    val frameShape: FrameMode get() = if (export.frame != FrameMode.AUTO) export.frame else if (fillsVertical) FrameMode.VERTICAL else FrameMode.ORIGINAL
    /** The size the whole video is drawn at before any clip's own zoom. */
    val baseScale: Float get() = if (canvas.fit) Framing.fitScale(videoAspect, frameAspect) else 1f
    /** Length of the video part of the reel, after cuts and speed changes. */
    val videoEditedMs: Long get() = keepSegments.sumOf { it.editedMs }.takeIf { it > 0 } ?: durationMs
    /** The whole reel, title cards included. */
    val editedDurationMs: Long get() = videoEditedMs + leadMs + tailMs
}
