package com.reelcap.app.ui.onboarding

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelcap.app.R
import com.reelcap.app.caption.CaptionRenderer
import com.reelcap.app.caption.CaptionTimeline
import com.reelcap.app.caption.RenderGraphic
import com.reelcap.app.caption.RenderGroup
import com.reelcap.app.caption.RenderWord
import com.reelcap.app.caption.TitleRenderer
import com.reelcap.app.data.CaptionPlace
import com.reelcap.app.data.CaptionStyle
import com.reelcap.app.data.EditStyle
import com.reelcap.app.data.Effects
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.Templates
import com.reelcap.app.data.TitleKind
import com.reelcap.app.data.TitleMark
import com.reelcap.app.data.TitleRow
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.components.rememberHaptic
import com.reelcap.app.ui.components.rememberLoopClock
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.ui.theme.SmoothCorners
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.math.sin

/** Room the button at the bottom takes on every page. */
internal val DockHeight = 96.dp

/** What's under the pictures, so a short one ends in the dark. */
internal val Night = Color(0xFF080809)

private const val PHOTO_W = 900
private const val PHOTO_H = 1700
private val Sun = Color(0xFFFFD23D)

private fun c01(x: Float) = x.coerceIn(0f, 1f)
private fun ease(x: Float): Float { val t = c01(x); return t * t * (3f - 2f * t) }

private fun photoRequest(context: android.content.Context, @DrawableRes res: Int, w: Int, h: Int) =
    coil.request.ImageRequest.Builder(context).data(res).size(w, h).memoryCacheKey("onboarding_$res").crossfade(false).build()

/** Reads the pictures of the coming pages ahead of time, so no page has to wait for its own. */
@Composable
internal fun PreloadPhotos() {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        val loader = coil.Coil.imageLoader(context)
        listOf(R.drawable.man_a, R.drawable.man_b, R.drawable.man_c, R.drawable.man_f, R.drawable.man_e, R.drawable.man_d)
            .forEach { loader.execute(photoRequest(context, it, PHOTO_W, PHOTO_H)) }
        broll.forEach { loader.execute(photoRequest(context, it, 540, 960)) }
    }
}

/** How far down the picture the hair (or hat) starts. */
internal fun headAt(@DrawableRes res: Int) = when (res) {
    R.drawable.man_a -> 0.18f
    R.drawable.man_b -> 0.14f
    R.drawable.man_d -> 0.16f
    else -> 0.115f
}

/** A person, as wide as the screen and never zoomed in further than that. */
@Composable
internal fun Photo(@DrawableRes res: Int, modifier: Modifier = Modifier, grey: Boolean = false) {
    val context = LocalContext.current
    coil.compose.AsyncImage(
        model = remember(res) { photoRequest(context, res, PHOTO_W, PHOTO_H) },
        contentDescription = null,
        modifier = modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).aspectRatio(PHOTO_W / PHOTO_H.toFloat()),
        contentScale = ContentScale.Crop,
        colorFilter = if (grey) remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) } else null,
    )
}

/** The page layout for everything that is shown rather than asked: a full-screen picture with the words at the bottom. */
@Composable
internal fun PhotoStep(title: String, body: String, photo: @Composable BoxScope.() -> Unit, slot: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Night).clipToBounds()) {
        photo()
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(0f to Night.copy(alpha = 0.55f), 0.17f to Color.Transparent))
            drawRect(Brush.verticalGradient(0.36f to Color.Transparent, 0.66f to Night.copy(alpha = 0.78f), 0.86f to Night))
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = DockHeight)) {
            slot()
            Column(Modifier.padding(horizontal = 22.dp)) {
                AppearText(title, RCType.OnboardTitle.copy(fontSize = 36.sp, fontWeight = FontWeight.Bold, lineHeight = 39.sp, color = Color.White), 0)
                VSpacer(8.dp)
                AppearText(body, RCType.OnboardBody.copy(fontSize = 17.sp, lineHeight = 24.sp, color = Color.White.copy(alpha = 0.78f)), 1)
            }
        }
    }
}

@Composable
internal fun AppearText(text: String, style: TextStyle, index: Int) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(100L + index * 90L); a.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
    Text(text, style = style, modifier = Modifier.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 24f })
}

// ─────────────────────────────── Captions, drawn by the real renderer ───────────────────────────────

private class Caption(val style: CaptionStyle, val timeline: CaptionTimeline)

/** [text] said at [per] ms a word, with `*` before the words that matter. The last words stay until [holdMs]. */
private fun caption(text: String, style: CaptionStyle, id: String, per: Long = 330, startMs: Long = 0, scale: Float = 1f, holdMs: Long = 0): Caption {
    val said = text.split(" ")
    val words = said.mapIndexed { i, w ->
        val t = w.removePrefix("*")
        val end = startMs + (i + 1) * per
        RenderWord(if (style.uppercase) t.uppercase() else t, startMs + i * per, if (i == said.lastIndex) maxOf(end, holdMs) else end, w.startsWith("*"))
    }
    val groups = words.chunked(style.wordsPerLine.coerceIn(1, 4)).mapIndexed { i, ws -> RenderGroup("$id$i", ws.first().startMs, ws.last().endMs, ws) }
    return Caption(style.copy(place = CaptionPlace(0.5f, 0.5f, scale)), CaptionTimeline(groups, emptyList(), words.last().endMs + 400))
}

private fun look(id: String) = Templates.byId(id)?.style ?: CaptionStyle()

private val plain = Effects(viral = false, emojiPops = false)

/** Plays the caption [pick] returns, at the time it returns. The clock is read while drawing only. */
@Composable
private fun CaptionLine(renderer: CaptionRenderer, clock: State<Long>, height: Dp, pick: (Long) -> Pair<Caption, Long>?) {
    Canvas(Modifier.fillMaxWidth().height(height)) {
        val (c, at) = pick(clock.value) ?: return@Canvas
        val w = size.width.toInt()
        withTransform({ translate(0f, (size.height - w) / 2f) }) {
            drawIntoCanvas { renderer.draw(it.nativeCanvas, w, w, at, c.timeline, c.style, plain) }
        }
    }
}

// ─────────────────────────────── Welcome ───────────────────────────────

/** Three people, one after the other: each starts as a grey clip and turns into a finished reel. */
@Composable
internal fun WelcomeStep(renderer: CaptionRenderer, ai: Boolean) {
    val per = 3600L
    val clock = rememberLoopClock(per * 3)
    val people = listOf(R.drawable.man_a, R.drawable.man_d, R.drawable.man_b)
    val captions = remember {
        listOf(
            caption("start *before you feel *ready", look("sunset"), "w0", startMs = 650, holdMs = 3450),
            caption("one *simple *trick works", look("hormozi"), "w1", startMs = 650, holdMs = 3450),
            caption("this *part really matters", look("marker"), "w2", per = 420, startMs = 650, holdMs = 3450),
        )
    }
    fun shown(i: Int, t: Long): Float {
        val now = (t / per).toInt()
        val lt = (t % per).toFloat()
        return when (i) { now -> ease(lt / 380f); (now + 2) % 3 -> 1f - ease((lt - 200f) / 380f); else -> 0f }
    }
    PhotoStep(
        "Talk. We do\nthe editing.",
        if (ai) "Captions, titles and cuts in minutes. Want a change? Just tell the AI." else "Captions, titles and cuts, made for you in minutes.",
        photo = {
            people.forEachIndexed { i, p ->
                Box(Modifier.graphicsLayer { alpha = shown(i, clock.value) }) {
                    Photo(p, Modifier.graphicsLayer { pushIn(1f + 0.05f * ((clock.value % per) / per.toFloat())) })
                    Photo(p, Modifier.graphicsLayer {
                        pushIn(1f + 0.05f * ((clock.value % per) / per.toFloat()))
                        alpha = if ((clock.value / per).toInt() == i) 1f - ease((clock.value % per - 620f) / 420f) else 0f
                    }, grey = true)
                }
            }
        },
    ) {
        CaptionLine(renderer, clock, 120.dp) { t -> captions[(t / per).toInt().coerceIn(0, 2)] to t % per }
        VSpacer(10.dp)
    }
}

/** Scales around the face. */
private fun androidx.compose.ui.graphics.GraphicsLayerScope.pushIn(s: Float) {
    transformOrigin = TransformOrigin(0.5f, 0.28f)
    scaleX = s
    scaleY = s
}

// ─────────────────────────────── Captions ───────────────────────────────

internal val captionPicks = listOf("creator", "hormozi", "box_slide", "marker", "comic", "neon_glow", "clean_bar")

/** Real caption styles over a video. They take turns until one is tapped; the tapped one becomes the default. */
@Composable
internal fun CaptionsStep(renderer: CaptionRenderer, picked: String?, onPick: (String) -> Unit) {
    val haptic = rememberHaptic()
    val offered = remember { captionPicks.mapNotNull { Templates.byId(it) } }
    var turn by remember { mutableIntStateOf(0) }
    LaunchedEffect(picked) { while (picked == null) { delay(2600); turn = (turn + 1) % offered.size } }
    val at = picked?.let { p -> offered.indexOfFirst { it.id == p } }?.takeIf { it >= 0 } ?: turn
    val captions = remember { offered.map { t -> caption("this is *how you go *viral", t.style, "c${t.id}", per = 380) } }
    val clock = rememberLoopClock(380L * 6 + 320)
    val scroll = rememberScrollState()
    LaunchedEffect(at) { scroll.animateScrollTo((scroll.maxValue * at / (offered.size - 1f)).roundToInt(), tween(420)) }
    PhotoStep(
        "Every word, on time",
        "Each word lights up as you say it. Tap a style to start with it.",
        photo = { Photo(R.drawable.man_b) },
    ) {
        CaptionLine(renderer, clock, 130.dp) { t -> captions[at] to t }
        VSpacer(14.dp)
        Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 22.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            offered.forEachIndexed { i, t ->
                val on = i == at
                val bg by animateColorAsState(if (on) Color.White else Color.White.copy(alpha = 0.18f), tween(180), label = "chip")
                val ink by animateColorAsState(if (on) Color(0xFF111114) else Color.White, tween(180), label = "chipInk")
                Text(
                    t.name, style = RCType.Button.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = ink, maxLines = 1,
                    modifier = Modifier.pressScale { haptic.tick(); onPick(t.id) }.clip(SmoothCorners(13.dp)).background(bg).padding(horizontal = 16.dp, vertical = 11.dp),
                )
            }
        }
        VSpacer(20.dp)
    }
}

// ─────────────────────────────── Cuts ───────────────────────────────

/** Pauses in the sound turn red and close up, then the camera moves in twice. */
@Composable
internal fun CutsStep() {
    val clock = rememberLoopClock(6200)
    fun zoom(t: Float) = 1f + 0.16f * (ease((t - 2500f) / 240f) - ease((t - 3700f) / 200f)) + 0.24f * (ease((t - 4300f) / 240f) - ease((t - 5700f) / 260f))
    PhotoStep(
        "Pauses out, zooms in",
        "Silences and “umm”s are cut, and the camera moves in when it matters.",
        photo = { Photo(R.drawable.man_f, Modifier.graphicsLayer { pushIn(zoom(clock.value.toFloat())) }) },
    ) {
        val parts = remember { listOf(1.3f to false, 0.7f to true, 1.0f to false, 0.55f to true, 1.2f to false) }
        val measurer = rememberTextMeasurer(8)
        val label = RCType.Meta.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
        Canvas(Modifier.padding(horizontal = 22.dp).fillMaxWidth().height(104.dp).clip(SmoothCorners(20.dp)).background(Color(0xCC111114)).padding(horizontal = 16.dp, vertical = 14.dp)) {
            val t = clock.value.toFloat()
            val mark = ease((t - 700f) / 320f)
            val cut = ease((t - 1400f) / 650f) - ease((t - 5900f) / 250f)
            drawText(measurer.measure(if (cut > 0.02f) "%.1f seconds of silence cut".format(3.4f * cut) else "Finding the pauses", label, softWrap = false, maxLines = 1))
            val top = 30.dp.toPx()
            val h = size.height - top
            val scale = size.width / parts.sumOf { it.first.toDouble() }.toFloat()
            var x = 0f
            parts.forEachIndexed { si, (len, silent) ->
                val ww = (if (silent) len * (1f - cut) else len) * scale
                if (ww > 0.5f) {
                    val bars = (len * scale / 7.dp.toPx()).toInt().coerceAtLeast(1)
                    val bw = ww / bars
                    for (b in 0 until bars) {
                        val hh = h * if (silent) 0.1f else 0.3f + 0.7f * (0.5f + 0.5f * sin((si * 7 + b) * 1.3f))
                        val c = if (silent) androidx.compose.ui.graphics.lerp(Color.White.copy(alpha = 0.45f), Color(0xFFFF5A45), mark) else Color.White
                        drawRoundRect(c, Offset(x + b * bw + bw * 0.2f, top + (h - hh) / 2f), Size(bw * 0.6f, hh), CornerRadius(bw * 0.3f))
                    }
                }
                x += ww
            }
        }
        VSpacer(24.dp)
    }
}

// ─────────────────────────────── The AI chat ───────────────────────────────

private const val ASK_1 = "Make the captions bigger and yellow"
private const val ASK_2 = "Zoom in at the end"

private data class ChatFrame(val second: Boolean, val draft: String, val sent: Boolean, val answered: Boolean, val dot: Int)

private fun chatFrame(t: Long): ChatFrame {
    val second = t >= 5000L
    val lt = if (second) t - 5000L else t
    val sent = lt >= 2100L
    val answered = lt >= 3200L
    val draft = if (sent) "" else (if (second) ASK_2 else ASK_1).take(((lt - 300L).coerceAtLeast(0) / 42L).toInt())
    return ChatFrame(second, draft, sent, answered, if (sent && !answered) ((lt / 200L) % 3L).toInt() else 0)
}

/** Two requests typed into the chat, each one changing the video above it. */
@Composable
internal fun ChatStep(renderer: CaptionRenderer, name: String) {
    val clock = rememberLoopClock(10_600)
    // Only what the chat shows is recomposed, when it changes; the caption and zoom above are only drawn.
    val f by remember { derivedStateOf { chatFrame(clock.value) } }
    val small = remember { caption("say it once *watch it change", look("minimal_soft"), "s0", per = 300) }
    val big = remember { caption("say it once *watch it change", look("hormozi"), "s1", per = 300, scale = 1.15f) }
    PhotoStep(
        "Or just tell the AI",
        "Type what you want and $name makes the edit. In beta, part of Pro + AI.",
        photo = {
            Photo(R.drawable.man_e, Modifier.graphicsLayer {
                val t = clock.value.toFloat()
                pushIn(1f + 0.22f * (ease((t - 8200f) / 320f) - ease((t - 10_350f) / 240f)))
            })
        },
    ) {
        CaptionLine(renderer, clock, 116.dp) { t -> (if (t in 3200L..10_400L) big else small) to t % 2100L }
        VSpacer(12.dp)
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).height(116.dp), verticalArrangement = Arrangement.Bottom) {
            if (f.sent) {
                Bubble(if (f.second) ASK_2 else ASK_1, f.second)
                VSpacer(12.dp)
                Row(Modifier.fillMaxWidth().height(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    LIcon(Lucide.Sparkles, null, tint = Color(0xFFFF6B4A), size = 17.dp, strokeWidth = 2.2f)
                    Box(Modifier.width(9.dp))
                    if (f.answered) Text(
                        if (f.second) "Done, it moves in on the last line." else "Done, bigger and yellow now.",
                        style = RCType.BodyRow.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium), color = Color.White, maxLines = 1,
                    ) else repeat(3) { i ->
                        val on = f.dot == i
                        Box(Modifier.padding(end = 5.dp).size(7.dp).clip(CircleShape).background(Color.White.copy(alpha = if (on) 0.9f else 0.35f)))
                    }
                }
            }
        }
        VSpacer(14.dp)
        Row(
            Modifier.padding(horizontal = 22.dp).fillMaxWidth().height(50.dp).clip(SmoothCorners(18.dp)).background(Color(0xFF242427)).padding(start = 16.dp, end = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val draft = f.draft
            Text(
                draft.ifEmpty { "Message $name" }, maxLines = 1, style = RCType.BodyRow.copy(fontSize = 16.sp),
                color = if (draft.isEmpty()) Color.White.copy(alpha = 0.5f) else Color.White, modifier = Modifier.weight(1f),
            )
            Box(Modifier.size(36.dp).clip(CircleShape).background(if (draft.isEmpty()) Color.White.copy(alpha = 0.14f) else RC.Accent), contentAlignment = Alignment.Center) {
                LIcon(Lucide.ArrowUp, null, tint = Color.White, size = 18.dp, strokeWidth = 2.4f)
            }
        }
        VSpacer(24.dp)
    }
}

@Composable
private fun Bubble(text: String, key: Boolean) {
    val a = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { a.animateTo(1f, tween(260, easing = FastOutSlowInEasing)) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Text(
            text, style = RCType.BodyRow.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium, lineHeight = 21.sp), color = Color(0xFF111114),
            modifier = Modifier.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 30f }.widthIn(max = 320.dp)
                .clip(SmoothCorners(topStart = 18.dp, topEnd = 18.dp, bottomEnd = 5.dp, bottomStart = 18.dp)).background(Color.White).padding(horizontal = 15.dp, vertical = 10.dp),
        )
    }
}

// ─────────────────────────────── Titles ───────────────────────────────

private const val FILM_PER = 2500L

/** Three moments over the speaker, drawn by the same code that draws them in a video: as titles, or as pop-ups. */
private fun film(style: EditStyle): Caption {
    val titles = style == EditStyle.CREATOR
    val said = listOf("I made fifty thousand dollars", "Step one hook them fast", "It's not luck it's hard work")
    val rows = listOf(
        listOf(TitleRow("I made"), TitleRow("$50,000", TitleKind.BIG, 420), TitleRow("in one year", TitleKind.SMALL, 1050)),
        listOf(TitleRow("Step 01", TitleKind.CHIP), TitleRow("Hook them", TitleKind.LINE, 320), TitleRow("in 3 seconds", TitleKind.BIG, 900)),
        listOf(TitleRow("Luck", TitleKind.LINE, 0, mark = TitleMark.STRIKE, markMs = 620), TitleRow("Hard work", TitleKind.BIG, 900)),
    )
    val cards = listOf(
        Graphic("c0", GraphicType.CHART, 0, value = 50000.0, fromValue = 0.0, prefix = "$", label = "REVENUE", design = 1, scale = 1.02f),
        Graphic("c1", GraphicType.STEP, 0, value = 1.0, label = "HOOK THEM FAST", design = 0, scale = 1.2f),
        Graphic("c2", GraphicType.COMPARE, 0, label = "Luck | Work", design = 0, scale = 1.2f),
    )
    val list = said.indices.map { i ->
        val from = i * FILM_PER
        if (titles) RenderGraphic(Graphic("t$i", GraphicType.TITLE, from, FILM_PER, x = 0.5f, y = 0.405f, scale = 1.28f, rows = rows[i]), from, from + FILM_PER - 60, TitleRenderer.beats(rows[i]))
        else RenderGraphic(cards[i].copy(atMs = from, x = 0.5f, y = 0.405f), from + 420, from + FILM_PER - 60)
    }
    val captions = look(style.captions).copy(place = CaptionPlace(0.5f, 0.54f, if (titles) 1.1f else 0.85f))
    val words = said.flatMapIndexed { i, t -> caption(t, captions, "t$i", per = 340, startMs = i * FILM_PER + 120).timeline.groups }
    return Caption(captions, CaptionTimeline(words, emptyList(), FILM_PER * 3, list))
}

/** How videos get edited: big titles or pop-ups. Tapping one plays it and makes it theirs. */
@Composable
internal fun PopUpsStep(renderer: CaptionRenderer, picked: EditStyle, onPick: (EditStyle) -> Unit) {
    val haptic = rememberHaptic()
    val offered = remember { EditStyle.starts }
    val films = remember { offered.associateWith(::film) }
    val shown = films.getValue(if (picked in offered) picked else offered.first())
    // Starts over with the first moment when the other one is tapped.
    val clock = key(picked) { rememberLoopClock(FILM_PER * 3) }
    val choice = offered.size > 1
    PhotoStep(
        if (choice) "Pick your\nediting style" else "Pop-ups, right\non your words",
        if (choice) "Big titles over your head, or cards that pop in. You can switch any time." else "Steps, prices and key points show up as you say them.",
        photo = { Photo(R.drawable.man_c) },
    ) {
        Canvas(Modifier.fillMaxWidth().height(if (choice) 176.dp else 196.dp)) {
            // A whole 9:16 frame, of which only the part with the words is in view.
            val w = size.width.toInt(); val h = w * 16 / 9
            withTransform({ translate(0f, size.height / 2f - h * 0.465f) }) {
                drawIntoCanvas { renderer.draw(it.nativeCanvas, w, h, clock.value, shown.timeline, shown.style, plain) }
            }
        }
        if (choice) {
            VSpacer(6.dp)
            Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                offered.forEach { s ->
                    val on = s == picked
                    val bg by animateColorAsState(if (on) Color.White else Color.White.copy(alpha = 0.18f), tween(180), label = "chip")
                    val ink by animateColorAsState(if (on) Color(0xFF111114) else Color.White, tween(180), label = "chipInk")
                    Box(
                        Modifier.weight(1f).semantics { selected = on }.pressScale { haptic.tick(); onPick(s) }
                            .clip(SmoothCorners(13.dp)).background(bg).padding(vertical = 13.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(s.label, style = RCType.Button.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold), color = ink, maxLines = 1) }
                }
            }
            VSpacer(12.dp)
        }
        VSpacer(6.dp)
    }
}

// ─────────────────────────────── B-roll ───────────────────────────────

private val broll = listOf(R.drawable.broll_road, R.drawable.broll_city, R.drawable.broll_coffee, R.drawable.broll_desk)

/** The person talks, and the picture cuts away to clips from the gallery while the caption goes on. */
@Composable
internal fun BRollStep(renderer: CaptionRenderer) {
    val context = LocalContext.current
    val clock = rememberLoopClock(7200)
    val line = remember { caption("we *drove for two days then the *city then *coffee again", look("box_slide"), "b", per = 520, startMs = 600) }
    // Which clip is on screen: -1 is the person.
    fun clip(t: Long) = when (t) { in 1500L..3200L -> 0; in 4000L..5000L -> 1; in 5300L..6600L -> 2; else -> -1 }
    val on by remember { derivedStateOf { clip(clock.value) } }
    PhotoStep(
        "B-roll in the right spots",
        "Edio finds the moments that need a picture. You pick the photos and clips.",
        photo = {
            Photo(R.drawable.man_d)
            broll.take(3).forEachIndexed { i, res ->
                coil.compose.AsyncImage(
                    model = remember(res) { photoRequest(context, res, 540, 960) }, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(540 / 960f).graphicsLayer {
                        alpha = if (clip(clock.value) == i) 1f else 0f
                        val s = 1.02f + 0.06f * ((clock.value % 1800) / 1800f)
                        scaleX = s; scaleY = s
                    },
                )
            }
        },
    ) {
        CaptionLine(renderer, clock, 110.dp) { t -> line to t }
        VSpacer(14.dp)
        Row(Modifier.padding(horizontal = 22.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            broll.forEachIndexed { i, res ->
                val lit by animateColorAsState(if (on == i) Color.White else Color.White.copy(alpha = 0f), tween(160), label = "clip")
                Box(Modifier.size(62.dp, 78.dp).clip(SmoothCorners(15.dp)).background(lit).padding(3.dp)) {
                    coil.compose.AsyncImage(
                        model = remember(res) { photoRequest(context, res, 540, 960) }, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(SmoothCorners(12.dp)),
                    )
                }
            }
        }
        VSpacer(22.dp)
    }
}

// ─────────────────────────────── Editor ───────────────────────────────

/** A small timeline that plays by itself while the end of a pop-up gets dragged out. */
@Composable
internal fun EditorStep(renderer: CaptionRenderer) {
    val clock = rememberLoopClock(6000)
    val line = remember { caption("now it is *your turn to *cut", look("comic"), "e", per = 420, startMs = 300) }
    val measurer = rememberTextMeasurer(16)
    PhotoStep(
        "Edit it your way",
        "Split, trim and change the speed. Drag captions and pop-ups wherever you want.",
        photo = { Photo(R.drawable.man_a) },
    ) {
        CaptionLine(renderer, clock, 110.dp) { t -> line to t }
        VSpacer(14.dp)
        val label = RCType.Meta.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Canvas(Modifier.fillMaxWidth().height(148.dp).background(Color(0xE6111114))) {
            val t = clock.value
            val mid = size.width / 2f
            val sec = 96.dp.toPx()
            val shift = mid - (t / 6000f) * 4f * sec
            val r = CornerRadius(9.dp.toPx())
            fun chip(from: Float, to: Float, y: Float, h: Float, bg: Color, fg: Color, text: String) {
                val x0 = shift + from * sec
                val x1 = shift + to * sec
                if (x1 < 0 || x0 > size.width) return
                drawRoundRect(bg, Offset(x0, y), Size(x1 - x0, h), r)
                if (text.isNotEmpty()) {
                    val m = measurer.measure(text, label, softWrap = false, maxLines = 1)
                    drawText(m, fg, Offset(x0 + 10.dp.toPx(), y + (h - m.size.height) / 2f))
                }
            }
            val y1 = 16.dp.toPx(); val h1 = 30.dp.toPx()
            val y2 = 54.dp.toPx()
            val y3 = 94.dp.toPx(); val h3 = 40.dp.toPx()
            chip(0.05f, 1.15f, y1, h1, Sun, Color(0xFF111114), "now it is")
            chip(1.2f, 2.3f, y1, h1, Sun, Color(0xFF111114), "your turn")
            chip(2.35f, 3.3f, y1, h1, Sun, Color(0xFF111114), "to cut")
            chip(0.3f, 1.1f, y2, h1, Color(0xFF4A4A52), Color.White, "Zoom")
            // The pop-up being made longer by its edge.
            val end = 2.4f + 0.9f * (ease((t - 1400f) / 1100f) - ease((t - 5600f) / 300f))
            chip(1.5f, end, y2, h1, RC.Accent, Color.White, "Pop-up")
            val hx = shift + end * sec
            drawRoundRect(Color.White, Offset(hx - 3.dp.toPx(), y2 + 5.dp.toPx()), Size(5.dp.toPx(), h1 - 10.dp.toPx()), CornerRadius(3.dp.toPx()))
            listOf(0f to 1.45f, 1.5f to 2.6f, 2.65f to 4.1f).forEachIndexed { ci, (a, b) ->
                val x0 = shift + a * sec
                val x1 = shift + b * sec
                drawRoundRect(Color(0xFF2C2C31), Offset(x0, y3), Size(x1 - x0, h3), r)
                val n = ((x1 - x0) / 6.dp.toPx()).toInt()
                for (i in 1 until n) {
                    val hh = h3 * (0.18f + 0.5f * (0.5f + 0.5f * sin((i + ci * 5) * 1.17f)) * (0.6f + 0.4f * sin(i * 0.37f)))
                    drawRoundRect(Color.White.copy(alpha = 0.75f), Offset(x0 + i * 6.dp.toPx(), y3 + (h3 - hh) / 2f), Size(2.5.dp.toPx(), hh), CornerRadius(2.dp.toPx()))
                }
            }
            drawLine(Color.White, Offset(mid, 6.dp.toPx()), Offset(mid, size.height - 6.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
            drawCircle(Color.White, 5.dp.toPx(), Offset(mid, 7.dp.toPx()))
        }
        VSpacer(24.dp)
    }
}

/** A ring that fills up with [progress]. */
@Composable
internal fun RingProgress(progress: () -> Float, modifier: Modifier = Modifier) {
    val track = RC.SurfaceRaised
    val accent = RC.Accent
    Canvas(modifier) {
        val s = Stroke(10.dp.toPx(), cap = StrokeCap.Round)
        val inset = s.width / 2f
        val box = Size(size.width - s.width, size.height - s.width)
        drawArc(track, 0f, 360f, false, Offset(inset, inset), box, style = s)
        drawArc(accent, -90f, 360f * progress(), false, Offset(inset, inset), box, style = s)
    }
}
