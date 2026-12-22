package com.reelcap.app.data

import com.reelcap.app.caption.TopicDetector
import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * A pop-up design made of simple layers (boxes, circles, lines, icons, text) with their own motion, so new
 * ones can arrive over the air (see "New pop-up designs" in ota/README.md). A graphic keeps its own copy,
 * so a video looks the same if the design is later changed or taken away.
 * Sizes are in hundredths of the video's width.
 */
@Serializable
data class PopupDesign(
    val id: String,
    val name: String,
    /** Which pop-up it dresses: a [GraphicType] name. */
    val type: String = "TOPIC",
    /** 0 hugs the text. */
    val width: Float = 0f,
    val height: Float = 14f,
    /** Room between the text and the card's edge when it hugs. */
    val pad: Float = 5f,
    val maxWidth: Float = 84f,
    /** Added for every further item, with layers marked [PopupLayer.each]. */
    val row: Float = 12f,
    /** How the whole pop-up arrives: focus, rise, drop, left, right or pop. */
    val enter: String = "focus",
    val enterMs: Int = 360,
    /** New videos: "no" only when picked, "sometimes" takes turns with the built-in ones, "always". */
    val auto: String = "no",
    /** Builds before this don't get it. */
    val minVersionCode: Int = 0,
    val layers: List<PopupLayer> = emptyList(),
) {
    val graphicType: GraphicType? get() = GraphicType.entries.firstOrNull { it.name.equals(type.trim(), true) }

    /** This design with every number in a sane range, or null when it can't be shown. */
    fun safe(versionCode: Int): PopupDesign? {
        if (id.isBlank() || name.isBlank() || versionCode < minVersionCode) return null
        val t = graphicType ?: return null
        val ls = layers.filter { it.kind in PopupLayer.KINDS }.take(MAX_LAYERS).map { it.safe() }
        if (ls.isEmpty()) return null
        return copy(
            id = id.trim().take(40), name = name.trim().take(18), type = t.name,
            width = if (width <= 0f) 0f else width.coerceIn(6f, 92f), height = height.coerceIn(3f, 90f), pad = pad.coerceIn(0f, 20f),
            maxWidth = maxWidth.coerceIn(20f, 92f), row = row.coerceIn(0f, 40f), enterMs = enterMs.coerceIn(0, 1500), layers = ls,
        )
    }

    companion object { const val MAX_LAYERS = 16 }
}

@Serializable
data class PopupLayer(
    /** box, circle, ring, icon or text. */
    val kind: String = "box",
    /** The card edges [x] and [y] count from, inwards: left, center or right, and top, center or bottom. */
    val from: String = "left",
    val edge: String = "center",
    val x: Float = 0f,
    val y: Float = 0f,
    /** Size; 0 fills the card. Circles, rings and icons use [w] as their diameter. */
    val w: Float = 0f,
    val h: Float = 0f,
    val radius: Float = 0f,
    /** "#RRGGBB", "#AARRGGBB", or the video's own: accent, onaccent, card, ink, and mark, onmark (an accent that shows on card). */
    val color: String = "ink",
    /** The colour fades into this one from left to right. */
    val colorTo: String? = null,
    val alpha: Float = 1f,
    /** Line thickness; 0 fills the shape. */
    val stroke: Float = 0f,
    val shadow: Float = 0f,
    val shadowColor: String = "#73000000",
    /** Words, with {label}, {value}, {from}, {item}, {n}, {count}, {left}, {right} and {name} filled in. */
    val text: String = "{label}",
    val size: Float = 5f,
    /** bold, medium, light or tall. */
    val font: String = "bold",
    val caps: Boolean = false,
    /** Up to this many lines. */
    val lines: Int = 1,
    /** A fixed icon; empty uses the pop-up's own. */
    val icon: String = "",
    val tilt: Float = 0f,
    /** none, fade, rise, drop, left, right, pop, grow, type or count. */
    val anim: String = "none",
    val delay: Int = 0,
    val ms: Int = 360,
    /** Keeps moving while on screen: none, pulse, bob or spin. */
    val loop: String = "none",
    /** Drawn once for every item of a list, note of a topic or side of a comparison. */
    val each: Boolean = false,
    /** Width (or how much of the ring) follows the number: 80% fills four fifths. */
    val meter: Boolean = false,
) {
    fun safe() = copy(
        x = x.coerceIn(-100f, 100f), y = y.coerceIn(-100f, 100f), w = w.coerceIn(0f, 100f), h = h.coerceIn(0f, 100f),
        radius = radius.coerceIn(0f, 50f), alpha = alpha.coerceIn(0f, 1f), stroke = stroke.coerceIn(0f, 10f), shadow = shadow.coerceIn(0f, 12f),
        text = text.take(120), size = size.coerceIn(1.5f, 30f), lines = lines.coerceIn(1, 6), tilt = tilt.coerceIn(-180f, 180f),
        delay = delay.coerceIn(0, 4000), ms = ms.coerceIn(1, 4000),
    )

    companion object { val KINDS = setOf("box", "circle", "ring", "icon", "text") }
}

/** Where a design's pieces go for one graphic. Free of Android so it can be tested; drawn by LivePopupRenderer. */
class PopupLayout(val width: Float, val height: Float, val texts: Map<Pair<Int, Int>, Fitted>, val items: List<String>) {
    /** One text layer, wrapped and shrunk to fit. */
    data class Fitted(val lines: List<String>, val size: Float)

    /** Centre of a layer [w] by [h] big, from the card's centre. */
    fun x(l: PopupLayer, w: Float): Float = when (l.from) {
        "center" -> l.x
        "right" -> width / 2 - l.x - w / 2
        else -> -width / 2 + l.x + w / 2
    }

    fun y(l: PopupLayer, h: Float, item: Int, row: Float): Float = when (l.edge) {
        "top" -> -height / 2 + l.y + h / 2 + if (l.each) item * row else 0f
        "bottom" -> height / 2 - l.y - h / 2 - if (l.each) (items.size - 1 - item) * row else 0f
        else -> l.y + if (l.each) (item - (items.size - 1) / 2f) * row else 0f
    }

    companion object {
        const val LINE = 1.14f
        private const val MAX_ITEMS = 5

        /** The items [PopupLayer.each] layers repeat for. */
        fun items(g: Graphic): List<String> = when (g.type) {
            GraphicType.LIST -> g.label.split('\n')
            GraphicType.COMPARE -> g.label.split('|')
            GraphicType.TOPIC -> (if (g.prefix.isNotBlank()) TopicDetector.notes(g.prefix) else TopicDetector.related(g.label)).map { it.text }
            else -> listOf(g.label)
        }.map { it.trim() }.filter { it.isNotEmpty() }.take(MAX_ITEMS).ifEmpty { listOf(g.label.trim()) }

        /** The share of the number a meter shows, 0..1. */
        fun share(g: Graphic): Float = when (g.type) {
            GraphicType.PERCENT -> g.value / 100.0
            GraphicType.RATING -> g.value / (g.fromValue?.takeIf { it > 0 } ?: if (g.value <= 5) 5.0 else 10.0)
            GraphicType.STEP -> g.fromValue?.takeIf { it > 0 }?.let { g.value / it } ?: 1.0
            else -> 1.0
        }.toFloat().coerceIn(0f, 1f)

        /** [l]'s words for [g]; [k] is how far a counting number has got. */
        fun words(l: PopupLayer, g: Graphic, items: List<String>, item: Int, k: Float = 1f): String {
            fun num(v: Double, whole: Boolean) = com.reelcap.app.caption.GraphicDetector.format(if (whole) kotlin.math.round(v) else v, g.prefix.takeIf { g.type.numeric }.orEmpty(), g.suffix.takeIf { g.type.numeric }.orEmpty())
            val sides = g.label.split('|').map { it.trim() }
            val s = Regex("\\{(\\w+)\\}").replace(l.text) { m ->
                when (m.groupValues[1]) {
                    "label" -> g.label.replace('\n', ' ').trim()
                    "value" -> num(g.value * k, g.value % 1.0 == 0.0)
                    "from" -> g.fromValue?.let { num(it, it % 1.0 == 0.0) }.orEmpty()
                    "item" -> items.getOrNull(item).orEmpty()
                    "n" -> "${item + 1}"
                    "count" -> "${items.size}"
                    "left" -> sides.getOrNull(0).orEmpty()
                    "right" -> sides.getOrNull(1).orEmpty()
                    "name" -> if (g.type == GraphicType.QUOTE) g.prefix else ""
                    else -> ""
                }
            }.trim()
            return if (l.caps) s.uppercase() else s
        }

        /** [measure] gives the width of words in a font at a size. */
        fun of(d: PopupDesign, g: Graphic, measure: (String, String, Float) -> Float): PopupLayout {
            val each = d.layers.any { it.each }
            val items = if (each) items(g) else listOf(g.label.trim())
            val limit = if (d.width > 0f) d.width else d.maxWidth
            val texts = HashMap<Pair<Int, Int>, Fitted>()
            var width = if (d.width > 0f) d.width else d.pad * 2
            var extra = 0f
            d.layers.forEachIndexed { li, l ->
                if (l.kind != "text") return@forEachIndexed
                val side = if (l.from == "center") d.pad * 2 + abs(l.x) * 2 else l.x.coerceAtLeast(0f) + d.pad
                val room = (limit - side).coerceAtLeast(4f)
                for (i in if (l.each) items.indices else 0..0) {
                    val s = words(l, g, items, i)
                    if (s.isEmpty()) continue
                    val wrapped = if (l.lines > 1) wrap(s, l.lines) { measure(it, l.font, l.size) <= room } else listOf(s)
                    val widest = wrapped.maxOf { measure(it, l.font, l.size) }
                    val shrink = if (widest > room) room / widest else 1f
                    texts[li to i] = Fitted(wrapped, l.size * shrink)
                    if (d.width <= 0f) width = maxOf(width, side + widest * shrink)
                    extra = maxOf(extra, (wrapped.size - 1) * l.size * shrink * LINE)
                }
            }
            // A card that hugs still holds its fixed shapes.
            if (d.width <= 0f) d.layers.forEach { l ->
                if (l.kind != "text" && l.w > 0f) width = maxOf(width, if (l.from == "center") l.w + abs(l.x) * 2 else l.x + l.w)
            }
            return PopupLayout(width.coerceAtMost(limit), d.height + extra + if (each) (items.size - 1) * d.row else 0f, texts, items)
        }

        private fun wrap(s: String, max: Int, fits: (String) -> Boolean): List<String> {
            val out = mutableListOf<String>()
            var cur = ""
            for (w in s.split(' ').filter { it.isNotEmpty() }) {
                val next = if (cur.isEmpty()) w else "$cur $w"
                if (cur.isEmpty() || fits(next) || out.size == max - 1) cur = next else { out += cur; cur = w }
            }
            if (cur.isNotEmpty()) out += cur
            return out
        }
    }
}

/** The pop-up designs that came over the air (see [com.reelcap.app.update.Live]). */
object PopupDesigns {
    @Volatile private var live: List<PopupDesign> = emptyList()
    val all: List<PopupDesign> get() = live

    fun setLive(designs: List<PopupDesign>) { live = designs.distinctBy { it.id } }

    fun forType(t: GraphicType): List<PopupDesign> = live.filter { it.type == t.name }

    fun byName(name: String): PopupDesign? = name.trim().let { n -> live.firstOrNull { it.name.equals(n, true) || it.id.equals(n, true) } }

    /** Gives pop-ups the app placed by itself an over-the-air design where one is meant for new videos; the same one through a video. */
    fun dress(graphics: List<Graphic>, seed: String): List<Graphic> {
        if (live.none { it.auto != "no" }) return graphics
        val pick = GraphicType.entries.associateWith { t ->
            val mine = forType(t)
            val always = mine.filter { it.auto == "always" }
            val pool: List<PopupDesign?> = always.ifEmpty { mine.filter { it.auto == "sometimes" }.let { if (it.isEmpty()) it else it + null } }
            if (pool.isEmpty()) null else pool[(seed + t.name).hashCode().and(0x7fffffff) % pool.size]
        }
        return graphics.map { g ->
            val d = pick[g.type]
            when {
                d == null || !g.auto || g.live != null -> g
                // A topic with its notes around it only changes into a design that shows them.
                g.type == GraphicType.TOPIC && TopicDetector.isCluster(g.design) && d.layers.none { it.each } -> g
                else -> g.copy(live = d)
            }
        }
    }
}
