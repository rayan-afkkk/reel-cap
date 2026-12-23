package com.reelcap.app.caption

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * A full-screen scene drawn from scratch for one video: shapes, words and icons with their own motion,
 * written by Spark in a small dialect of SVG (the instructions are in dashboard/app/api/spark/scene.ts).
 *
 * This is the reading of it, free of Android so it can be tested: what can't be understood is left out,
 * numbers are kept sane, words are fitted into the card they sit on and made readable against it.
 * [ArtRenderer] draws it.
 */
class SceneArt private constructor(
    val width: Float,
    val height: Float,
    val bg: Int,
    val bg2: Int,
    /** How it takes over the picture: up, circle or doors. */
    val enter: String,
    val lengthMs: Long,
    val items: List<Node>,
    /** The window the speaker's own video shows through, if there is one. */
    val you: Node?,
) {
    /** One element, or a group of them. Boxes are left, top, right, bottom in the element's own space. */
    class Node(val tag: String, val order: Int, val kids: List<Node>) {
        var box = FloatArray(4)
        /** Static transform as a, b, c, d, e, f; null when there is none. */
        var matrix: FloatArray? = null

        // What it looks like.
        var fill: Int? = null
        var fill2: Int? = null
        var stroke: Int? = null
        var strokeWidth = 2f
        var butt = false
        var dash: FloatArray? = null
        var opacity = 1f
        var shadow = 0f
        var radius = 0f
        var path: Shape? = null
        var icon = ""
        var text = ""
        var font = "heavy"
        var size = 24f
        var anchor = "start"
        var x = 0f
        var y = 0f
        /** Text: the widest it may get before it shrinks. */
        var room = Float.MAX_VALUE
        var countFrom: Double? = null
        var countTo = 0.0
        var before = ""
        var after = ""

        // How it moves.
        var enter = ""
        var at = 0f
        var dur = 450f
        var exit = ""
        var until = Float.MAX_VALUE
        var from = 0f
        var over = 700f
        var moveX = 0f
        var moveY = 0f
        var turn = 0f
        var zoom = 1f
        var levelX = 1f
        var levelY = 1f
        var recolor: Int? = null
        var originX = Float.NaN
        var originY = Float.NaN
        var loop = ""
        val glides get() = moveX != 0f || moveY != 0f || turn != 0f || zoom != 1f || levelX != 1f || levelY != 1f || recolor != null

        internal fun still() { enter = ""; exit = ""; loop = ""; moveX = 0f; moveY = 0f; turn = 0f; zoom = 1f; levelX = 1f; levelY = 1f }

        /** The words at [t]; a counting number is on its way to its end. */
        fun words(t: Float): String {
            val a = countFrom ?: return text
            val k = 1f - (1f - ((t - from) / over).coerceIn(0f, 1f)).pow(4)
            val v = a + (countTo - a) * k
            val whole = countTo % 1.0 == 0.0 && a % 1.0 == 0.0
            return before + GraphicDetector.format(if (whole) kotlin.math.round(v) else kotlin.math.round(v * 10) / 10) + after
        }
    }

    /** Where an element is at a moment. One is reused, so drawing makes no garbage. */
    class Pose {
        var alpha = 1f
        var dx = 0f
        var dy = 0f
        var turn = 0f
        var scale = 1f
        /** Stretch from the left and from the bottom. */
        var sx = 1f
        var sy = 1f
        /** How far a drawn outline or typed words have got. */
        var drawn = 1f
        /** How far its later move is along. */
        var glide = 0f
    }

    /** Poses [n] at [t] ms into the scene; false while it isn't on screen. */
    fun pose(n: Node, t: Float, out: Pose): Boolean {
        val raw = if (n.enter.isEmpty()) 1f else ((t - n.at) / n.dur).coerceIn(0f, 1f)
        if (raw <= 0f) return false
        val k = 1f - (1f - raw).pow(3)
        val q = if (n.exit.isEmpty()) 0f else CaptionTimeline.easeInOut(((t - n.until) / EXIT_MS).coerceIn(0f, 1f))
        if (q >= 1f) return false
        out.alpha = n.opacity * (1f - q)
        out.dx = 0f; out.dy = 0f; out.turn = 0f; out.scale = 1f; out.sx = 1f; out.sy = 1f; out.drawn = 1f
        val g = if (!n.glides) 0f else CaptionTimeline.easeInOut(((t - n.from) / n.over).coerceIn(0f, 1f))
        out.glide = g
        if (g > 0f) {
            out.dx = n.moveX * g; out.dy = n.moveY * g; out.turn = n.turn * g
            out.scale = 1f + (n.zoom - 1f) * g
            out.sx = 1f + (n.levelX - 1f) * g; out.sy = 1f + (n.levelY - 1f) * g
        }
        val s = t / 1000f
        when (n.loop) {
            "float" -> out.dy += sin(s * 2.6f + n.box[0]) * width * 0.013f
            "pulse" -> out.scale *= 1f + 0.05f * sin(s * 6f)
            "spin" -> out.turn += s * 60f
            "sway" -> out.turn += 4f * sin(s * 3f)
            "shake" -> out.turn += 2.5f * sin(s * 38f)
            "blink" -> if ((s * 2.4f).toInt() % 2 == 1) out.alpha *= 0.15f
        }
        val far = width * 0.17f
        if (raw < 1f) {
            when (n.enter) {
                "rise" -> out.dy += (1f - k) * far
                "drop" -> out.dy -= (1f - k) * far
                "left" -> out.dx -= (1f - k) * far * 1.5f
                "right" -> out.dx += (1f - k) * far * 1.5f
                "pop" -> out.scale *= 0.4f + 0.6f * (1f + 2.5f * (raw - 1f).pow(3) + 1.5f * (raw - 1f).pow(2))
                "growx" -> out.sx *= k
                "growy" -> out.sy *= k
                "draw" -> out.drawn = k
                "type" -> out.drawn = raw
            }
            if (n.enter !in SOLID) out.alpha *= min(1f, raw * 2.2f)
        }
        if (q > 0f) when (n.exit) {
            "rise" -> out.dy -= q * far
            "drop" -> out.dy += q * far
            "left" -> out.dx -= q * far
            "right" -> out.dx += q * far
            "pop" -> out.scale *= 1f - 0.5f * q
        }
        return out.alpha > 0.004f
    }

    /** The words on the drawing with the small card each sits on, top to bottom, once everything has moved to its place. */
    private val blocks: List<FloatArray> = mutableListOf<FloatArray>().also { out ->
        fun walk(list: List<Node>, chain: List<Node>) {
            for (n in list) {
                if (n.tag == "g") { walk(n.kids, chain + n); continue }
                if (n.tag != "text" || n.opacity < 0.3f || n.size > width * 0.5f) continue
                val cy = (n.box[1] + n.box[3]) / 2
                val card = list.takeWhile { it !== n }.lastOrNull { s ->
                    (s.tag == "rect" || s.tag == "ellipse" || s.tag == "circle") && s.fill != null && s.box[3] - s.box[1] < height * 0.2f &&
                        n.x >= s.box[0] - 1 && n.x <= s.box[2] + 1 && cy > s.box[1] && cy < s.box[3]
                }
                var b = (card ?: n).let { mapped(it.box, it.matrix) }
                b = floatArrayOf(b[0], b[1] + n.moveY, b[2], b[3] + n.moveY)
                chain.asReversed().forEach { g -> b = mapped(b, g.matrix); b = floatArrayOf(b[0], b[1] + g.moveY, b[2], b[3] + g.moveY) }
                out += b
            }
        }
        walk(items, emptyList())
        out.sortBy { it[1] }
    }

    /** Where the caption's baseline goes: [y], or just clear of any words the drawing has there. It takes [up] above and [down] below. */
    fun captionY(y: Float, up: Float, down: Float): Float {
        fun hit(at: Float) = blocks.filter { it[3] > at - up && it[1] < at + down }
        if (hit(y).isEmpty()) return y
        var low = y
        blocks.forEach { b -> if (b[3] > low - up && b[1] < low + down) low = b[3] + up + 5f }
        if (low + down <= height * 0.965f && hit(low).isEmpty()) return low
        val high = hit(y).minOf { it[1] } - down - 5f
        return if (high - up > height * 0.5f && hit(high).isEmpty()) high else y
    }

    /** The speaker's window as fractions of a frame of [aspect], with the drawing centred in it. */
    fun window(aspect: Float): SceneRect? {
        val n = you ?: return null
        val b = n.box
        val k = min(aspect / width, 1f / height) // the frame is [aspect] wide and 1 high
        val ox = (aspect - width * k) / 2; val oy = (1f - height * k) / 2
        return SceneRect((ox + b[0] * k) / aspect, oy + b[1] * k, (ox + b[2] * k) / aspect, oy + b[3] * k)
    }

    companion object {
        private const val EXIT_MS = 300f
        private const val MAX_NODES = 260
        private const val MAX_DEPTH = 9
        private const val MAX_CHARS = 16_000
        private val SOLID = setOf("growx", "growy", "draw", "type")
        private val ENTERS = setOf("pop", "rise", "drop", "left", "right", "fade", "growx", "growy", "draw", "type")
        private val EXITS = setOf("pop", "rise", "drop", "left", "right", "fade")
        private val LOOPS = setOf("float", "pulse", "spin", "sway", "shake", "blink")
        private val SHAPES = setOf("rect", "circle", "ellipse", "line", "polyline", "polygon", "path", "text", "icon", "you", "g")

        private val cache = object : LinkedHashMap<String, SceneArt?>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SceneArt?>?) = size > 12
        }

        /** Reads [markup]; null when there is nothing in it to show. */
        fun of(markup: String): SceneArt? = synchronized(cache) {
            if (cache.containsKey(markup)) cache[markup] else runCatching { read(markup) }.getOrNull().also { cache[markup] = it }
        }

        /** The words written on the drawing, in order; counting numbers are left out. */
        fun texts(markup: String): List<String> = TEXT.findAll(markup).filter { "count=" !in it.groupValues[1] }.map { unescape(it.groupValues[2].trim()) }.toList()

        /** [markup] with its words number [index] (as in [texts]) changed to [to]. */
        fun withText(markup: String, index: Int, to: String): String {
            var i = -1
            return TEXT.replace(markup) { m ->
                if ("count=" !in m.groupValues[1]) i++
                if (i == index && "count=" !in m.groupValues[1]) "<text" + m.groupValues[1] + ">" + escape(to) + "</text>" else m.value
            }
        }

        private val TEXT = Regex("<text\\b([^>]*)>([^<]*)</text>")

        private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("|", " ").replace('\n', ' ')
        private fun unescape(s: String) = if ('&' !in s) s else s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace("&nbsp;", " ").replace("&amp;", "&")

        // -------------------------------------------------------------- reading

        private class Raw(val tag: String, val a: Map<String, String>) {
            val kids = mutableListOf<Raw>()
            val text = StringBuilder()
        }

        /** The tags of [s] as a tree; forgiving about ones that are never closed. */
        private fun tree(s: String): Raw? {
            val stack = ArrayDeque<Raw>()
            var root: Raw? = null
            var i = 0
            var count = 0
            while (i < s.length) {
                if (s[i] != '<') {
                    val end = s.indexOf('<', i).let { if (it < 0) s.length else it }
                    stack.lastOrNull()?.text?.append(s, i, end)
                    i = end
                    continue
                }
                if (s.startsWith("<!--", i)) { i = s.indexOf("-->", i).let { if (it < 0) s.length else it + 3 }; continue }
                // To the closing bracket, past any inside quotes.
                var j = i + 1
                var quote = ' '
                while (j < s.length && (quote != ' ' || s[j] != '>')) {
                    if (quote != ' ') { if (s[j] == quote) quote = ' ' } else if (s[j] == '"' || s[j] == '\'') quote = s[j]
                    j++
                }
                val inside = s.substring(i + 1, min(j, s.length))
                i = j + 1
                if (inside.startsWith("/")) {
                    val name = inside.drop(1).trim().lowercase()
                    if (stack.any { it.tag == name }) while (stack.isNotEmpty() && stack.removeLast().tag != name) Unit
                    if (stack.isEmpty() && root != null) return root
                    continue
                }
                if (inside.startsWith("?") || inside.startsWith("!")) continue
                val closed = inside.endsWith("/")
                val body = inside.trimEnd('/')
                val name = body.takeWhile { it.isLetterOrDigit() || it == '-' || it == ':' }.lowercase()
                val n = Raw(name, attributes(body.drop(name.length)))
                if (root == null) { if (name != "svg") continue; root = n } else stack.lastOrNull()?.kids?.add(n)
                if (++count > MAX_NODES) return root
                if (!closed) stack.addLast(n)
            }
            return root
        }

        private fun attributes(s: String): Map<String, String> {
            val out = HashMap<String, String>()
            var i = 0
            while (i < s.length) {
                while (i < s.length && (s[i].isWhitespace() || s[i] == ',')) i++
                val start = i
                while (i < s.length && s[i] != '=' && !s[i].isWhitespace()) i++
                val key = s.substring(start, i).lowercase()
                while (i < s.length && s[i].isWhitespace()) i++
                if (i >= s.length || s[i] != '=') { if (key.isEmpty()) i++; continue }
                i++
                while (i < s.length && s[i].isWhitespace()) i++
                if (i >= s.length) break
                val q = s[i]
                val value = if (q == '"' || q == '\'') {
                    val end = s.indexOf(q, i + 1).let { if (it < 0) s.length else it }
                    s.substring(i + 1, end).also { i = end + 1 }
                } else s.substring(i).takeWhile { !it.isWhitespace() }.also { i += it.length }
                if (key.isNotEmpty()) out[key] = value.trim()
            }
            // style="fill:#fff;opacity:.5" says the same things.
            out.remove("style")?.split(';')?.forEach { p -> p.split(':', limit = 2).takeIf { it.size == 2 }?.let { out.putIfAbsent(it[0].trim().lowercase(), it[1].trim()) } }
            return out
        }

        private val NUMBER = Regex("[-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?")
        private fun num(s: String?): Float? = s?.let { NUMBER.find(it)?.value?.toFloatOrNull() }?.takeIf { it.isFinite() }?.coerceIn(-9999f, 9999f)
        private fun nums(s: String?): List<Float> = s?.let { t -> NUMBER.findAll(t).mapNotNull { num(it.value) }.toList() }.orEmpty()

        private fun read(markup: String): SceneArt? {
            if (markup.length > MAX_CHARS) return null
            val root = tree(markup.trim()) ?: return null
            val view = nums(root.a["viewbox"]).takeIf { it.size == 4 && it[2] >= 50 && it[3] >= 50 } ?: listOf(0f, 0f, 360f, 640f)
            val w = view[2]; val h = view[3]
            // Gradients by name, for when it writes them the long way.
            val gradients = HashMap<String, Pair<Int, Int>>()
            fun defs(r: Raw) {
                if (r.tag == "lineargradient" || r.tag == "radialgradient") {
                    val stops = r.kids.mapNotNull { color(it.a["stop-color"]) }
                    r.a["id"]?.let { id -> if (stops.isNotEmpty()) gradients[id] = stops.first() to stops.last() }
                }
                r.kids.forEach(::defs)
            }
            defs(root)
            val order = intArrayOf(0)
            val items = build(root, emptyMap(), gradients, w, order, 0)
            if (items.isEmpty()) return null
            val bg = colors(root.a["bg"] ?: root.a["background"], gradients)
            val top = bg.first ?: NIGHT
            val bottom = color(root.a["bg2"]) ?: bg.second ?: top
            val you = window(items, w, h)
            items.forEach { settle(it, items, w, top, bottom, h) }
            return SceneArt(
                w, h, top, bottom, root.a["enter"].orEmpty().lowercase().takeIf { it == "circle" || it == "doors" } ?: "up",
                (num(root.a["length"]) ?: 3200f).toLong().coerceIn(Scenes.MIN_MS, Scenes.MAX_MS), items, you,
            )
        }

        private val INHERITED = listOf("fill", "stroke", "stroke-width", "stroke-linecap", "stroke-dasharray", "font", "font-family", "font-weight", "font-size", "text-anchor")

        private fun build(r: Raw, up: Map<String, String>, gradients: Map<String, Pair<Int, Int>>, w: Float, order: IntArray, depth: Int): List<Node> {
            if (depth > MAX_DEPTH) return emptyList()
            val out = mutableListOf<Node>()
            for (k in r.kids) {
                if (k.tag !in SHAPES) continue
                val a = up + k.a
                val pass = INHERITED.mapNotNull { key -> a[key]?.let { key to it } }.toMap()
                val number = order[0]++
                val n = Node(k.tag, number, if (k.tag == "g") build(k, pass, gradients, w, order, depth + 1) else emptyList())
                if (n.tag == "g" && n.kids.isEmpty()) continue
                look(n, k, a, gradients)
                move(n, k.a)
                if (!shape(n, k.a)) continue
                out += n
            }
            return out
        }

        private fun look(n: Node, r: Raw, a: Map<String, String>, gradients: Map<String, Pair<Int, Int>>) {
            val fill = a["fill"]
            val f = colors(fill, gradients)
            n.stroke = colors(a["stroke"], gradients).first
            val open = n.tag == "line" || n.tag == "polyline"
            // A shape with only an outline has no inside; one with nothing said is black, like in SVG.
            n.fill = when {
                fill != null -> f.first.takeUnless { n.tag == "line" }
                n.tag == "text" -> -1
                open || n.stroke != null -> null
                else -> NIGHT
            }
            n.fill2 = f.second
            if (n.tag == "icon" && n.stroke == null) n.stroke = n.fill ?: -1
            n.strokeWidth = (num(a["stroke-width"]) ?: if (n.tag == "icon") 6f else 2f).coerceIn(0f, 120f)
            n.butt = a["stroke-linecap"] == "butt"
            n.dash = nums(a["stroke-dasharray"]).filter { it > 0.2f }.takeIf { it.isNotEmpty() }?.let { if (it.size % 2 == 0) it else it + it }?.toFloatArray()
            n.opacity = (num(r.a["opacity"]) ?: 1f).coerceIn(0f, 1f) * if (n.tag == "g") 1f else (num(r.a["fill-opacity"]) ?: 1f).coerceIn(0f, 1f)
            n.shadow = (num(r.a["shadow"]) ?: 0f).coerceIn(0f, 40f)
            if (n.tag == "text") {
                n.size = (num(a["font-size"]) ?: 24f).coerceIn(6f, 700f)
                n.font = a["font"]?.lowercase()?.takeIf { it in FONTS } ?: a["font-weight"]?.let { if ((num(it) ?: if ("bold" in it) 700f else 400f) >= 600f) "heavy" else "medium" } ?: "heavy"
                n.anchor = a["text-anchor"]?.takeIf { it == "middle" || it == "end" } ?: "start"
                fun all(x: Raw): String = x.text.toString() + x.kids.joinToString("") { " " + all(it) }
                n.text = unescape(all(r)).replace(Regex("\\s+"), " ").trim().take(80)
                r.a["count"]?.split(',')?.mapNotNull { it.trim().toDoubleOrNull()?.takeIf { v -> v.isFinite() } }?.takeIf { it.size == 2 }?.let { n.countFrom = it[0]; n.countTo = it[1] }
                n.before = unescape(r.a["before"].orEmpty()).take(8); n.after = unescape(r.a["after"].orEmpty()).take(12)
            }
        }

        private val FONTS = setOf("heavy", "medium", "light", "tall")

        private fun move(n: Node, a: Map<String, String>) {
            n.enter = a["in"].orEmpty().lowercase().let { if (it in ENTERS) it else if (it.isEmpty() || it == "none") "" else "fade" }
            n.at = (num(a["at"]) ?: 0f).coerceIn(0f, 8000f)
            n.dur = (num(a["dur"]) ?: 450f).coerceIn(60f, 6000f)
            n.until = num(a["until"])?.coerceAtLeast(0f) ?: Float.MAX_VALUE
            n.exit = a["out"].orEmpty().lowercase().let { if (n.until == Float.MAX_VALUE) "" else if (it in EXITS) it else "fade" }
            n.from = (num(a["from"]) ?: n.at).coerceIn(0f, 8000f)
            n.over = (num(a["over"]) ?: 700f).coerceIn(60f, 8000f)
            nums(a["move"]).let { n.moveX = it.getOrElse(0) { 0f }; n.moveY = it.getOrElse(1) { 0f } }
            n.turn = num(a["turn"]) ?: 0f
            n.zoom = (num(a["zoom"]) ?: 1f).coerceIn(0f, 12f)
            n.levelX = (num(a["levelx"]) ?: 1f).coerceIn(0f, 6f)
            n.levelY = (num(a["levely"]) ?: 1f).coerceIn(0f, 6f)
            n.recolor = color(a["recolor"])
            nums(a["origin"]).takeIf { it.size == 2 }?.let { n.originX = it[0]; n.originY = it[1] }
            n.loop = a["loop"].orEmpty().lowercase().takeIf { it in LOOPS }.orEmpty()
            n.matrix = matrix(a["transform"])
        }

        /** Works out the outline and box of [n]; false when there is nothing to draw. */
        private fun shape(n: Node, a: Map<String, String>): Boolean {
            fun v(k: String, d: Float = 0f) = num(a[k]) ?: d
            n.x = v("x"); n.y = v("y")
            when (n.tag) {
                "g" -> {
                    n.box = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
                    n.kids.forEach { join(n.box, mapped(it.box, it.matrix)) }
                }
                "rect", "you" -> {
                    val w = v("width"); val h = v("height")
                    if (w <= 0f || h <= 0f) return false
                    n.box = floatArrayOf(n.x, n.y, n.x + w, n.y + h)
                    n.radius = max(v("rx"), v("ry")).coerceIn(0f, min(w, h) / 2)
                }
                "circle", "ellipse" -> {
                    val rx = if (n.tag == "circle") v("r") else v("rx"); val ry = if (n.tag == "circle") rx else v("ry")
                    if (rx <= 0f || ry <= 0f) return false
                    val cx = v("cx", n.x); val cy = v("cy", n.y)
                    n.box = floatArrayOf(cx - rx, cy - ry, cx + rx, cy + ry)
                }
                "icon" -> {
                    val s = v("size", v("width", 80f)) / 2
                    if (s <= 0f) return false
                    n.icon = a["name"].orEmpty().lowercase()
                    n.box = floatArrayOf(n.x - s, n.y - s, n.x + s, n.y + s)
                }
                "text" -> {
                    if (n.text.isEmpty() && n.countFrom == null) return false
                    val w = roughWidth(n.words(Float.MAX_VALUE), n.font) * n.size
                    val l = when (n.anchor) { "middle" -> n.x - w / 2; "end" -> n.x - w; else -> n.x }
                    n.box = floatArrayOf(l, n.y - n.size * 0.75f, l + w, n.y + n.size * 0.2f)
                }
                else -> {
                    val p = when (n.tag) {
                        "line" -> Shape().apply { move(v("x1"), v("y1")); line(v("x2"), v("y2")) }
                        "polyline", "polygon" -> Shape().apply {
                            val ps = nums(a["points"])
                            for (i in 0 until ps.size / 2) if (i == 0) move(ps[0], ps[1]) else line(ps[i * 2], ps[i * 2 + 1])
                            if (n.tag == "polygon") close()
                        }
                        else -> Shape.parse(a["d"].orEmpty())
                    }
                    if (p.ops.size < 2) return false
                    n.path = p
                    n.box = p.box()
                }
            }
            return true
        }

        private fun join(b: FloatArray, o: FloatArray) { b[0] = min(b[0], o[0]); b[1] = min(b[1], o[1]); b[2] = max(b[2], o[2]); b[3] = max(b[3], o[3]) }

        private fun mapped(b: FloatArray, m: FloatArray?): FloatArray {
            if (m == null) return b
            val out = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            for (i in 0..3) {
                val x = b[if (i % 2 == 0) 0 else 2]; val y = b[if (i < 2) 1 else 3]
                val px = m[0] * x + m[2] * y + m[4]; val py = m[1] * x + m[3] * y + m[5]
                join(out, floatArrayOf(px, py, px, py))
            }
            return out
        }

        private val STEP = Regex("(\\w+)\\s*\\(([^)]*)\\)")

        private fun matrix(s: String?): FloatArray? {
            if (s.isNullOrBlank()) return null
            var m = floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f)
            fun times(o: FloatArray) {
                m = floatArrayOf(
                    m[0] * o[0] + m[2] * o[1], m[1] * o[0] + m[3] * o[1], m[0] * o[2] + m[2] * o[3], m[1] * o[2] + m[3] * o[3],
                    m[0] * o[4] + m[2] * o[5] + m[4], m[1] * o[4] + m[3] * o[5] + m[5],
                )
            }
            fun shift(x: Float, y: Float) = times(floatArrayOf(1f, 0f, 0f, 1f, x, y))
            for (st in STEP.findAll(s)) {
                val v = nums(st.groupValues[2])
                if (v.isEmpty()) continue
                when (st.groupValues[1].lowercase()) {
                    "translate" -> shift(v[0], v.getOrElse(1) { 0f })
                    "scale" -> times(floatArrayOf(v[0], 0f, 0f, v.getOrElse(1) { v[0] }, 0f, 0f))
                    "rotate" -> {
                        val r = v[0] * PI.toFloat() / 180f
                        if (v.size > 2) shift(v[1], v[2])
                        times(floatArrayOf(cos(r), sin(r), -sin(r), cos(r), 0f, 0f))
                        if (v.size > 2) shift(-v[1], -v[2])
                    }
                    "skewx" -> times(floatArrayOf(1f, 0f, tan(v[0] * PI.toFloat() / 180f), 1f, 0f, 0f))
                    "skewy" -> times(floatArrayOf(1f, tan(v[0] * PI.toFloat() / 180f), 0f, 1f, 0f, 0f))
                    "matrix" -> if (v.size == 6) times(v.toFloatArray())
                }
            }
            return m
        }

        /**
         * Finds the speaker's window and gives it its place on the canvas. The video can't follow a card
         * that sways, so the groups around it hold still.
         */
        private fun window(items: List<Node>, w: Float, h: Float): Node? {
            fun find(list: List<Node>, chain: List<Node>): Pair<Node, List<Node>>? {
                for (n in list) {
                    if (n.tag == "you") return n to chain
                    if (n.kids.isNotEmpty()) find(n.kids, chain + n)?.let { return it }
                }
                return null
            }
            val (n, chain) = find(items, emptyList()) ?: return null
            var b = mapped(n.box, n.matrix)
            chain.asReversed().forEach { b = mapped(b, it.matrix) }
            b = floatArrayOf(b[0].coerceIn(0f, w), b[1].coerceIn(0f, h), b[2].coerceIn(0f, w), b[3].coerceIn(0f, h))
            if (b[2] - b[0] < w * 0.25f || b[3] - b[1] < h * 0.08f) return null
            chain.forEach { it.still() }
            n.still()
            n.box = b
            n.matrix = null
            return n
        }

        /** Fits words into what they sit on, brings them in together with it, and keeps them readable. */
        private fun settle(n: Node, siblings: List<Node>, w: Float, top: Int, bottom: Int, h: Float, alone: Boolean = true) {
            // Inside a moved group the numbers aren't the canvas's, so its edges mean nothing there.
            n.kids.forEach { settle(it, n.kids, w, top, bottom, h, alone && n.matrix == null) }
            if (n.tag != "text") return
            val cy = (n.box[1] + n.box[3]) / 2
            val card = siblings.takeWhile { it !== n }.lastOrNull { s ->
                (s.tag == "rect" || s.tag == "circle" || s.tag == "ellipse") && s.matrix == null && s.fill != null && s.opacity > 0.5f &&
                    n.x >= s.box[0] - 1 && n.x <= s.box[2] + 1 && cy > s.box[1] && cy < s.box[3]
            }
            if (card != null) {
                val pad = if (card.tag == "rect") min(12f, (card.box[2] - card.box[0]) * 0.07f) else (card.box[2] - card.box[0]) * 0.1f
                n.room = room(n, card.box[0] + pad, card.box[2] - pad)
                if (n.enter.isEmpty() && card.enter.isNotEmpty()) { n.enter = if (card.enter in SOLID) "fade" else card.enter; n.at = card.at; n.dur = card.dur }
            } else if (alone && n.matrix == null && n.size < w * 0.5f) n.room = room(n, w * 0.03f, w * 0.97f)
            // Colours that would drown: the words turn dark or white.
            val color = n.fill ?: return
            if (n.opacity < 0.5f || n.size > w * 0.5f) return
            val behind = card?.fill ?: if (siblings.any { it.order < n.order && it.tag != "text" && it.tag != "g" && cy > it.box[1] && cy < it.box[3] && n.x > it.box[0] && n.x < it.box[2] }) return
            else if (n.y > h / 2) bottom else top
            if (contrast(color, behind) < 1.9f) { n.fill = if (contrast(NIGHT, behind) > contrast(-1, behind)) NIGHT else -1; n.fill2 = null }
        }

        private fun room(n: Node, l: Float, r: Float): Float = when (n.anchor) {
            "middle" -> 2 * min(n.x - l, r - n.x)
            "end" -> n.x - l
            else -> r - n.x
        }.let { if (it < 20f) Float.MAX_VALUE else it }

        /** About how wide [s] is at size 1; the drawing measures it properly. */
        private fun roughWidth(s: String, font: String): Float = s.length * if (font == "tall") 0.44f else 0.6f

        // -------------------------------------------------------------- colours

        const val NIGHT = 0xFF111114.toInt()

        private val NAMES = mapOf(
            "white" to 0xFFFFFF, "black" to 0x111114, "red" to 0xE5401F, "orange" to 0xFF8A3D, "yellow" to 0xFFD166, "gold" to 0xF2B441, "green" to 0x2FB56A,
            "teal" to 0x1D9E9A, "blue" to 0x2F6BFF, "navy" to 0x14213D, "purple" to 0x7B4DE0, "pink" to 0xF76C9B, "brown" to 0x7A4B2A, "gray" to 0x8A8A93, "grey" to 0x8A8A93,
            "silver" to 0xC9CBD3, "cream" to 0xF6F1E7, "beige" to 0xEDE4D3, "lightgray" to 0xD9D9DE, "lightgrey" to 0xD9D9DE, "darkgray" to 0x44444C, "darkgrey" to 0x44444C,
        )

        private fun color(s: String?): Int? {
            val t = s?.trim()?.lowercase() ?: return null
            if (t.startsWith("#")) {
                val v = t.drop(1).takeWhile { it.isLetterOrDigit() }
                val x = v.toLongOrNull(16) ?: return null
                return when (v.length) {
                    3, 4 -> (0xFF000000L or ((x shr if (v.length == 4) 4 else 0).let { q -> ((q shr 8 and 15) * 17 shl 16) or ((q shr 4 and 15) * 17 shl 8) or ((q and 15) * 17) })).toInt()
                    6 -> (0xFF000000L or x).toInt()
                    8 -> (((x and 255) shl 24) or (x shr 8)).toInt() // the web puts see-through last
                    else -> null
                }
            }
            if (t.startsWith("rgb")) {
                val v = nums(t)
                if (v.size < 3) return null
                val a = if (v.size > 3) (v[3] * 255).toInt().coerceIn(0, 255) else 255
                return (a shl 24) or (v[0].toInt().coerceIn(0, 255) shl 16) or (v[1].toInt().coerceIn(0, 255) shl 8) or v[2].toInt().coerceIn(0, 255)
            }
            return NAMES[t]?.let { it or (0xFF shl 24) }
        }

        /** One colour, or two that fade into each other. */
        private fun colors(s: String?, gradients: Map<String, Pair<Int, Int>>): Pair<Int?, Int?> {
            val t = s?.trim() ?: return null to null
            if (t == "none" || t == "transparent") return null to null
            if (t.startsWith("url")) return gradients[t.substringAfter('#').substringBefore(')').trim('"', '\'')] ?: (0xFF8A8A93.toInt() to null)
            if (t.startsWith("rgb")) return color(t) to null
            val two = t.split(',')
            return color(two[0]) to two.getOrNull(1)?.let { color(it) }
        }

        private fun light(c: Int): Double {
            fun ch(v: Int) = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
            return 0.2126 * ch(c shr 16 and 255) + 0.7152 * ch(c shr 8 and 255) + 0.0722 * ch(c and 255)
        }

        /** How far apart two colours are in lightness: 1 the same, 21 black on white. */
        fun contrast(a: Int, b: Int): Double { val x = light(a); val y = light(b); return (max(x, y) + 0.05) / (min(x, y) + 0.05) }
    }

    /** An outline: moves, lines, curves and closes, with everything else turned into those. */
    class Shape {
        /** M, L, C or Z for each step, its points in [pts]. */
        val ops = ArrayList<Char>()
        var pts = FloatArray(32); private set
        var used = 0; private set
        private var cx = 0f
        private var cy = 0f
        private var sx = 0f
        private var sy = 0f

        private fun add(vararg v: Float) {
            if (used + v.size > pts.size) pts = pts.copyOf(max(pts.size * 2, used + v.size))
            for (x in v) pts[used++] = if (x.isFinite()) x.coerceIn(-9999f, 9999f) else 0f
        }

        fun move(x: Float, y: Float) { ops += 'M'; add(x, y); cx = x; cy = y; sx = x; sy = y }
        fun line(x: Float, y: Float) { ops += 'L'; add(x, y); cx = x; cy = y }
        fun curve(a: Float, b: Float, c: Float, d: Float, x: Float, y: Float) { ops += 'C'; add(a, b, c, d, x, y); cx = x; cy = y }
        fun close() { ops += 'Z'; cx = sx; cy = sy }

        /** The points it passes through or is pulled by; a touch big for curves, which is fine for placing. */
        fun box(): FloatArray {
            val b = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            fun hit(x: Float, y: Float) { b[0] = min(b[0], x); b[1] = min(b[1], y); b[2] = max(b[2], x); b[3] = max(b[3], y) }
            var i = 0; var px = 0f; var py = 0f
            for (o in ops) when (o) {
                'M', 'L' -> { px = pts[i]; py = pts[i + 1]; i += 2; hit(px, py) }
                'C' -> {
                    for (s in 1..8) {
                        val t = s / 8f; val q = 1 - t
                        hit(
                            q * q * q * px + 3 * q * q * t * pts[i] + 3 * q * t * t * pts[i + 2] + t * t * t * pts[i + 4],
                            q * q * q * py + 3 * q * q * t * pts[i + 1] + 3 * q * t * t * pts[i + 3] + t * t * t * pts[i + 5],
                        )
                    }
                    px = pts[i + 4]; py = pts[i + 5]; i += 6
                }
            }
            return b
        }

        /** An SVG arc as curves. */
        private fun arc(rx0: Float, ry0: Float, turn: Float, large: Boolean, sweep: Boolean, x: Float, y: Float) {
            var rx = abs(rx0).toDouble(); var ry = abs(ry0).toDouble()
            if (rx < 0.01 || ry < 0.01 || (abs(x - cx) < 0.001f && abs(y - cy) < 0.001f)) return line(x, y)
            val phi = turn * PI / 180
            val dx = (cx - x) / 2.0; val dy = (cy - y) / 2.0
            val x1 = cos(phi) * dx + sin(phi) * dy; val y1 = -sin(phi) * dx + cos(phi) * dy
            val grow = x1 * x1 / (rx * rx) + y1 * y1 / (ry * ry)
            if (grow > 1) { rx *= sqrt(grow); ry *= sqrt(grow) }
            val den = rx * rx * y1 * y1 + ry * ry * x1 * x1
            val f = sqrt(max(0.0, (rx * rx * ry * ry - den) / den)) * if (large == sweep) -1 else 1
            val cxp = f * rx * y1 / ry; val cyp = -f * ry * x1 / rx
            val mx = cos(phi) * cxp - sin(phi) * cyp + (cx + x) / 2.0; val my = sin(phi) * cxp + cos(phi) * cyp + (cy + y) / 2.0
            fun angle(ux: Double, uy: Double): Double = acos((ux / sqrt(ux * ux + uy * uy)).coerceIn(-1.0, 1.0)) * if (uy < 0) -1 else 1
            val a1 = angle((x1 - cxp) / rx, (y1 - cyp) / ry)
            var da = angle((-x1 - cxp) / rx, (-y1 - cyp) / ry) - a1
            if (sweep && da < 0) da += 2 * PI else if (!sweep && da > 0) da -= 2 * PI
            val n = ceil(abs(da) / (PI / 2)).toInt().coerceIn(1, 4)
            val step = da / n; val k = 4.0 / 3 * tan(step / 4)
            fun px(c: Double, s: Double) = (mx + rx * cos(phi) * c - ry * sin(phi) * s).toFloat()
            fun py(c: Double, s: Double) = (my + rx * sin(phi) * c + ry * cos(phi) * s).toFloat()
            for (i in 0 until n) {
                val a = a1 + i * step; val b = a + step
                val c1 = cos(a) - k * sin(a); val s1 = sin(a) + k * cos(a)
                val c2 = cos(b) + k * sin(b); val s2 = sin(b) - k * cos(b)
                curve(px(c1, s1), py(c1, s1), px(c2, s2), py(c2, s2), px(cos(b), sin(b)), py(cos(b), sin(b)))
            }
        }

        companion object {
            /** Reads the "d" of a path; stops at the first thing that makes no sense, like a browser does. */
            fun parse(d: String): Shape {
                val s = Shape()
                var i = 0
                fun skip() { while (i < d.length && (d[i].isWhitespace() || d[i] == ',')) i++ }
                fun number(): Float? {
                    skip()
                    val st = i
                    if (i < d.length && (d[i] == '-' || d[i] == '+')) i++
                    var dot = false
                    while (i < d.length && (d[i].isDigit() || (d[i] == '.' && !dot))) { if (d[i] == '.') dot = true; i++ }
                    if (i < d.length && (d[i] == 'e' || d[i] == 'E')) { i++; if (i < d.length && (d[i] == '-' || d[i] == '+')) i++; while (i < d.length && d[i].isDigit()) i++ }
                    return d.substring(st, i).toFloatOrNull()
                }
                /** The two switches of an arc may be written without a space after them. */
                fun flag(): Boolean? { skip(); return when (d.getOrNull(i)) { '0' -> { i++; false }; '1' -> { i++; true }; else -> null } }
                var cmd = ' '
                var last = ' '
                var qx = 0f; var qy = 0f // the last curve's pull, for the smooth ones
                while (true) {
                    skip()
                    if (i >= d.length) break
                    if (d[i].isLetter()) { cmd = d[i]; i++ } else if (cmd == ' ' || cmd == 'Z' || cmd == 'z') break
                    val rel = cmd.isLowerCase()
                    val ox = if (rel) s.cx else 0f; val oy = if (rel) s.cy else 0f
                    val c = cmd.uppercaseChar()
                    if (c == 'Z') { if (s.ops.isNotEmpty()) s.close(); last = 'Z'; continue }
                    if (s.ops.isEmpty() && c != 'M') break
                    when (c) {
                        'M' -> { val x = number() ?: break; val y = number() ?: break; s.move(x + ox, y + oy); cmd = if (rel) 'l' else 'L' }
                        'L' -> { val x = number() ?: break; val y = number() ?: break; s.line(x + ox, y + oy) }
                        'H' -> { val x = number() ?: break; s.line(x + ox, s.cy) }
                        'V' -> { val y = number() ?: break; s.line(s.cx, y + oy) }
                        'C', 'S' -> {
                            val smooth = c == 'S'
                            val ax = if (smooth) (if (last == 'C' || last == 'S') 2 * s.cx - qx else s.cx) else (number() ?: break) + ox
                            val ay = if (smooth) (if (last == 'C' || last == 'S') 2 * s.cy - qy else s.cy) else (number() ?: break) + oy
                            val bx = (number() ?: break) + ox; val by = (number() ?: break) + oy
                            val x = (number() ?: break) + ox; val y = (number() ?: break) + oy
                            s.curve(ax, ay, bx, by, x, y); qx = bx; qy = by
                        }
                        'Q', 'T' -> {
                            val smooth = c == 'T'
                            val ax = if (smooth) (if (last == 'Q' || last == 'T') 2 * s.cx - qx else s.cx) else (number() ?: break) + ox
                            val ay = if (smooth) (if (last == 'Q' || last == 'T') 2 * s.cy - qy else s.cy) else (number() ?: break) + oy
                            val x = (number() ?: break) + ox; val y = (number() ?: break) + oy
                            s.curve(s.cx + (ax - s.cx) * 2 / 3, s.cy + (ay - s.cy) * 2 / 3, x + (ax - x) * 2 / 3, y + (ay - y) * 2 / 3, x, y); qx = ax; qy = ay
                        }
                        'A' -> {
                            val rx = number() ?: break; val ry = number() ?: break; val turn = number() ?: break
                            val large = flag() ?: break; val sweep = flag() ?: break
                            val x = number() ?: break; val y = number() ?: break
                            s.arc(rx, ry, turn, large, sweep, x + ox, y + oy)
                        }
                        else -> break
                    }
                    last = c
                    if (s.ops.size > 600) break
                }
                return s
            }
        }
    }
}
