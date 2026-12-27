package com.reelcap.app.ui.paywall

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.BuildConfig
import com.reelcap.app.ui.theme.SmoothCorners
import com.reelcap.app.R
import com.reelcap.app.data.Plan
import com.reelcap.app.data.PlanOffer
import com.reelcap.app.data.PurchaseEvent
import com.reelcap.app.ui.components.ButtonKind
import com.reelcap.app.ui.components.DarkBehindBars
import com.reelcap.app.ui.components.ErrorSheet
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.Shimmer
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.components.rememberHaptic
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.settings.LegalDoc
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.ui.update.liveText
import com.reelcap.app.update.Live
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How far the headline climbs over the bottom of the picture. */
private val HeroOverlap = 58.dp
private val PlanHeight = 66.dp
private val PlanGap = 9.dp

/**
 * The plans: the AI plan and Pro by the year or month. Shown once after onboarding, when the free
 * videos for the week run out ([reason] says so), and from Settings. Always closable: the free
 * plan keeps working. The first view holds every plan; what each one includes is below, and the
 * button stays at the bottom.
 */
@Composable
fun PaywallScreen(onClose: () -> Unit, reason: String? = null, closeAfterMs: Long = 0) {
    val vm: PaywallViewModel = hiltViewModel()
    val loaded by vm.products.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val event by vm.events.collectAsStateWithLifecycle()
    val restoring by vm.restoring.collectAsStateWithLifecycle()
    val restoreMessage by vm.restoreMessage.collectAsStateWithLifecycle()
    val isPro by vm.isPro.collectAsStateWithLifecycle()
    val hasAi by vm.hasAi.collectAsStateWithLifecycle()
    val live by Live.config.collectAsStateWithLifecycle()
    val activity = LocalContext.current as? Activity
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    // After onboarding the paywall gets a short look first: the close button fills in, then appears.
    val closeWait = remember { Animatable(if (closeAfterMs > 0) 0f else 1f) }
    LaunchedEffect(Unit) { if (closeAfterMs > 0) closeWait.animateTo(1f, tween(closeAfterMs.toInt(), easing = LinearEasing)) }
    val canClose by remember { derivedStateOf { closeWait.value >= 1f } }
    BackHandler { if (canClose) onClose() }
    // On Pro already: they came for the AI plan, the only one left to get. Everyone else is done once a plan is theirs.
    val upgrading = rememberSaveable { vm.isPro.value }
    LaunchedEffect(isPro, hasAi) { if (if (upgrading) hasAi else isPro) onClose() }
    LaunchedEffect(Unit) { vm.consumeEvent() } // nothing left over from an earlier try, such as in the chat
    LaunchedEffect(Unit) { com.reelcap.app.analytics.Analytics.event("paywall_view", if (reason != null) "limit" else "upgrade") }

    var legal by remember { mutableStateOf<LegalDoc?>(null) }

    // The AI plan leads. Over the air: which plans show and in what order, which is picked first, and its badge.
    val offers = live.ui.paywall.arrange(loaded.offers.sortedBy { if (it.plan == Plan.AI) -1 else it.plan.ordinal }) { it.plan.name }
        .filter { !upgrading || it.plan == Plan.AI }
    val aiSold = offers.any { it.plan == Plan.AI }
    val livePlan = live.ui.paywall.highlight?.let { h -> Plan.entries.firstOrNull { it.name.equals(h.trim(), true) } }
    val badgePlan = livePlan ?: if (aiSold) Plan.AI else Plan.YEARLY
    val badge = live.ui.paywall.badge?.trim()?.take(18) ?: when (badgePlan) { Plan.AI -> "Most popular"; Plan.YEARLY -> "Best value"; Plan.MONTHLY -> "" }
    LaunchedEffect(livePlan) { if (livePlan != null) vm.select(livePlan) }
    // The picked plan may not be on sale in this country, or not at all yet: pick one that is.
    LaunchedEffect(offers.map { it.plan }, selected) {
        if (offers.isNotEmpty() && offers.none { it.plan == selected }) vm.select(offers.first().plan)
    }
    val offer = offers.firstOrNull { it.plan == selected }

    val scroll = rememberScrollState()
    var dockPx by remember { mutableIntStateOf(0) }
    var detailsY by remember { mutableIntStateOf(0) }

    BoxWithConstraints(Modifier.fillMaxSize().background(RC.Bg)) {
        // The picture takes the room the plans leave, so every plan is on the first view on any phone.
        val dock = if (dockPx == 0) 136.dp else with(density) { dockPx.toDp() }
        val body = 74.dp + (if (reason != null) 20.dp else 0.dp) + (PlanHeight + PlanGap) * 3 + 38.dp
        val hero = (maxHeight - dock - body + HeroOverlap).coerceIn(190.dp, 440.dp)
        val pastHero by remember(hero) { derivedStateOf { scroll.value > with(density) { (hero - 130.dp).toPx() } } }
        DarkBehindBars(status = !pastHero && legal == null)

        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Box(Modifier.fillMaxWidth()) {
                Hero(live.ui.paywall.safeImage, hero)
                Column(Modifier.fillMaxWidth().padding(top = hero - HeroOverlap).padding(horizontal = 20.dp)) {
                    Text(
                        if (upgrading) liveText("paywall.upgrade.headline", "Add ${live.ai.safeName} to your plan") else liveText("paywall.headline", "Reels without a limit"),
                        style = RCType.ScreenTitle.copy(fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.035).em, lineHeight = 33.sp),
                        color = RC.TextPrimary,
                    )
                    VSpacer(4.dp)
                    Text(
                        when {
                            upgrading -> liveText("paywall.upgrade.subline", "The time left on Pro counts towards it.")
                            else -> reason ?: liveText("paywall.subline", "The free plan makes ${live.free.perWeek} a week.")
                        },
                        style = RCType.Body.copy(fontSize = 15.sp, lineHeight = 20.sp),
                        color = RC.TextSecondary,
                    )
                    VSpacer(16.dp)
                    when {
                        loaded.loading -> repeat(3) {
                            Shimmer(Modifier.fillMaxWidth().height(PlanHeight), SmoothCorners(16.dp))
                            VSpacer(PlanGap)
                        }
                        offers.isEmpty() -> Unavailable(loaded.error, vm::retry)
                        else -> offers.forEach { o ->
                            PlanCard(o, o.plan == selected, badge.takeIf { o.plan == badgePlan && it.isNotEmpty() }) { vm.select(o.plan) }
                            VSpacer(PlanGap)
                        }
                    }
                    Row(
                        Modifier.align(Alignment.CenterHorizontally)
                            .pressScale { scope.launch { scroll.animateScrollTo((detailsY - with(density) { 92.dp.toPx() }.toInt()).coerceAtLeast(0), tween(520)) } }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("See what you get", style = RCType.Meta.copy(fontSize = 14.sp), color = RC.TextSecondary)
                        Box(Modifier.width(5.dp))
                        LIcon(Lucide.ChevronDown, null, tint = RC.TextSecondary, size = 16.dp)
                    }
                }
            }
            VSpacer(24.dp)
            Column(Modifier.fillMaxWidth().onGloballyPositioned { detailsY = it.positionInParent().y.toInt() }.padding(horizontal = 20.dp)) {
                if (aiSold) {
                    Section("Pro + AI", "Everything in Pro, and ${live.ai.safeName} edits for you.") {
                        ChatSample()
                        VSpacer(8.dp)
                        Ticks(live.ui.paywall.ai, AiLines)
                    }
                }
                if (!upgrading) Section("Pro", "For when ${live.free.perWeek} videos a week isn't enough.") { Ticks(live.ui.paywall.pro, ProLines) }
                Section("Side by side", null) { Compare(live.free.perWeek, live.ai.videos, aiSold) }
                Section("Good to know", null) {
                    Ticks(null, listOf("Google Play handles the payment", "Cancel anytime and keep your plan until it ends", "Your projects stay on your phone"))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    FootLink(if (restoring) "Restoring…" else "Restore") { if (!restoring) vm.restore() }
                    FootLink("Terms") { legal = LegalDoc.Terms }
                    FootLink("Privacy") { legal = LegalDoc.Privacy }
                }
                if (BuildConfig.TEST_TOOLS) {
                    Text(
                        if (offers.any { it.details == null }) "Unlock Pro (test build, sample prices)" else "Unlock Pro (test build only)",
                        style = RCType.Meta, color = RC.TextTertiary, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().pressScale(onClick = vm::debugUnlock).padding(10.dp),
                    )
                }
                VSpacer(16.dp + dock)
            }
        }

        CloseBar(pastHero, canClose, closeAfterMs > 0, { closeWait.value }, onClose)

        // The button and the price it charges never scroll away.
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { dockPx = it.height }.background(RC.Bg),
        ) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(RC.Divider))
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 8.dp)) {
                val enabled = offer != null
                Box(
                    Modifier.fillMaxWidth().graphicsLayer { alpha = if (enabled) 1f else 0.4f }
                        .pressScale(scaleTo = 0.98f, enabled = enabled) { activity?.let(vm::purchase) }
                        .height(54.dp).clip(SmoothCorners(16.dp)).background(RC.Accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        liveText("paywall.button", "").ifEmpty { ctaLabel(offer) },
                        style = RCType.Button.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1,
                    )
                }
                VSpacer(8.dp)
                Text(
                    when {
                        offer == null -> "Cancel anytime in Google Play."
                        // Play's subscription rules: say the price after the trial and that it renews by itself.
                        offer.trialLabel != null -> "Then ${offer.price} ${offer.periodLabel}, renews automatically. Cancel anytime in Google Play."
                        else -> "${offer.price} ${offer.periodLabel}, renews automatically. Cancel anytime in Google Play."
                    },
                    style = RCType.Meta.copy(fontSize = 12.sp, lineHeight = 17.sp), color = RC.TextSecondary,
                    textAlign = TextAlign.Center, minLines = 2, modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        legal?.let { doc ->
            BackHandler { legal = null }
            com.reelcap.app.ui.settings.LegalScreen(doc, onBack = { legal = null })
        }
    }

    when (val e = event) {
        is PurchaseEvent.Error -> ErrorSheet("Purchase not completed", e.message, onDismiss = vm::consumeEvent)
        PurchaseEvent.Success, PurchaseEvent.Cancelled, null -> Unit
    }
    restoreMessage?.let { ErrorSheet("Nothing to restore", it, onDismiss = vm::clearRestoreMessage, icon = Lucide.RotateCcw) }
}

/** A finished reel, fading into the page. A picture sent over the air takes its place. */
@Composable
private fun Hero(liveImage: String?, height: Dp) {
    Box(Modifier.fillMaxWidth().height(height).background(RC.VideoBg)) {
        if (liveImage != null) {
            coil.compose.AsyncImage(liveImage, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            coil.compose.AsyncImage(R.drawable.man_a, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = BiasAlignment(0f, -0.52f))
        }
        val bg = RC.Bg
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.4f), 0.26f to Color.Transparent))
            drawRect(Brush.verticalGradient(0.5f to bg.copy(alpha = 0f), 0.94f to bg))
        }
        if (liveImage == null) {
            // The caption keeps talking: the lit word moves on, like in a real reel.
            var lit by remember { mutableIntStateOf(1) }
            LaunchedEffect(Unit) { while (true) { delay(900); lit = 1 - lit } }
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = HeroOverlap + 22.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("stop", "scrolling").forEachIndexed { i, w ->
                    val c by animateColorAsState(if (i == lit) Color(0xFFFFD23D) else Color.White, tween(140), label = "word")
                    Text(
                        w,
                        style = RCType.ScreenTitle.copy(
                            fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.03).em,
                            shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 4f), 16f),
                        ),
                        color = c,
                    )
                }
            }
        }
    }
}

/** The close button, on the picture at first and on a solid strip once the page scrolls under it. */
@Composable
private fun CloseBar(solid: Boolean, canClose: Boolean, waited: Boolean, progress: () -> Float, onClose: () -> Unit) {
    val strip by animateColorAsState(if (solid) RC.Bg else RC.Bg.copy(alpha = 0f), tween(180), label = "strip")
    Box(Modifier.fillMaxWidth().background(strip).statusBarsPadding().padding(horizontal = 14.dp, vertical = 6.dp)) {
        Box(
            Modifier.size(44.dp).pressScale(scaleTo = 0.9f, enabled = canClose, onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(if (solid) RC.Surface else Color.Black.copy(alpha = 0.4f)), contentAlignment = Alignment.Center) {
                val tint = if (solid) RC.TextPrimary else Color.White
                if (canClose) {
                    val shown = remember { Animatable(if (waited) 0f else 1f) }
                    LaunchedEffect(Unit) { shown.animateTo(1f, tween(280)) }
                    Box(Modifier.graphicsLayer { alpha = shown.value; scaleX = 0.7f + 0.3f * shown.value; scaleY = scaleX }) {
                        LIcon(Lucide.X, "Close", tint = tint, size = 18.dp, strokeWidth = 2.2f)
                    }
                } else {
                    // A thin ring fills while the close button is on its way.
                    Canvas(Modifier.size(20.dp)) {
                        val stroke = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
                        drawArc(tint.copy(alpha = 0.3f), 0f, 360f, false, style = stroke)
                        drawArc(tint, -90f, 360f * progress(), false, style = stroke)
                    }
                }
            }
        }
    }
}

private fun planName(plan: Plan) = when (plan) { Plan.YEARLY -> "Pro yearly"; Plan.MONTHLY -> "Pro monthly"; Plan.AI -> "Pro + AI" }

private fun ctaLabel(offer: PlanOffer?): String = when {
    offer == null -> "Get Pro"
    offer.trialLabel != null -> "Start ${offer.trialLabel}"
    else -> "Get ${planName(offer.plan)}"
}

/** One plan. Every card has the same two lines on the left and the same two on the right. */
@Composable
private fun PlanCard(offer: PlanOffer, selected: Boolean, badge: String?, onClick: () -> Unit) {
    val haptic = rememberHaptic()
    val shape = SmoothCorners(16.dp)
    val line by animateColorAsState(if (selected) RC.Accent else RC.Border, tween(160), label = "line")
    val ring by animateColorAsState(if (selected) RC.Accent else RC.TextTertiary, tween(160), label = "ring")
    val note = offer.trialLabel ?: when (offer.plan) {
        Plan.AI -> "Edit by chatting"
        Plan.YEARLY -> offer.monthlyEquivalent ?: "Billed yearly"
        Plan.MONTHLY -> "Billed monthly"
    }
    Row(
        Modifier.fillMaxWidth().height(PlanHeight)
            .pressScale(scaleTo = 0.985f, role = Role.RadioButton) { haptic.tick(); onClick() }.clip(shape).background(RC.Bg)
            .border(if (selected) 2.dp else 1.dp, line, shape)
            .semantics { this.selected = selected }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.dp).border(if (selected) 6.dp else 1.5.dp, ring, CircleShape))
        Box(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(planName(offer.plan), style = RCType.BodyRow.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 21.sp), color = RC.TextPrimary, maxLines = 1)
                if (badge != null) {
                    Text(
                        badge,
                        style = RCType.Meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 15.sp), color = Color.White, maxLines = 1,
                        modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(6.dp)).background(RC.Accent).padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
            Text(note, style = RCType.Meta.copy(fontSize = 13.sp, lineHeight = 18.sp), color = RC.TextSecondary, maxLines = 1)
        }
        Box(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(offer.price, style = RCType.BodyRow.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 21.sp), color = RC.TextPrimary, maxLines = 1)
            Text(if (offer.plan == Plan.YEARLY) "a year" else "a month", style = RCType.Meta.copy(fontSize = 13.sp, lineHeight = 18.sp), color = RC.TextSecondary, maxLines = 1)
        }
    }
}

@Composable
private fun Unavailable(error: String?, onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth().border(1.dp, RC.Border, SmoothCorners(16.dp)).padding(18.dp)) {
        Text("Plans unavailable", style = RCType.BodyRow.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold), color = RC.TextPrimary)
        VSpacer(4.dp)
        Text(error ?: "Plans could not be loaded.", style = RCType.Body, color = RC.TextSecondary)
        VSpacer(14.dp)
        PrimaryButton("Try again", onRetry, kind = ButtonKind.Surface, icon = Lucide.RefreshCw)
    }
    VSpacer(PlanGap)
}

@Composable
private fun Section(title: String, sub: String?, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().height(1.dp).background(RC.Divider))
    VSpacer(24.dp)
    Text(title, style = RCType.CardTitle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.025).em, lineHeight = 26.sp), color = RC.TextPrimary)
    if (sub != null) {
        VSpacer(3.dp)
        Text(sub, style = RCType.Body.copy(fontSize = 14.5.sp, lineHeight = 20.sp), color = RC.TextSecondary)
    }
    VSpacer(12.dp)
    content()
    VSpacer(24.dp)
}

/** Built-in "what you get" lines; ota/live.json ui.paywall.pro / .ai replace them. */
private val ProLines = listOf(
    "No limit on new videos",
    "Every caption style, look and effect",
    "Split, trim, speed and add clips",
    "Export up to 4K, never a watermark",
)
private val AiLines = listOf(
    "Edit by typing what you want",
    "{videos} videos a month, {prompts} requests each",
    "{scenes} brand new scenes a month, drawn by AI",
    "Titles, cuts, pop-ups and colours",
)

@Composable
private fun Ticks(live: List<String>?, builtIn: List<String>) {
    val cfg = Live.current
    val lines = (live?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() } ?: builtIn).take(6).map { l ->
        l.replace("{free}", cfg.free.perWeek.toString()).replace("{videos}", cfg.ai.videos.toString())
            .replace("{prompts}", cfg.ai.prompts.toString()).replace("{scenes}", cfg.ai.scenes.toString()).replace("{name}", cfg.ai.safeName).take(60)
    }
    lines.forEach { line ->
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            LIcon(Lucide.Check, null, tint = RC.Accent, size = 18.dp, strokeWidth = 2.8f, modifier = Modifier.padding(top = 1.dp))
            Box(Modifier.width(11.dp))
            Text(line, style = RCType.Body.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium), color = RC.TextPrimary)
        }
    }
}

/** What asking for an edit looks like. */
@Composable
private fun ChatSample() {
    Column(Modifier.fillMaxWidth().clip(SmoothCorners(18.dp)).background(RC.Surface).padding(14.dp)) {
        val style = RCType.Body.copy(fontSize = 14.5.sp, lineHeight = 20.sp)
        Text(
            "Make the captions bigger and add a hook", style = style.copy(fontWeight = FontWeight.Medium), color = RC.OnInk,
            modifier = Modifier.align(Alignment.End).widthIn(max = 250.dp)
                .clip(SmoothCorners(15.dp, 15.dp, 4.dp, 15.dp)).background(RC.TextPrimary).padding(horizontal = 13.dp, vertical = 9.dp),
        )
        VSpacer(12.dp)
        Text("Done. Bigger captions, and your video now opens with a hook.", style = style.copy(fontWeight = FontWeight.SemiBold), color = RC.TextPrimary)
    }
}

@Composable
private fun Compare(freePerWeek: Int, aiVideos: Int, ai: Boolean) {
    val yes = "yes"
    val no = "No"
    val rows = listOfNotNull(
        listOf("", "Free", "Pro", "Pro + AI"),
        listOf("New videos", "$freePerWeek a week", "No limit", "No limit"),
        listOf("Full editor", yes, yes, yes),
        listOf("No watermark", yes, yes, yes),
        if (ai) listOf("Edit by typing", no, no, "$aiVideos a month") else null,
    )
    rows.forEachIndexed { r, cells ->
        if (r > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(RC.Divider))
        Row(Modifier.fillMaxWidth().height(if (r == 0) 32.dp else 44.dp), verticalAlignment = Alignment.CenterVertically) {
            cells.take(if (ai) 4 else 3).forEachIndexed { c, cell ->
                Box(Modifier.weight(if (c == 0) 1.3f else if (c == 3) 1f else 0.85f), contentAlignment = if (c == 0) Alignment.CenterStart else Alignment.Center) {
                    if (cell == yes) LIcon(Lucide.Check, "Yes", tint = RC.TextPrimary, size = 17.dp, strokeWidth = 2.8f)
                    else Text(
                        cell,
                        style = RCType.Meta.copy(fontSize = 13.sp, fontWeight = if (r == 0) FontWeight.SemiBold else FontWeight.Medium),
                        color = if (cell == no) RC.TextSecondary else RC.TextPrimary, maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun FootLink(label: String, onClick: () -> Unit) {
    Text(label, style = RCType.Meta.copy(fontSize = 13.5.sp), color = RC.TextSecondary, modifier = Modifier.pressScale(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp))
}
