package com.reelcap.app.ui.onboarding

import android.content.Context
import android.net.ConnectivityManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.theme.SmoothCorners
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.reelcap.app.R
import com.reelcap.app.ui.components.DarkBehindBars
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.data.Language
import com.reelcap.app.data.ScriptMode
import com.reelcap.app.ui.components.RCProgressBar
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.Wordmark
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.components.rememberHaptic
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.whisper.ModelState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Every screen of the onboarding, in order. Questions are mixed with feature reveals to keep it moving. */
private enum class Step { Welcome, Make, Captions, Speak, Spark, Cuts, Platforms, Graphics, BRoll, Time, Editor, Goal, Building, Result }

private data class Opt(val icon: LucideIcon?, val label: String, val sub: String? = null)

private val makeOpts = listOf(
    Opt(Lucide.Mic, "Tips to camera"),
    Opt(Lucide.Briefcase, "Business and money"),
    Opt(Lucide.Users, "Podcasts"),
    Opt(Lucide.GraduationCap, "Teaching"),
    Opt(Lucide.Camera, "Vlogs"),
    Opt(Lucide.Sparkles, "Something else"),
)
private val platformOpts = listOf(
    Opt(Lucide.Instagram, "Instagram Reels"),
    Opt(Lucide.Tiktok, "TikTok"),
    Opt(Lucide.Youtube, "YouTube Shorts"),
    Opt(Lucide.Facebook, "Facebook"),
)
private val speakOpts = listOf(
    Opt(null, "English", "Captions in English"),
    Opt(null, "Urdu", "Roman Urdu or اردو"),
    Opt(null, "Hindi", "Hinglish or हिन्दी"),
    Opt(null, "A mix of them", "We detect it for you"),
)
private val timeOpts = listOf(
    Opt(Lucide.Zap, "Under 15 minutes"),
    Opt(Lucide.Clock, "15 to 30 minutes"),
    Opt(Lucide.Timer, "30 to 60 minutes"),
    Opt(Lucide.Timer, "Over an hour"),
    Opt(Lucide.Smile, "I don't edit yet"),
)
private val goalOpts = listOf(
    Opt(Lucide.TrendingUp, "Grow my followers"),
    Opt(Lucide.DollarSign, "Get clients and sales"),
    Opt(Lucide.Clock, "Save time every week"),
    Opt(Lucide.Sparkles, "Look more professional"),
)

@Composable
fun OnboardingScreen(onFinish: () -> Unit) {
    val vm: OnboardingViewModel = hiltViewModel()
    val haptic = rememberHaptic()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var stepIdx by rememberSaveable { mutableIntStateOf(0) }
    var forward by remember { mutableStateOf(true) }
    var make by rememberSaveable { mutableIntStateOf(-1) }
    var platforms by rememberSaveable { mutableStateOf(setOf<Int>()) }
    var speak by rememberSaveable { mutableIntStateOf(-1) }
    var native by rememberSaveable { mutableStateOf(false) }
    var time by rememberSaveable { mutableIntStateOf(-1) }
    var goals by rememberSaveable { mutableStateOf(setOf<Int>()) }
    var look by rememberSaveable { mutableStateOf<String?>(null) }
    // The Spark page only shows while the AI plan is on (it can be switched off over the air).
    val ai = com.reelcap.app.update.Live.current.ai
    val steps = remember { Step.entries.filter { (it != Step.Spark || ai.on) && com.reelcap.app.update.Live.current.onboarding.shows(it.name) }
        // Never without an end: the last page is what closes onboarding.
        .let { l -> if (Step.Result in l) l else l + Step.Result } }
    val step = steps[stepIdx.coerceIn(0, steps.lastIndex)]

    fun go(delta: Int) {
        val next = (stepIdx + delta).coerceIn(0, steps.lastIndex)
        if (next == stepIdx) return
        forward = delta > 0
        haptic.tick()
        stepIdx = next
        if (delta > 0) com.reelcap.app.analytics.CloudAnalytics.capture("onboarding_step", mapOf("step" to steps[next].name, "index" to next))
    }
    // The style tapped on the captions page, or one that suits what they make.
    fun templateId() = look ?: when (make) { 1 -> "hormozi"; 2 -> "podcast_clean"; 3 -> "box_slide"; 4 -> "minimal_soft"; else -> "bold_pop" }
    fun applyAnswers() {
        val language = when (speak) { 0 -> Language.ENGLISH; 1 -> Language.URDU; 2 -> Language.HINDI; else -> Language.AUTO }
        vm.applyAnswers(language, if (native) ScriptMode.NATIVE else ScriptMode.ROMAN, templateId())
        if (!isMetered(context)) vm.download()
    }
    fun finish() {
        // The Building page normally does this, but it can be switched off over the air.
        if (Step.Building !in steps) applyAnswers()
        com.reelcap.app.analytics.CloudAnalytics.capture(
            "onboarding_done",
            mapOf(
                "makes" to makeOpts.getOrNull(make)?.label,
                "platforms" to platforms.sorted().mapNotNull { platformOpts.getOrNull(it)?.label }.joinToString(", "),
                "speaks" to speakOpts.getOrNull(speak)?.label,
                "script" to if (speak == 1 || speak == 2) (if (native) "Native" else "Roman") else null,
                "edit_time" to timeOpts.getOrNull(time)?.label,
                "caption_style" to look,
                "goals" to goals.sorted().mapNotNull { goalOpts.getOrNull(it)?.label }.joinToString(", "),
            ),
        )
        onFinish()
    }
    fun autoNext() {
        val at = stepIdx
        scope.launch { delay(340); if (stepIdx == at) go(1) }
    }

    if (com.reelcap.app.BuildConfig.TEST_TOOLS) {
        val jump by com.reelcap.app.ui.navigation.DebugNav.onboardingStep.collectAsStateWithLifecycle()
        LaunchedEffect(jump) {
            val j = jump ?: return@LaunchedEffect
            make = 1; platforms = setOf(0, 2); speak = 1; time = 2; goals = setOf(0, 2)
            forward = true
            stepIdx = j.coerceIn(0, steps.lastIndex)
            com.reelcap.app.ui.navigation.DebugNav.onboardingStep.value = null
        }
    }

    BackHandler(enabled = stepIdx > 0 && step != Step.Building) { go(-1) }

    val canContinue = when (step) {
        Step.Make -> make >= 0
        Step.Platforms -> platforms.isNotEmpty()
        Step.Speak -> speak >= 0
        Step.Time -> time >= 0
        Step.Goal -> goals.isNotEmpty()
        Step.Building -> false
        else -> true
    }

    val shown = step in PhotoPages
    DarkBehindBars(status = true, nav = shown)
    PreloadPhotos()

    Box(Modifier.fillMaxSize().background(Night)) {
        AnimatedContent(
            targetState = step,
            modifier = Modifier.fillMaxSize(),
            // The new page fades in over the old one, which stays until it's covered: no dark blink in between.
            transitionSpec = { fadeIn(tween(340)) togetherWith fadeOut(tween(1, delayMillis = 340)) },
            label = "step",
        ) { s ->
            when (s) {
                Step.Welcome -> WelcomeStep(vm.renderer, ai.on)
                Step.Captions -> CaptionsStep(vm.renderer, look) { look = it }
                Step.Cuts -> CutsStep()
                Step.Spark -> ChatStep(vm.renderer, ai.safeName)
                Step.Graphics -> PopUpsStep(vm.renderer)
                Step.BRoll -> BRollStep(vm.renderer)
                Step.Editor -> EditorStep(vm.renderer)
                Step.Make -> SheetStep(R.drawable.man_a, "What do you make?", "Edio picks a style that fits.") {
                    makeOpts.chunked(2).forEachIndexed { row, pair ->
                        Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEachIndexed { col, o ->
                                val i = row * 2 + col
                                OptionTile(o, make == i, Modifier.weight(1f)) { make = i; autoNext() }
                            }
                        }
                    }
                }
                Step.Platforms -> SheetStep(R.drawable.man_d, "Where do you post?", "Pick all that apply.") {
                    platformOpts.forEachIndexed { i, o ->
                        OptionRow(o, i in platforms, multi = true) { platforms = if (i in platforms) platforms - i else platforms + i }
                    }
                }
                Step.Speak -> SheetStep(R.drawable.man_d, "What language do you speak in your videos?", "Your captions will match.") {
                    speakOpts.forEachIndexed { i, o -> OptionRow(o, speak == i, multi = false) { speak = i; if (i == 0 || i == 3) autoNext() } }
                    if (speak == 1 || speak == 2) {
                        VSpacer(6.dp)
                        Text("How should the captions be written?", style = RCType.Meta.copy(fontWeight = FontWeight.SemiBold), color = RC.TextPrimary, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ScriptChoice("yaar ye dekho", "Roman letters", !native, Modifier.weight(1f)) { native = false }
                            ScriptChoice(if (speak == 1) "یار یہ دیکھو" else "यार ये देखो", if (speak == 1) "Urdu script" else "Devanagari", native, Modifier.weight(1f)) { native = true }
                        }
                    }
                }
                Step.Time -> SheetStep(R.drawable.man_c, "How long does one reel take you to edit?", "A rough guess is fine.") {
                    timeOpts.forEachIndexed { i, o -> OptionRow(o, time == i, multi = false) { time = i; autoNext() } }
                }
                Step.Goal -> SheetStep(R.drawable.man_b, "What do you want from your reels?", "Pick all that apply.") {
                    goalOpts.forEachIndexed { i, o ->
                        OptionRow(o, i in goals, multi = true) { goals = if (i in goals) goals - i else goals + i }
                    }
                }
                Step.Building -> BuildingStep(
                    items = listOf(
                        captionWords(speak, native),
                        "Style picked for " + (makeOpts.getOrNull(make)?.label?.lowercase() ?: "your videos"),
                        "Silence cuts and auto zoom on",
                        "Pop-ups and B-roll ideas on",
                    ),
                ) {
                    applyAnswers()
                    go(1)
                }
                Step.Result -> ResultStep(
                    rows = listOfNotNull(
                        "Captions" to captionWords(speak, native),
                        "Style" to (com.reelcap.app.data.Templates.byId(templateId())?.name ?: "Bold Pop"),
                        "Silences" to "Cut for you",
                        "Pop-ups" to "On",
                        if (ai.on) "AI chat" to "With Pro + AI" else null,
                    ),
                    vm = vm,
                )
            }
        }

        // A thin progress line right under the clock, like a story, with the back button below it.
        if (step == Step.Welcome) {
            Box(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp), contentAlignment = Alignment.Center) { Wordmark(size = 22.sp, color = Color.White) }
        } else {
            val p by animateFloatAsState(stepIdx / steps.lastIndex.toFloat(), tween(450, easing = FastOutSlowInEasing), label = "progress")
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp)) {
                VSpacer(8.dp)
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RCShapes.Pill).background(Color.White.copy(alpha = 0.38f))) {
                    Box(Modifier.fillMaxWidth(p).height(4.dp).clip(RCShapes.Pill).background(RC.Accent))
                }
                VSpacer(12.dp)
                if (step != Step.Building && step != Step.Result) Box(
                    Modifier.size(42.dp).pressScale(scaleTo = 0.9f) { go(-1) }.clip(CircleShape).background(Color.Black.copy(alpha = 0.38f)),
                    contentAlignment = Alignment.Center,
                ) { LIcon(Lucide.ChevronLeft, "Back", tint = Color.White, size = 21.dp) }
            }
        }

        if (step != Step.Building) {
            val accent = step == Step.Result || step == Step.Welcome
            val fg = when { accent -> Color.White; shown -> Color(0xFF111114); !canContinue -> RC.TextTertiary; else -> RC.OnInk }
            val bg by animateColorAsState(
                when { accent -> RC.Accent; shown -> Color.White; !canContinue -> RC.SurfaceRaised; else -> RC.TextPrimary }, label = "cta",
            )
            Box(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp).fillMaxWidth().height(58.dp)
                    .pressScale(enabled = canContinue, scaleTo = 0.98f) { if (step == Step.Result) finish() else go(1) }
                    .clip(SmoothCorners(19.dp)).background(bg),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    when (step) { Step.Welcome -> "Get started"; Step.Result -> "Make my first reel"; else -> "Continue" },
                    style = RCType.Button.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold), color = fg,
                )
            }
        }
    }
}

/** Pages that are one big picture; the rest is a sheet over a smaller one. */
private val PhotoPages = setOf(Step.Welcome, Step.Captions, Step.Spark, Step.Cuts, Step.Graphics, Step.BRoll, Step.Editor)

private fun captionWords(speak: Int, native: Boolean) = when (speak) {
    0 -> "English captions"
    1 -> if (native) "Urdu script" else "Roman Urdu"
    2 -> if (native) "Hindi in Devanagari" else "Hinglish"
    else -> "Language found for you"
}

private fun isMetered(context: Context): Boolean =
    runCatching { (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered }.getOrDefault(true)

// ─────────────────────────────── Layouts ───────────────────────────────

/** A person looking out over a sheet that holds the question or the answer. */
@Composable
private fun SheetStep(photo: Int, title: String, sub: String?, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Night)) {
        // Shorter phones give the questions more of the screen.
        val top = (maxHeight * 0.31f).coerceIn(160.dp, 320.dp)
        val head = maxWidth * (1700f / 900f) * headAt(photo)
        // The hair starts under the progress line, so nothing is drawn across a face.
        val clear = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 24.dp
        Box(Modifier.fillMaxWidth().height(top + 30.dp).clipToBounds()) {
            Photo(photo, Modifier.graphicsLayer { translationY = (clear - head).toPx().coerceAtMost(0f) })
            Box(Modifier.fillMaxWidth().height(110.dp).background(Brush.verticalGradient(listOf(Night.copy(alpha = 0.5f), Color.Transparent))))
        }
        Column(
            Modifier.padding(top = top).fillMaxSize().clip(RCShapes.Sheet).background(RC.Bg)
                .navigationBarsPadding().padding(bottom = 84.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        ) {
            VSpacer(24.dp)
            AppearText(title, RCType.OnboardTitle.copy(fontSize = 29.sp, fontWeight = FontWeight.Bold, lineHeight = 33.sp), 0)
            if (sub != null) {
                VSpacer(5.dp)
                AppearText(sub, RCType.OnboardBody.copy(fontSize = 16.sp), 1)
            }
            VSpacer(18.dp)
            content()
            VSpacer(10.dp)
        }
    }
}

@Composable
private fun OptionTile(o: Opt, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val line by animateColorAsState(if (selected) RC.Accent else RC.Border, tween(160), label = "tileLine")
    val shape = SmoothCorners(20.dp)
    Column(
        modifier.height(104.dp).semantics { this.selected = selected }.pressScale(scaleTo = 0.97f, onClick = onClick)
            .clip(shape).background(RC.Card).border(if (selected) 2.dp else 1.dp, line, shape).padding(14.dp),
    ) {
        if (o.icon != null) LIcon(o.icon, null, tint = if (selected) RC.Accent else RC.TextPrimary, size = 23.dp, strokeWidth = 1.9f)
        Box(Modifier.weight(1f))
        Text(o.label, style = RCType.BodyRow.copy(fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 19.sp), maxLines = 2)
    }
}

@Composable
private fun OptionRow(o: Opt, selected: Boolean, multi: Boolean, onClick: () -> Unit) {
    val line by animateColorAsState(if (selected) RC.Accent else RC.Border, tween(160), label = "optLine")
    val shape = SmoothCorners(19.dp)
    Row(
        Modifier.padding(bottom = 10.dp).fillMaxWidth()
            .pressScale(scaleTo = 0.98f, onClick = onClick)
            .clip(shape).background(RC.Card).border(if (selected) 2.dp else 1.dp, line, shape)
            .padding(horizontal = 16.dp, vertical = if (o.sub != null) 11.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (o.icon != null) {
            LIcon(o.icon, null, tint = if (selected) RC.Accent else RC.TextPrimary, size = 21.dp, strokeWidth = 1.9f)
            Box(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(o.label, style = RCType.BodyRow.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
            if (o.sub != null) Text(o.sub, style = RCType.Meta.copy(fontSize = 12.sp))
        }
        val shapeBox = if (multi) RoundedCornerShape(7.dp) else CircleShape
        Box(
            Modifier.size(22.dp).clip(shapeBox).background(if (selected) RC.Accent else Color.Transparent)
                .border(if (selected) 0.dp else 1.5.dp, RC.SwitchOff, shapeBox),
            contentAlignment = Alignment.Center,
        ) { if (selected) LIcon(Lucide.Check, null, tint = Color.White, size = 13.dp, strokeWidth = 3f) }
    }
}

@Composable
private fun ScriptChoice(sample: String, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = SmoothCorners(16.dp)
    Column(
        modifier.pressScale(scaleTo = 0.97f, onClick = onClick).clip(shape).background(if (selected) RC.TextPrimary else RC.Surface).padding(14.dp),
    ) {
        Text(sample, style = RCType.BodyRow.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = if (selected) RC.OnInk else RC.TextPrimary, maxLines = 1)
        Text(label, style = RCType.Meta.copy(fontSize = 12.sp), color = if (selected) RC.OnInk.copy(alpha = 0.75f) else RC.TextSecondary)
    }
}

// ─────────────────────────────── Building + result ───────────────────────────────

@Composable
private fun BuildingStep(items: List<String>, onDone: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(3400, easing = LinearEasing))
        delay(300)
        onDone()
    }
    val percent by remember { derivedStateOf { (progress.value * 100).roundToInt() } }
    SheetStep(R.drawable.man_e, "Setting up Edio for you", null) {
        Box(Modifier.align(Alignment.CenterHorizontally).size(132.dp), contentAlignment = Alignment.Center) {
            RingProgress({ progress.value }, Modifier.fillMaxSize())
            Text("$percent%", style = RCType.ScreenTitle.copy(fontSize = 30.sp, fontWeight = FontWeight.Bold))
        }
        VSpacer(22.dp)
        items.forEachIndexed { i, label ->
            val done = percent >= 100f * (i + 1f) / (items.size + 0.6f)
            val a by animateFloatAsState(if (done) 1f else 0f, spring(0.6f, Spring.StiffnessMediumLow), label = "tick")
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(24.dp).clip(CircleShape).background(if (done) RC.Success else RC.Card).border(if (done) 0.dp else 1.5.dp, if (done) Color.Transparent else RC.SwitchOff, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { LIcon(Lucide.Check, null, tint = Color.White, size = 14.dp, strokeWidth = 3f, modifier = Modifier.graphicsLayer { scaleX = a; scaleY = a }) }
                Box(Modifier.width(13.dp))
                Text(label, style = RCType.BodyRow.copy(fontSize = 16.sp), color = if (done) RC.TextPrimary else RC.TextTertiary)
            }
        }
    }
}

@Composable
private fun ResultStep(rows: List<Pair<String, String>>, vm: OnboardingViewModel) {
    val card by vm.modelCard.collectAsStateWithLifecycle()
    SheetStep(R.drawable.man_a, "Edio is set up for you", "You can change any of this in the app.") {
        rows.forEachIndexed { i, (name, value) ->
            val a = remember { Animatable(0f) }
            LaunchedEffect(Unit) { delay(220L + i * 90L); a.animateTo(1f, tween(360, easing = FastOutSlowInEasing)) }
            Column(Modifier.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 24f }) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(RC.Divider))
                Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, style = RCType.BodyRow.copy(fontSize = 16.sp), color = RC.TextSecondary, modifier = Modifier.weight(1f))
                    Text(value, style = RCType.BodyRow.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold), color = RC.TextPrimary)
                }
            }
        }
        VSpacer(12.dp)
        Column(Modifier.fillMaxWidth().clip(SmoothCorners(19.dp)).background(RC.Surface).padding(16.dp)) {
            when (val s = card.state) {
                is ModelState.Ready -> Text("Captions are ready on this phone", style = RCType.Meta.copy(fontWeight = FontWeight.SemiBold), color = RC.Success)
                is ModelState.Downloading -> {
                    Text("Getting captions ready, ${(s.progress * 100).toInt()}%", style = RCType.Meta.copy(fontWeight = FontWeight.SemiBold), color = RC.TextPrimary)
                    VSpacer(8.dp)
                    RCProgressBar(s.progress)
                }
                else -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("One-time setup (${card.model.sizeLabel})", style = RCType.Meta.copy(fontWeight = FontWeight.SemiBold), color = RC.TextPrimary)
                        Text("Best on Wi-Fi. Runs in the background.", style = RCType.Meta.copy(fontSize = 13.sp))
                    }
                    Text(
                        if (s is ModelState.Failed) "Retry" else "Start",
                        style = RCType.Button.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                        color = RC.Accent,
                        modifier = Modifier.pressScale(onClick = vm::download).padding(8.dp),
                    )
                }
            }
        }
    }
}
