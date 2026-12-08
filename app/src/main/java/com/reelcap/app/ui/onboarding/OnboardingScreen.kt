package com.reelcap.app.ui.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.reelcap.app.ui.components.glass
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.ui.components.PillSegmented
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.RCProgressBar
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.components.rememberHaptic
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.util.Format
import com.reelcap.app.whisper.ModelState
import com.reelcap.app.whisper.WhisperModel
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue
import kotlin.math.sin

private data class Page(val title: String, val body: String)

private val pages = listOf(
    Page("Captions on every word", "Your words appear as you say them, in English, Roman Urdu or Urdu script. Pick a style and it\u2019s done."),
    Page("Pauses cut, zooms added", "Dead air and \u201cumm\u201ds are trimmed for you, and the camera punches in when you hit a key word."),
    Page("Numbers turn into graphics", "Say a price, a count or a step and a clean chart or counter pops up on screen. Edit any of them in a tap."),
    Page("Your clips, placed for you", "Pick photos and clips from your gallery. They drop in muted, right where they fit."),
)

@Composable
fun OnboardingScreen(onFinish: () -> Unit, replay: Boolean = false) {
    val vm: OnboardingViewModel = hiltViewModel()
    val pager = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    val haptic = rememberHaptic()
    val last = pager.currentPage == pages.lastIndex

    LaunchedEffect(pager.settledPage) { haptic.tick() }

    Box(Modifier.fillMaxSize().background(RC.Bg)) {

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 20.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                com.reelcap.app.ui.components.Wordmark(Modifier.weight(1f), size = 20.sp)
                if (!last) {
                    Box(
                        Modifier.height(38.dp).clip(RCShapes.Pill).background(RC.Surface).pressScale(onClick = onFinish).padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("Skip", style = RCType.Button.copy(fontSize = 14.sp), color = RC.TextPrimary) }
                }
            }
            HorizontalPager(
                state = pager,
                modifier = Modifier.weight(1f),
                flingBehavior = PagerDefaults.flingBehavior(
                    state = pager,
                    snapAnimationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessLow),
                ),
                beyondViewportPageCount = 1,
            ) { page ->
                val visible = pager.settledPage == page
                val pageOffset = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue
                Column(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - pageOffset.coerceIn(0f, 1f) * 0.6f }) {
                    // Hero takes all the space the text doesn't need, so there are no dead gaps.
                    Box(
                        Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp).padding(top = 4.dp, bottom = 8.dp)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(30.dp)).background(heroBackdrop(page)),
                        contentAlignment = Alignment.Center,
                    ) {
                        when (page) {
                            0 -> {
                                Box(Modifier.fillMaxSize().padding(top = 14.dp, bottom = 70.dp), contentAlignment = Alignment.Center) { CaptionsHero(visible) }
                                FeatureChip(Lucide.Captions, "Word by word", Modifier.align(Alignment.TopStart).padding(14.dp))
                                ScriptCard(Modifier.align(Alignment.BottomCenter).padding(14.dp))
                            }
                            1 -> {
                                AutoEditHero(visible)
                                FeatureChip(Lucide.ZoomIn, "Zoom on key words", Modifier.align(Alignment.TopStart).padding(14.dp))
                            }
                            2 -> GraphicsHero(visible)
                            else -> BRollHero(visible)
                        }
                    }
                    PageText(page, visible, Modifier) {
                        if (page == pages.lastIndex && !replay) ModelCard(vm)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 10.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Indicator(count = pages.size, current = pager.currentPage) }
                Row(
                    Modifier.height(56.dp).clip(RCShapes.Pill).background(if (last) RC.Accent else RC.TextPrimary)
                        .pressScale {
                            if (last) onFinish() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1, animationSpec = spring(0.85f, Spring.StiffnessLow)) }
                        }
                        .padding(horizontal = 26.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (last) (if (replay) "Done" else "Get started") else "Continue", style = RCType.Button, color = RC.OnInk)
                    Box(Modifier.width(8.dp))
                    LIcon(Lucide.ChevronRight, null, tint = RC.OnInk, size = 18.dp, strokeWidth = 2.4f)
                }
            }
        }
    }
}

/** The three caption scripts, Roman Urdu picked. */
@Composable
private fun ScriptCard(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().glass(androidx.compose.foundation.shape.RoundedCornerShape(20.dp)).padding(10.dp)) {
        Text("Caption script", style = RCType.Meta.copy(fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), modifier = Modifier.padding(start = 2.dp, bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("English" to false, "Roman Urdu" to true, "\u0627\u0631\u062f\u0648" to false).forEach { (label, on) ->
                Box(
                    Modifier.weight(1f).height(36.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .background(if (on) RC.TextPrimary else Color.White.copy(alpha = 0.7f)),
                    contentAlignment = Alignment.Center,
                ) { Text(label, style = RCType.NavLabel.copy(fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), color = if (on) RC.OnInk else RC.TextPrimary) }
            }
        }
    }
}

@Composable
private fun PageText(page: Int, visible: Boolean, modifier: Modifier, extra: @Composable () -> Unit) {
    val anim = remember { Animatable(0f) }
    val offset = with(LocalDensity.current) { 16.dp.toPx() }
    LaunchedEffect(visible) {
        if (visible) anim.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) else anim.snapTo(0.35f)
    }
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp)
            .padding(top = 8.dp, bottom = 4.dp)
            .graphicsLayer { alpha = anim.value; translationY = (1f - anim.value) * offset },
    ) {
        Text(pages[page].title, style = RCType.OnboardTitle)
        VSpacer(10.dp)
        Text(pages[page].body, style = RCType.OnboardBody)
        if (page == pages.lastIndex) VSpacer(16.dp)
        extra()
    }
}

@Composable
private fun Indicator(count: Int, current: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val active = i == current
            val width by animateDpAsState(if (active) 24.dp else 8.dp, spring(0.7f, Spring.StiffnessMediumLow), label = "dot")
            Box(Modifier.height(8.dp).width(width).clip(RCShapes.Pill).background(if (active) RC.Accent else RC.Border))
        }
    }
}

/** Very subtle orange radial glow (alpha 0.08) that drifts with the pager. */
@Composable
private fun GlowBackground(pagePosition: () -> Float) {
    val drift = rememberInfiniteTransition(label = "glow")
    val phase by drift.animateFloat(0f, 6.283f, infiniteRepeatable(tween(9000), RepeatMode.Restart), label = "phase")
    Canvas(Modifier.fillMaxSize()) {
        val p = pagePosition() / 3f
        val center = Offset(
            size.width * (0.15f + 0.7f * p) + sin(phase) * size.width * 0.05f,
            size.height * 0.32f + sin(phase * 2) * size.height * 0.03f,
        )
        drawRect(
            Brush.radialGradient(listOf(RC.Accent.copy(alpha = 0.08f), Color.Transparent), center = center, radius = size.width * 0.85f),
        )
    }
}

@Composable
private fun ModelCard(vm: OnboardingViewModel) {
    val card by vm.modelCard.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxWidth().clip(RCShapes.Card).background(RC.Surface).border(1.dp, RC.Border, RCShapes.Card).padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(RC.AccentCircle), contentAlignment = Alignment.Center) {
                LIcon(Lucide.Cpu, null, tint = RC.Accent, size = 18.dp)
            }
            Box(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Get ReelCap ready (${card.model.sizeLabel})", style = RCType.BodyRow.copy(fontSize = 15.sp))
                Text("One-time setup. You can continue while it finishes.", style = RCType.Meta)
            }
        }
        VSpacer(14.dp)
        PillSegmented(
            options = WhisperModel.entries,
            selected = card.model,
            onSelect = vm::selectModel,
            label = { it.label },
            height = 40.dp,
        )
        VSpacer(12.dp)
        when (val s = card.state) {
            is ModelState.Ready -> Row(verticalAlignment = Alignment.CenterVertically) {
                LIcon(Lucide.CircleCheck, null, tint = RC.Success, size = 18.dp)
                Box(Modifier.width(8.dp))
                Text("All set", style = RCType.Body, color = RC.Success)
            }
            is ModelState.Downloading -> Column {
                RCProgressBar(s.progress)
                VSpacer(6.dp)
                Text("${(s.progress * 100).toInt()}% · ${Format.bytes(s.downloadedBytes)} of ${Format.bytes(s.totalBytes)}", style = RCType.Meta)
            }
            is ModelState.Failed -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.message, style = RCType.Meta, color = RC.Danger, modifier = Modifier.weight(1f))
                Text("Retry", style = RCType.Button, color = RC.AccentSoft, modifier = Modifier.pressScale(onClick = vm::download).padding(8.dp))
            }
            ModelState.NotDownloaded -> Text(
                "Continue setup in background",
                style = RCType.Button,
                color = RC.AccentSoft,
                modifier = Modifier.pressScale(onClick = vm::download).padding(vertical = 6.dp),
            )
        }
    }
}
