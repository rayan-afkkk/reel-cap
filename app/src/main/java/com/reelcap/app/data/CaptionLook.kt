package com.reelcap.app.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * How a caption is drawn, as a set of knobs instead of code, so a new style needs no new version of the
 * app (see `templates` in ota/README.md). Sizes are fractions of the text size.
 */
@Serializable
data class CaptionLook(
    /** What happens to the word being said: color, spoken (only that word, never key words), fill, box, marker, underline or none. */
    val word: String = COLOR,
    val outline: Float = 0f,
    @Serializable(with = ColorInt::class) val outlineColor: Int = BLACK,
    /** A hard copy of the text behind it, moved by this much. */
    val shadowX: Float = 0f,
    val shadowY: Float = 0f,
    @Serializable(with = ColorInt::class) val shadowColor: Int = BLACK,
    /** Soft dark shadow, so text stays readable on bright video. */
    val soft: Float = 0.1f,
    /** Light around the word being said, in its own colour. */
    val glow: Float = 0f,
    /** The highlight fades into this colour from top to bottom. */
    @Serializable(with = ColorInt::class) val highlightTo: Int? = null,
    /** Words take turns with these highlight colours. */
    val colors: List<@Serializable(with = ColorInt::class) Int> = emptyList(),
    /** How visible the words around the spoken one are. */
    val others: Float = 1f,
    /** How visible the words still to come are, on top of [others]. */
    val ahead: Float = 1f,
    /** A plate behind the whole caption. */
    @Serializable(with = ColorInt::class) val panel: Int? = null,
    /** Corners of the plate and of the box behind a word. */
    val corner: Float = 0.24f,
    val spacing: Float = 0f,
    /** Turns the caption, in degrees. */
    val tilt: Float = 0f,
    /** Leans the letters: 0.2 looks like italics. */
    val lean: Float = 0f,
    /** Size of the word being said. */
    val pop: Float = 1.07f,
    /** How each word arrives when it's said: none (all there from the start), rise, drop or pop. */
    val enter: String = "none",
) {
    /** Kept within what looks right, whatever was sent. */
    fun safe() = copy(
        word = word.trim().lowercase(), enter = enter.trim().lowercase(),
        outline = outline.within(0f, 0.2f), shadowX = shadowX.within(-0.3f, 0.3f), shadowY = shadowY.within(-0.3f, 0.3f),
        soft = soft.within(0f, 0.5f), glow = glow.within(0f, 0.8f), colors = colors.take(8), others = others.within(0.15f, 1f), ahead = ahead.within(0f, 1f),
        corner = corner.within(0f, 0.8f), spacing = spacing.within(-0.08f, 0.3f), tilt = tilt.within(-15f, 15f),
        lean = lean.within(-0.35f, 0.35f), pop = pop.within(0.9f, 1.5f),
    )

    companion object {
        const val COLOR = "color"
        const val SPOKEN = "spoken"
        const val FILL = "fill"
        const val BOX = "box"
        const val MARKER = "marker"
        const val UNDERLINE = "underline"
        const val NONE = "none"
        private const val BLACK = 0xFF000000.toInt()
        private fun Float.within(lo: Float, hi: Float) = if (isNaN()) lo else coerceIn(lo, hi)
    }
}

/** A colour stored as a number, that can also be written as "#RRGGBB" or "#AARRGGBB" in the live file. */
object ColorInt : KSerializer<Int> {
    override val descriptor = PrimitiveSerialDescriptor("ColorInt", PrimitiveKind.INT)
    override fun serialize(encoder: Encoder, value: Int) = encoder.encodeInt(value)
    override fun deserialize(decoder: Decoder): Int {
        if (decoder !is JsonDecoder) return decoder.decodeInt()
        val p = decoder.decodeJsonElement() as? JsonPrimitive ?: return WHITE
        return p.intOrNull ?: parse(p.content) ?: WHITE
    }

    fun parse(text: String): Int? {
        val hex = text.trim().removePrefix("#")
        val n = hex.toLongOrNull(16) ?: return null
        return when (hex.length) { 6 -> (n or 0xFF000000L).toInt(); 8 -> n.toInt(); else -> null }
    }

    private const val WHITE = -1
}
