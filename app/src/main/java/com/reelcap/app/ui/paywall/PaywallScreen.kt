package com.reelcap.app.ui.paywall

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.BuildConfig
import com.reelcap.app.data.Plan
import com.reelcap.app.data.PlanOffer
import com.reelcap.app.data.PurchaseEvent
import com.reelcap.app.ui.components.ButtonKind
import com.reelcap.app.ui.components.ErrorSheet
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.Shimmer
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.components.rememberHaptic
import com.reelcap.app.ui.components.staggeredAppear
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.onboarding.VideoCaption
import com.reelcap.app.ui.settings.LegalDoc
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.ui.update.liveText

private val Ink = Color(0xFF1C0D09)

/** Colors of the "before and after" paywall, light and dark. */
private object PW {
    val bg get() = if (RC.dark) Color(0xFF141012) else Color(0xFFFFF4F0)
    val chip get() = if (RC.dark) Color(0xFF221B1C) else Color(0xFFF6EAE5)
    val sub get() = if (RC.dark) Color(0xFFB8AAA4) else Color(0xFF5C4A44)
    val ring get() = if (RC.dark) Color(0xFF6E615C) else Color(0xFFA8968F)
    val card get() = if (RC.dark) Color(0xFF2A2224) else Color.White
    val line get() = if (RC.dark) Color(0xFFF3ECE9) else Ink
    val hard get() = if (RC.dark) Color(0xFF000000) else Ink
}

/** A flat, offset shadow drawn behind a shape: the sticker look. */
private fun Modifier.hardShadow(color: Color, dx: Dp, dy: Dp, radius: Dp) = drawBehind {
    drawRoundRect(color, topLeft = Offset(dx.toPx(), dy.toPx()), size = size, cornerRadius = CornerRadius(radius.toPx()))
}

/**
 * The plans: Pro yearly or monthly, and the AI plan. Shown once after onboarding, when the free
 * videos for the week run out ([reason] says so), and from Settings. Always closable: the free
 * plan keeps working.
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
    val context = LocalContext.current
    val activity = context as? Activity

    // After onboarding the paywall gets a short look first: the close button fills in, then appears.
    val closeWait = remember { androidx.compose.animation.core.Animatable(if (closeAfterMs > 0) 0f else 1f) }
    LaunchedEffect(Unit) { if (closeAfterMs > 0) closeWait.animateTo(1f, tween(closeAfterMs.toInt(), easing = LinearEasing)) }
    val canClose = closeWait.value >= 1f
    BackHandler { if (canClose) onClose() }
    LaunchedEffect(isPro) { if (isPro) onClose() }
    LaunchedEffect(Unit) { com.reelcap.app.analytics.Analytics.event("paywall_view", if (reason != null) "limit" else "upgrade") }

    var legal by remember { mutableStateOf<LegalDoc?>(null) }
    // Over the air: which plan is picked first and carries the badge, and the badge's words.
    val liveUi by com.reelcap.app.update.Live.config.collectAsStateWithLifecycle()
    val livePlan = liveUi.ui.paywall.highlight?.let { h -> Plan.entries.firstOrNull { it.name.equals(h.trim(), true) } }
    val badgePlan = livePlan ?: Plan.YEARLY
    val badgeText = liveUi.ui.paywall.badge?.trim()?.take(18) ?: "Save most"
    LaunchedEffect(livePlan) { if (livePlan != null) vm.select(livePlan) }
    val products = loaded.copy(offers = liveUi.ui.paywall.arrange(loaded.offers) { it.plan.name })
    // The picked plan may not be on sale in this country, or not at all yet: pick one that is.
    LaunchedEffect(products.offers, selected) {
        if (products.offers.isNotEmpty() && products.offers.none { it.plan == selected }) vm.select(products.offers.first().plan)
    }

    Box(Modifier.fillMaxSize().background(PW.bg)) {
        TopGlow(Modifier.fillMaxWidth().height(560.dp))
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(PW.chip.copy(alpha = if (canClose) 1f else 0.6f))
                        .pressScale(scaleTo = 0.9f, enabled = canClose, onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    if (canClose) {
                        val shown = remember { androidx.compose.animation.core.Animatable(if (closeAfterMs > 0) 0f else 1f) }
                        LaunchedEffect(Unit) { shown.animateTo(1f, tween(280)) }
                        Box(Modifier.graphicsLayer { alpha = shown.value; scaleX = 0.7f + 0.3f * shown.value; scaleY = scaleX }) {
                            LIcon(Lucide.X, "Close", tint = RC.TextPrimary, size = 18.dp, strokeWidth = 2.4f)
                        }
                    } else {
                        // A thin ring fills while the close button is on its way.
                        val track = PW.ring.copy(alpha = 0.35f)
                        val fill = RC.Accent
                        Canvas(Modifier.size(22.dp)) {
                            val stroke = androidx.compose.ui.graphics.drawscope.Stroke(2.2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                            drawArc(track, 0f, 360f, false, style = stroke)
                            drawArc(fill, -90f, 360f * closeWait.value, false, style = stroke)
                        }
                    }
                }
                Box(Modifier.weight(1f))
                Text(
                    if (restoring) "Restoring…" else "Restore",
                    style = RCType.Button.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                    color = PW.sub,
                    modifier = Modifier.pressScale(onClick = vm::restore).padding(horizontal = 6.dp, vertical = 10.dp),
                )
            }
            VSpacer(10.dp)
            if (reason != null) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(PW.chip).padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LIcon(Lucide.Clock, null, tint = RC.Accent, size = 18.dp)
                    Box(Modifier.width(10.dp))
                    Text(reason, style = RCType.Body.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold), color = RC.TextPrimary)
                }
                VSpacer(10.dp)
            }
            // A picture sent over the air takes the place of the built-in one.
            val picture = liveUi.ui.paywall.safeImage
            if (picture == null) BeforeAfter(Modifier.fillMaxWidth().height(if (reason != null) 190.dp else 232.dp))
            else coil.compose.AsyncImage(
                model = picture, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(if (reason != null) 190.dp else 232.dp).clip(RoundedCornerShape(20.dp)).background(PW.chip),
            )
            VSpacer(14.dp)
            ProPill(Modifier.align(Alignment.CenterHorizontally))
            VSpacer(10.dp)
            // The last line of the headline in the brand colour, so the promise pops.
            val headline = liveText("paywall.headline", "Raw clip in.\nFinished reel out.")
            val accent = RC.Accent
            Text(
                androidx.compose.ui.text.buildAnnotatedString {
                    val cut = headline.lastIndexOf('\n')
                    if (cut < 0) append(headline) else {
                        append(headline.substring(0, cut + 1))
                        pushStyle(androidx.compose.ui.text.SpanStyle(color = accent))
                        append(headline.substring(cut + 1))
                        pop()
                    }
                },
                style = RCType.ScreenTitle.copy(fontSize = 31.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.035).em, lineHeight = 33.sp),
                color = RC.TextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            VSpacer(8.dp)
            Text(
                liveText("paywall.subline", "Unlimited videos with Edio Pro. The free plan makes ${com.reelcap.app.update.Live.current.free.perWeek} a week."),
                style = RCType.Body.copy(fontSize = 15.sp, lineHeight = 21.sp),
                color = PW.sub,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            )
            VSpacer(16.dp)
            WhatYouGet(if (selected == Plan.AI) liveUi.ui.paywall.ai else liveUi.ui.paywall.pro, ai = selected == Plan.AI)
            VSpacer(16.dp)
            when {
                products.loading -> repeat(3) { Shimmer(Modifier.fillMaxWidth().padding(vertical = 5.dp).height(56.dp), RoundedCornerShape(16.dp)) }
                products.offers.isEmpty() -> Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(PW.chip).padding(18.dp),
                ) {
                    Text("Plans unavailable", style = RCType.CardTitle, color = RC.TextPrimary)
                    VSpacer(4.dp)
                    Text(products.error ?: "Plans could not be loaded.", style = RCType.Body, color = PW.sub)
                    VSpacer(14.dp)
                    PrimaryButton("Try again", vm::retry, kind = ButtonKind.Surface, icon = Lucide.RefreshCw)
                }
                else -> products.offers.forEachIndexed { i, offer ->
                    PlanRow(offer, offer.plan == selected, offer.plan == badgePlan, badgeText, Modifier.staggeredAppear(i)) { vm.select(offer.plan) }
                    VSpacer(10.dp)
                }
            }
            VSpacer(8.dp)
            val selectedOffer = products.offers.firstOrNull { it.plan == selected }
            val enabled = products.offers.isNotEmpty()
            val pill = RoundedCornerShape(28.dp)
            Box(
                Modifier.fillMaxWidth().padding(end = 5.dp, bottom = 5.dp)
                    .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
                    .pressScale(scaleTo = 0.97f, enabled = enabled) { activity?.let(vm::purchase) }
                    .hardShadow(PW.hard, 4.dp, 5.dp, 28.dp)
                    .height(56.dp).clip(pill).background(RC.Accent).border(3.dp, Ink, pill),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    liveText("paywall.button", "").ifEmpty { ctaLabel(selectedOffer) },
                    style = RCType.Button.copy(fontSize = 19.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.01).em),
                    color = Color.White,
                )
            }
            VSpacer(12.dp)
            Text(
                when {
                    selectedOffer == null -> "Cancel anytime in Google Play."
                    // Play's subscription rules: say the price after the trial and that it renews by itself.
                    selectedOffer.trialLabel != null -> "Then ${selectedOffer.price} ${selectedOffer.periodLabel}, renews automatically. Cancel anytime in Google Play."
                    else -> "${selectedOffer.price} ${selectedOffer.periodLabel}, renews automatically. Cancel anytime in Google Play."
                },
                style = RCType.Meta.copy(fontSize = 12.5.sp),
                color = PW.sub,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                listOf(LegalDoc.Terms to "Terms", LegalDoc.Privacy to "Privacy").forEachIndexed { i, (doc, label) ->
                    if (i > 0) Text("·", style = RCType.Meta, color = PW.ring)
                    Text(
                        label,
                        style = RCType.Meta.copy(fontWeight = FontWeight.SemiBold),
                        color = PW.sub,
                        modifier = Modifier.pressScale { legal = doc }.padding(horizontal = 10.dp, vertical = 10.dp),
                    )
                }
            }
            if (BuildConfig.TEST_TOOLS) {
                Text(
                    "Unlock Pro (debug build only)",
                    style = RCType.Meta,
                    color = RC.TextTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().pressScale(onClick = vm::debugUnlock).padding(10.dp),
                )
            }
            VSpacer(12.dp)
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

/** A soft brand-coloured glow behind the top of the paywall, slowly breathing. */
@Composable
private fun TopGlow(modifier: Modifier) {
    val loop = rememberInfiniteTransition(label = "glow")
    val pulse by loop.animateFloat(0.85f, 1f, infiniteRepeatable(tween(2800), RepeatMode.Reverse), label = "pulse")
    val accent = RC.Accent
    val strength = if (RC.dark) 0.30f else 0.22f
    Canvas(modifier) {
        // Centred high and sized to fade out fully before the bottom edge, so there's no hard line.
        val c = Offset(size.width / 2f, size.height * 0.34f)
        drawRect(
            Brush.radialGradient(
                listOf(accent.copy(alpha = strength * pulse), accent.copy(alpha = strength * 0.35f * pulse), Color.Transparent),
                center = c, radius = size.height * 0.62f,
            ),
        )
        // A few sparkles around the before/after cards.
        val dots = listOf(0.12f to 0.20f, 0.92f to 0.30f, 0.08f to 0.62f, 0.93f to 0.55f, 0.24f to 0.08f, 0.78f to 0.74f)
        dots.forEachIndexed { i, (x, y) ->
            val a = (0.35f + 0.65f * ((pulse - 0.85f) / 0.15f).let { if (i % 2 == 0) it else 1f - it }).coerceIn(0f, 1f)
            val r = (if (i % 3 == 0) 3.5f else 2.2f) * density
            drawCircle(accent.copy(alpha = 0.55f * a), r, Offset(size.width * x, size.height * y))
        }
    }
}

/** "EDIO PRO" tag over the headline. */
@Composable
private fun ProPill(modifier: Modifier) {
    Row(
        modifier.padding(end = 3.dp, bottom = 3.dp)
            .hardShadow(PW.hard, 2.dp, 3.dp, 14.dp)
            .clip(RoundedCornerShape(14.dp)).background(RC.Accent).border(2.dp, Ink, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LIcon(Lucide.Sparkles, null, tint = Color.White, size = 14.dp, strokeWidth = 2.4f)
        Box(Modifier.width(6.dp))
        Text("EDIO PRO", style = RCType.Meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 0.1.em), color = Color.White)
    }
}

/** Built-in "what you get" lines; ota/live.json ui.paywall.pro / .ai replace them. */
private val ProLines = listOf(
    "Unlimited new videos (free makes {free} a week)",
    "Every caption style, look and effect",
    "Full editor: split, speed, add clips, B-roll",
    "Export up to 4K, never a watermark",
    "New tools as soon as they land",
)
private val AiLines = listOf(
    "Everything in Edio Pro",
    "{name}: edit your video by chatting",
    "{videos} AI videos a month, {prompts} requests each",
    "Ask for titles, pop-ups, cuts, colours and intro screens",
)

/** The selected plan's benefits, one tick per line. Changes with the plan. */
@Composable
private fun WhatYouGet(live: List<String>?, ai: Boolean) {
    val cfg = com.reelcap.app.update.Live.current
    val lines = (live?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() } ?: if (ai) AiLines else ProLines)
        .take(6)
        .map { l ->
            l.replace("{free}", cfg.free.perWeek.toString()).replace("{videos}", cfg.ai.videos.toString())
                .replace("{prompts}", cfg.ai.prompts.toString()).replace("{name}", cfg.ai.safeName).take(60)
        }
    androidx.compose.animation.AnimatedContent(
        targetState = lines,
        transitionSpec = { androidx.compose.animation.fadeIn(tween(220)) togetherWith androidx.compose.animation.fadeOut(tween(160)) },
        label = "benefits",
    ) { shown ->
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(PW.chip).padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(
                if (ai) "WITH PRO + AI" else "WITH EDIO PRO",
                style = RCType.Meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Black, letterSpacing = 0.08.em),
                color = PW.sub,
            )
            VSpacer(6.dp)
            shown.forEach { line ->
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(20.dp).clip(CircleShape).background(RC.Accent), contentAlignment = Alignment.Center) {
                        LIcon(Lucide.Check, null, tint = Color.White, size = 12.dp, strokeWidth = 3.2f)
                    }
                    Box(Modifier.width(10.dp))
                    Text(line, style = RCType.Body.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold), color = RC.TextPrimary)
                }
            }
        }
    }
}

private fun ctaLabel(offer: PlanOffer?): String = when {
    offer == null -> "Start Pro"
    offer.trialLabel != null -> "Start ${offer.trialLabel}"
    offer.plan == Plan.AI -> "Get Pro + AI"
    offer.plan == Plan.YEARLY -> "Start Yearly"
    else -> "Start Monthly"
}

private fun priceSuffix(plan: Plan) = when (plan) { Plan.YEARLY -> " / yr"; Plan.MONTHLY, Plan.AI -> " / mo" }

@Composable
private fun PlanRow(offer: PlanOffer, selected: Boolean, badged: Boolean, badgeText: String, modifier: Modifier, onClick: () -> Unit) {
    val haptic = rememberHaptic()
    val shape = RoundedCornerShape(16.dp)
    val bg by animateColorAsState(if (selected) PW.card else PW.chip, label = "bg")
    val ring by animateColorAsState(if (selected) RC.Accent else PW.ring, label = "ring")
    Row(
        modifier.fillMaxWidth().height(58.dp).clip(shape).background(bg)
            .border(if (selected) 2.5.dp else 0.dp, if (selected) PW.line else Color.Transparent, shape)
            .pressScale(scaleTo = 0.98f) { haptic.tick(); onClick() }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(22.dp).clip(CircleShape).border(if (selected) 6.dp else 2.dp, ring, CircleShape))
        Box(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (offer.plan) { Plan.YEARLY -> "Pro yearly"; Plan.MONTHLY -> "Pro monthly"; Plan.AI -> "Pro + AI" },
                    style = RCType.CardTitle.copy(fontSize = 16.sp, fontWeight = FontWeight.ExtraBold),
                    color = RC.TextPrimary,
                )
                if (badged && badgeText.isNotEmpty()) {
                    Box(Modifier.width(8.dp))
                    Text(
                        badgeText.uppercase(),
                        style = RCType.Meta.copy(fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.06.em),
                        color = if (RC.dark) Ink else Color.White,
                        maxLines = 1,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(PW.line).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            val ai = com.reelcap.app.update.Live.current.ai
            val note = if (offer.plan == Plan.AI) listOfNotNull(offer.trialLabel, "${ai.safeName}: edit ${ai.videos} videos a month by asking").joinToString(" · ")
                else offer.trialLabel ?: offer.monthlyEquivalent
            if (note != null) Text(note, style = RCType.Meta.copy(fontSize = 11.5.sp), color = PW.sub, maxLines = 1)
        }
        Text(
            offer.price + priceSuffix(offer.plan),
            style = RCType.CardTitle.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold),
            color = RC.TextPrimary,
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------- Before / after visual

private val captionWords = listOf("STOP", "SCROLLING", "NOW")

/** A dull raw clip on the left, the finished reel on the right with a moving caption. */
@Composable
private fun BeforeAfter(modifier: Modifier = Modifier) {
    val loop = rememberInfiniteTransition(label = "ba")
    val zoom by loop.animateFloat(1f, 1.08f, infiniteRepeatable(tween(2600), RepeatMode.Reverse), label = "zoom")
    val beat by loop.animateFloat(0f, 3f, infiniteRepeatable(tween(2100, easing = LinearEasing)), label = "beat")
    val highlight = beat.toInt().coerceIn(0, 2)

    Box(modifier, contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Before
            val beforeShape = RoundedCornerShape(18.dp)
            Box(
                Modifier.rotate(-3f).size(126.dp, 200.dp).clip(beforeShape).background(Color(0xFFD9D0CC)),
            ) {
                Silhouette(Color(0xFFB4A9A4), Modifier.fillMaxSize())
                Label("BEFORE", Color.White, Ink, Modifier.align(Alignment.TopStart).padding(10.dp))
            }
            Box(Modifier.width(6.dp))
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(PW.line),
                contentAlignment = Alignment.Center,
            ) { LIcon(Lucide.ArrowRight, null, tint = if (RC.dark) Ink else Color.White, size = 18.dp, strokeWidth = 2.8f) }
            Box(Modifier.width(6.dp))
            // After
            val afterShape: Shape = RoundedCornerShape(20.dp)
            Box(
                Modifier.rotate(3f).padding(end = 5.dp, bottom = 6.dp)
                    .hardShadow(RC.Accent, 5.dp, 6.dp, 20.dp)
                    .size(136.dp, 214.dp).clip(afterShape)
                    .background(Brush.verticalGradient(listOf(Color(0xFF3A2A24), Color(0xFF1E1513))))
                    .border(3.dp, Ink, afterShape),
            ) {
                Silhouette(Color(0xFF6B5047), Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom })
                Label("AFTER", RC.Accent, Color.White, Modifier.align(Alignment.TopStart).padding(10.dp))
                Box(
                    Modifier.align(Alignment.TopEnd).padding(9.dp).size(26.dp).clip(CircleShape).background(Color.White),
                    contentAlignment = Alignment.Center,
                ) { LIcon(Lucide.TrendingUp, null, tint = RC.Accent, size = 15.dp, strokeWidth = 2.6f) }
                VideoCaption(captionWords, highlight, Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp), size = 10.5f)
            }
        }
    }
}

@Composable
private fun Label(text: String, bg: Color, fg: Color, modifier: Modifier) {
    Text(
        text,
        style = RCType.Meta.copy(fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.08.em),
        color = fg,
        modifier = modifier.clip(RoundedCornerShape(7.dp)).background(bg).padding(horizontal = 7.dp, vertical = 3.dp),
    )
}

/** Head and shoulders of someone talking to camera. */
@Composable
private fun Silhouette(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        drawCircle(color, radius = w * 0.2f, center = Offset(w / 2f, h * 0.42f))
        drawRoundRect(
            color,
            topLeft = Offset(w * 0.14f, h * 0.62f),
            size = Size(w * 0.72f, h * 0.5f),
            cornerRadius = CornerRadius(w * 0.34f),
        )
    }
}
