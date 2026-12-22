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
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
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
private enum class Step { Welcome, Make, Platforms, Captions, Speak, Cuts, Time, Graphics, BRoll, Editor, Goal, Spark, Building, Result }

private data class Opt(val icon: LucideIcon?, val label: String, val sub: String? = null)

private val makeOpts = listOf(
    Opt(Lucide.Mic, "Talking-head tips", "You talk to camera"),
    Opt(Lucide.Briefcase, "Business & money", "Sales, finance, marketing"),
    Opt(Lucide.Users, "Podcasts & interviews", "Two or more people"),
    Opt(Lucide.GraduationCap, "Teaching & how-to", "Explainers, lessons"),
    Opt(Lucide.Camera, "Vlogs & lifestyle", "Day in my life, travel"),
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
private val timeMinutes = listOf(10, 22, 45, 75, 40)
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
    fun applyAnswers() {
        val language = when (speak) { 0 -> Language.ENGLISH; 1 -> Language.URDU; 2 -> Language.HINDI; else -> Language.AUTO }
        val template = when (make) { 1 -> "hormozi"; 2 -> "podcast_clean"; 3 -> "box_slide"; 4 -> "minimal_soft"; else -> "bold_pop" }
        vm.applyAnswers(language, if (native) ScriptMode.NATIVE else ScriptMode.ROMAN, template)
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

    Box(Modifier.fillMaxSize().background(RC.Bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // Top bar: back + progress
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                val showBack = stepIdx > 0 && step != Step.Building && step != Step.Result
                Box(
                    Modifier.size(40.dp).graphicsLayer { alpha = if (showBack) 1f else 0f }.clip(CircleShape).background(RC.Surface)
                        .pressScale(enabled = showBack, scaleTo = 0.9f) { go(-1) },
                    contentAlignment = Alignment.Center,
                ) { LIcon(Lucide.ChevronLeft, "Back", size = 20.dp) }
                Box(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    if (step == Step.Welcome) Wordmark(Modifier.align(Alignment.Center), size = 18.sp)
                    else {
                        val target = stepIdx / steps.lastIndex.toFloat()
                        val p by animateFloatAsState(target, tween(450, easing = FastOutSlowInEasing), label = "progress")
                        Box(Modifier.fillMaxWidth().height(6.dp).clip(RCShapes.Pill).background(RC.Surface)) {
                            Box(Modifier.fillMaxWidth(p).height(6.dp).clip(RCShapes.Pill).background(RC.Accent))
                        }
                    }
                }
                Box(Modifier.size(40.dp))
            }

            AnimatedContent(
                targetState = step,
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    val dir = if (forward) 1 else -1
                    (slideInHorizontally(tween(380, easing = FastOutSlowInEasing)) { it / 5 * dir } + fadeIn(tween(300))) togetherWith
                        (slideOutHorizontally(tween(300)) { -it / 6 * dir } + fadeOut(tween(200)))
                },
                label = "step",
            ) { s ->
                when (s) {
                    Step.Welcome -> FeatureStep(
                        "Talk. We do\nthe editing.",
                        "Captions, cuts, zooms, graphics and B-roll, made for you in minutes.",
                    ) { WelcomeMotion() }
                    Step.Make -> Question("What kind of videos do you make?", "We'll tune Edio for your content.") {
                        makeOpts.forEachIndexed { i, o -> OptionRow(o, make == i, multi = false) { make = i; autoNext() } }
                    }
                    Step.Platforms -> Question("Where do you post?", "Pick all that apply.") {
                        platformOpts.forEachIndexed { i, o ->
                            OptionRow(o, i in platforms, multi = true) { platforms = if (i in platforms) platforms - i else platforms + i }
                        }
                    }
                    Step.Captions -> FeatureStep(
                        "Captions on every word",
                        "Each word lights up the moment you say it, in the style you pick.",
                    ) { CaptionsMotion() }
                    Step.Speak -> Question("What language do you speak in your videos?", "Your captions will match.") {
                        speakOpts.forEachIndexed { i, o -> OptionRow(o, speak == i, multi = false) { speak = i; if (i == 0 || i == 3) autoNext() } }
                        if (speak == 1 || speak == 2) {
                            VSpacer(6.dp)
                            Text("How should the captions be written?", style = RCType.Meta.copy(fontWeight = FontWeight.SemiBold), color = RC.TextPrimary, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                ScriptChoice(if (speak == 1) "yaar ye dekho" else "yaar ye dekho", "Roman letters", !native, Modifier.weight(1f)) { native = false }
                                ScriptChoice(if (speak == 1) "یار یہ دیکھو" else "यार ये देखो", if (speak == 1) "Urdu script" else "Devanagari", native, Modifier.weight(1f)) { native = true }
                            }
                        }
                    }
                    Step.Cuts -> FeatureStep(
                        "Pauses gone. Zooms in.",
                        "Dead air and “umm”s are cut, and the camera punches in on the words that matter.",
                    ) { CutsMotion() }
                    Step.Time -> Question("How long does one reel take you to edit?", "Be honest, we won't tell anyone.") {
                        timeOpts.forEachIndexed { i, o -> OptionRow(o, time == i, multi = false) { time = i; autoNext() } }
                    }
                    Step.Graphics -> FeatureStep(
                        "Say a number, get a graphic",
                        "Prices, growth and steps become charts and counters you can move, resize and restyle.",
                    ) { GraphicsMotion() }
                    Step.BRoll -> FeatureStep(
                        "B-roll, placed for you",
                        "We spot the moments that need a visual. Add your photos and clips and they drop right in, muted.",
                    ) { BRollMotion() }
                    Step.Editor -> FeatureStep(
                        "Edit it your way",
                        "Split, trim and speed up any clip. Drag the edges to make captions and pop-ups last longer.",
                    ) { EditorMotion() }
                    Step.Spark -> FeatureStep(
                        "Or just ask ${ai.safeName}",
                        "Type what you want changed and it makes the edit for you. Part of the Pro + AI plan, in beta.",
                    ) { SparkMotion(ai.safeName) }
                    Step.Goal -> Question("What do you want from your reels?", "Pick all that apply.") {
                        goalOpts.forEachIndexed { i, o ->
                            OptionRow(o, i in goals, multi = true) { goals = if (i in goals) goals - i else goals + i }
                        }
                    }
                    Step.Building -> BuildingStep(
                        items = buildList {
                            add(
                                when (speak) {
                                    1 -> if (native) "Urdu captions in Urdu script" else "Captions in Roman Urdu"
                                    2 -> if (native) "Hindi captions in Devanagari" else "Captions in Hinglish"
                                    3 -> "Auto language detection"
                                    else -> "English captions"
                                },
                            )
                            add("Style picked for " + (makeOpts.getOrNull(make)?.label?.lowercase() ?: "your videos"))
                            add("Sized for " + (platforms.minOrNull()?.let { platformOpts[it].label } ?: "Reels and Shorts"))
                            add("Silence cuts and auto zoom on")
                            add("Graphics and B-roll suggestions on")
                        },
                    ) {
                        applyAnswers()
                        go(1)
                    }
                    Step.Result -> ResultStep(
                        minutes = timeMinutes.getOrElse(time) { 40 },
                        vm = vm,
                    )
                }
            }

            if (step != Step.Building) {
                val label = when (step) {
                    Step.Welcome -> "Get started"
                    Step.Result -> "Unlock Edio"
                    else -> "Continue"
                }
                val onAccent = step == Step.Result || step == Step.Welcome
                val fg = when { !canContinue -> RC.TextTertiary; onAccent -> Color.White; else -> RC.OnInk }
                val bg by animateColorAsState(
                    when {
                        !canContinue -> RC.SurfaceRaised
                        step == Step.Result || step == Step.Welcome -> RC.Accent
                        else -> RC.TextPrimary
                    },
                    label = "cta",
                )
                Box(
                    Modifier.padding(horizontal = 18.dp, vertical = 12.dp).fillMaxWidth().height(54.dp)
                        .clip(RCShapes.Pill).background(bg)
                        .pressScale(enabled = canContinue) { if (step == Step.Result) finish() else go(1) },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, style = RCType.Button.copy(fontWeight = FontWeight.Bold), color = fg)
                        Box(Modifier.width(6.dp))
                        LIcon(Lucide.ChevronRight, null, tint = fg, size = 18.dp, strokeWidth = 2.4f)
                    }
                }
            }
        }
    }
}

private fun isMetered(context: Context): Boolean =
    runCatching { (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered }.getOrDefault(true)

// ─────────────────────────────── Layouts ───────────────────────────────

@Composable
private fun FeatureStep(title: String, body: String, motion: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp, vertical = 6.dp).clip(RoundedCornerShape(30.dp)).background(RC.Surface),
            contentAlignment = Alignment.Center,
        ) { motion() }
        Column(Modifier.padding(horizontal = 22.dp).padding(top = 14.dp, bottom = 4.dp)) {
            AppearText(title, RCType.OnboardTitle.copy(fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 33.sp), 0)
            VSpacer(8.dp)
            AppearText(body, RCType.OnboardBody, 1)
        }
    }
}

@Composable
private fun AppearText(text: String, style: androidx.compose.ui.text.TextStyle, index: Int) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(120L + index * 90L); a.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
    Text(text, style = style, modifier = Modifier.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 24f })
}

@Composable
private fun Question(title: String, sub: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        VSpacer(14.dp)
        AppearText(title, RCType.OnboardTitle.copy(fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 32.sp), 0)
        VSpacer(6.dp)
        AppearText(sub, RCType.OnboardBody.copy(fontSize = 15.sp), 1)
        VSpacer(20.dp)
        content()
        VSpacer(12.dp)
    }
}

@Composable
private fun OptionRow(o: Opt, selected: Boolean, multi: Boolean, onClick: () -> Unit) {
    val border by animateColorAsState(if (selected) RC.TextPrimary else Color.Transparent, label = "optBorder")
    val bg by animateColorAsState(if (selected) RC.Card else RC.Surface, label = "optBg")
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.padding(bottom = 10.dp).fillMaxWidth()
            .then(if (selected) Modifier.shadow(8.dp, shape, ambientColor = Color.Black.copy(alpha = 0.1f), spotColor = Color.Black.copy(alpha = 0.12f)) else Modifier)
            .clip(shape).background(bg).border(2.dp, border, shape)
            .pressScale(scaleTo = 0.98f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = if (o.sub != null) 12.dp else 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (o.icon != null) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(if (selected) RC.AccentTint else RC.Card),
                contentAlignment = Alignment.Center,
            ) { LIcon(o.icon, null, tint = if (selected) RC.Accent else RC.TextPrimary, size = 18.dp, strokeWidth = 2f) }
            Box(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(o.label, style = RCType.BodyRow.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
            if (o.sub != null) Text(o.sub, style = RCType.Meta.copy(fontSize = 12.sp))
        }
        val shapeBox = if (multi) RoundedCornerShape(7.dp) else CircleShape
        Box(
            Modifier.size(22.dp).clip(shapeBox).background(if (selected) RC.TextPrimary else Color.Transparent)
                .border(if (selected) 0.dp else 1.5.dp, RC.SwitchOff, shapeBox),
            contentAlignment = Alignment.Center,
        ) { if (selected) LIcon(Lucide.Check, null, tint = RC.OnInk, size = 13.dp, strokeWidth = 3f) }
    }
}

@Composable
private fun ScriptChoice(sample: String, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.clip(shape).background(if (selected) RC.TextPrimary else RC.Surface).pressScale(scaleTo = 0.97f, onClick = onClick).padding(14.dp),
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
        progress.animateTo(1f, tween(4200, easing = LinearEasing))
        delay(350)
        onDone()
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(0.8f))
        Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
            RingProgress(progress.value, Modifier.fillMaxSize())
            Text("${(progress.value * 100).roundToInt()}%", style = RCType.ScreenTitle.copy(fontSize = 36.sp, fontWeight = FontWeight.ExtraBold))
        }
        VSpacer(22.dp)
        Text("Setting up Edio for you", style = RCType.OnboardTitle.copy(fontSize = 24.sp, fontWeight = FontWeight.ExtraBold), textAlign = TextAlign.Center)
        VSpacer(20.dp)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(RC.Surface).padding(vertical = 6.dp)) {
            items.forEachIndexed { i, label ->
                val done = progress.value >= (i + 1f) / (items.size + 0.6f)
                val a by animateFloatAsState(if (done) 1f else 0f, spring(0.6f, Spring.StiffnessMediumLow), label = "tick")
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(24.dp).clip(CircleShape).background(if (done) RC.Success else RC.Card).border(if (done) 0.dp else 1.5.dp, RC.SwitchOff, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { LIcon(Lucide.Check, null, tint = Color.White, size = 14.dp, strokeWidth = 3f, modifier = Modifier.graphicsLayer { scaleX = a; scaleY = a }) }
                    Box(Modifier.width(12.dp))
                    Text(label, style = RCType.BodyRow.copy(fontSize = 15.sp), color = if (done) RC.TextPrimary else RC.TextTertiary)
                }
            }
        }
        Box(Modifier.weight(1f))
    }
}

@Composable
private fun ResultStep(minutes: Int, vm: OnboardingViewModel) {
    val card by vm.modelCard.collectAsStateWithLifecycle()
    // ~12 reels a month; ReelCap does roughly 80% of the work.
    val hours = (minutes * 12 * 0.8f / 60f).coerceAtLeast(1f)
    val count = remember { Animatable(0f) }
    LaunchedEffect(Unit) { count.animateTo(hours, tween(1400, easing = FastOutSlowInEasing)) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        VSpacer(10.dp)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(if (RC.dark) RC.SurfaceRaised else RC.TextPrimary).padding(22.dp),
        ) {
            Text("You're all set", style = RCType.Meta.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = Color.White.copy(alpha = 0.7f))
            VSpacer(10.dp)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    if (hours >= 10f) count.value.roundToInt().toString() else "%.1f".format(count.value),
                    style = RCType.ScreenTitle.copy(fontSize = 64.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.05).em, lineHeight = 64.sp),
                    color = Color.White,
                )
                Box(Modifier.width(8.dp))
                Text("hours", style = RCType.CardTitle.copy(fontSize = 22.sp), color = Color.White, modifier = Modifier.padding(bottom = 10.dp))
            }
            Text("saved every month on editing, based on your answers.", style = RCType.Body.copy(fontSize = 15.sp), color = Color.White.copy(alpha = 0.8f))
            VSpacer(18.dp)
            SavingBars(minutes)
        }
        VSpacer(14.dp)
        listOf(
            Lucide.Captions to "Captions that pop, word by word",
            Lucide.Scissors to "Silences cut and zooms added",
            Lucide.TrendingUp to "Charts and counters from what you say",
            Lucide.Image to "B-roll suggestions for every video",
            Lucide.Split to "Split, trim and speed any clip",
        ).forEachIndexed { i, (icon, text) ->
            val a = remember { Animatable(0f) }
            LaunchedEffect(Unit) { delay(500L + i * 110L); a.animateTo(1f, tween(380)) }
            Row(
                Modifier.padding(vertical = 5.dp).graphicsLayer { alpha = a.value; translationX = (1f - a.value) * 40f },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(RC.AccentTint), contentAlignment = Alignment.Center) {
                    LIcon(icon, null, tint = RC.Accent, size = 16.dp, strokeWidth = 2.2f)
                }
                Box(Modifier.width(12.dp))
                Text(text, style = RCType.BodyRow.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
            }
        }
        VSpacer(14.dp)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(RC.Surface).padding(14.dp)) {
            when (val s = card.state) {
                is ModelState.Ready -> Text("Edio is ready on this phone", style = RCType.Meta.copy(fontWeight = FontWeight.SemiBold), color = RC.Success)
                is ModelState.Downloading -> {
                    Text("Getting Edio ready · ${(s.progress * 100).toInt()}%", style = RCType.Meta.copy(fontWeight = FontWeight.SemiBold), color = RC.TextPrimary)
                    VSpacer(8.dp)
                    RCProgressBar(s.progress)
                }
                else -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("One-time setup (${card.model.sizeLabel})", style = RCType.Meta.copy(fontWeight = FontWeight.SemiBold), color = RC.TextPrimary)
                        Text("Best on Wi-Fi. Runs in the background.", style = RCType.Meta.copy(fontSize = 12.sp))
                    }
                    Text(
                        if (s is ModelState.Failed) "Retry" else "Start",
                        style = RCType.Button.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                        color = RC.Accent,
                        modifier = Modifier.pressScale(onClick = vm::download).padding(8.dp),
                    )
                }
            }
        }
        VSpacer(10.dp)
    }
}

/** "Before vs with Edio" bars on the result card. */
@Composable
private fun SavingBars(minutes: Int) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(300); a.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val withRc = (minutes * 0.2f).coerceAtLeast(2f)
    listOf("Editing now" to minutes.toFloat(), "With Edio" to withRc).forEachIndexed { i, (label, m) ->
        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = RCType.Meta.copy(fontSize = 12.sp), color = Color.White.copy(alpha = 0.75f), modifier = Modifier.width(92.dp))
            Box(Modifier.weight(1f).height(10.dp)) {
                Box(
                    Modifier.fillMaxWidth((m / minutes.coerceAtLeast(1)) * a.value).height(10.dp).clip(RCShapes.Pill)
                        .background(if (i == 0) Color.White.copy(alpha = 0.35f) else RC.Accent),
                )
            }
            Text("${m.roundToInt()} min", style = RCType.Meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold), color = Color.White, modifier = Modifier.padding(start = 8.dp).width(46.dp), textAlign = TextAlign.End)
        }
    }
}
