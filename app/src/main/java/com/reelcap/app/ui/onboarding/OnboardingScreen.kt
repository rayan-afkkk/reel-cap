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
    Page("Captions that pop", "Import any talking video. ReelCap writes animated captions for you, word by word, in seconds."),
    Page("Auto edits like a pro", "Dead air gets cut, smart zooms land on your key words, and B-roll drops in with one tap."),
    Page("Your style, one tap", "Pick from viral caption templates, then change fonts, colors and position. Works in English, Urdu and Hinglish."),
    Page("Ready to post", "Export in up to 4K and share straight to Instagram or TikTok."),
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
        GlowBackground(pagePosition = { pager.currentPage + pager.currentPageOffsetFraction })

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f))
                if (!last) {
                    Box(Modifier.size(width = 72.dp, height = 44.dp).pressScale(onClick = onFinish), contentAlignment = Alignment.Center) {
                        Text("Skip", style = RCType.Button, color = RC.TextSecondary)
                    }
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
                    Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 22.dp).padding(top = 4.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
                        when (page) {
                            0 -> CaptionsHero(visible)
                            1 -> AutoEditHero(visible)
                            2 -> StyleHero(visible, vm.renderer)
                            else -> ExportHero(visible)
                        }
                    }
                    PageText(page, visible, Modifier) {
                        if (page == pages.lastIndex && !replay) ModelCard(vm)
                    }
                }
            }
            Column(Modifier.padding(horizontal = 22.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Indicator(count = pages.size, current = pager.currentPage)
                VSpacer(18.dp)
                AnimatedContent(last, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) }, label = "cta") { isLast ->
                    PrimaryButton(
                        text = if (isLast) (if (replay) "Done" else "Get started") else "Next",
                        onClick = {
                            if (isLast) onFinish() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1, animationSpec = spring(0.85f, Spring.StiffnessLow)) }
                        },
                    )
                }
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
