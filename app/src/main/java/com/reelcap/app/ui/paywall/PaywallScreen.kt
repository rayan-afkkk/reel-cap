package com.reelcap.app.ui.paywall

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
import com.reelcap.app.BuildConfig
import com.reelcap.app.data.BillingConfig
import com.reelcap.app.data.Plan
import com.reelcap.app.data.PlanOffer
import com.reelcap.app.data.PurchaseEvent
import com.reelcap.app.ui.components.Badge
import com.reelcap.app.ui.components.ButtonKind
import com.reelcap.app.ui.components.ErrorSheet
import com.reelcap.app.ui.components.HeaderIconButton
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.Shimmer
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import com.reelcap.app.ui.components.glass
import com.reelcap.app.ui.settings.LegalDoc
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.reelcap.app.ui.components.rememberHaptic
import com.reelcap.app.ui.components.staggeredAppear
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType

private val features = listOf(
    Lucide.Captions to "Unlimited captioned exports",
    Lucide.TrendingUp to "Charts, counters and steps from speech",
    Lucide.Scissors to "Pause cuts, zooms and B-roll",
    Lucide.Download to "Up to 4K, no watermark",
    Lucide.Globe to "Urdu, Hindi and Hinglish captions",
)

/**
 * Pro paywall. With [onClose] == null this is the hard paywall shown before the app unlocks:
 * no close button and back exits the app.
 */
@Composable
fun PaywallScreen(onClose: (() -> Unit)?) {
    val vm: PaywallViewModel = hiltViewModel()
    val products by vm.products.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val event by vm.events.collectAsStateWithLifecycle()
    val restoring by vm.restoring.collectAsStateWithLifecycle()
    val restoreMessage by vm.restoreMessage.collectAsStateWithLifecycle()
    val isPro by vm.isPro.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? Activity

    if (onClose != null) BackHandler(onBack = onClose)
    LaunchedEffect(isPro) { if (isPro) onClose?.invoke() }

    var legal by remember { mutableStateOf<LegalDoc?>(null) }
    // Over the air: which plan is picked first and carries the badge, and the badge's words.
    val liveUi by com.reelcap.app.update.Live.config.collectAsStateWithLifecycle()
    val livePlan = liveUi.ui.paywall.highlight?.let { h -> Plan.entries.firstOrNull { it.name.equals(h.trim(), true) } }
    val badgePlan = livePlan ?: Plan.YEARLY
    val badgeText = liveUi.ui.paywall.badge?.trim()?.take(18) ?: "Best value"
    LaunchedEffect(livePlan) { if (livePlan != null) vm.select(livePlan) }
    Box(Modifier.fillMaxSize().background(RC.Bg)) {
        PaywallMosaic(Modifier.fillMaxWidth().height(330.dp))
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onClose != null) Box(
                    Modifier.size(44.dp).glass(CircleShape).pressScale(scaleTo = 0.9f, onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) { LIcon(Lucide.X, "Close", size = 20.dp) }
                Box(Modifier.weight(1f))
                Text(
                    if (restoring) "Restoring…" else "Restore",
                    style = RCType.Button.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                    modifier = Modifier.glass(RCShapes.Pill).pressScale(onClick = vm::restore).padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
            VSpacer(196.dp)
            Column(
                Modifier.fillMaxWidth().glass(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp, bottomStart = 0.dp, bottomEnd = 0.dp), strong = true, elevation = 0.dp)
                    .padding(horizontal = 20.dp, vertical = 22.dp),
            ) {
                Badge("PRO", bg = RC.Accent, fg = Color.White)
                VSpacer(10.dp)
                Text(
                    com.reelcap.app.ui.update.liveText("paywall.headline", "Every reel, finished for you"),
                    style = RCType.ScreenTitle.copy(fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.04).em, lineHeight = 33.sp),
                )
                VSpacer(16.dp)
                features.mapIndexed { i, (icon, f) -> icon to com.reelcap.app.ui.update.liveText("paywall.feature${i + 1}", f) }.forEachIndexed { i, (icon, f) ->
                    Row(Modifier.padding(vertical = 5.dp).staggeredAppear(i), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(RC.AccentTint), contentAlignment = Alignment.Center) {
                            LIcon(icon, null, tint = RC.Accent, size = 16.dp, strokeWidth = 2.2f)
                        }
                        Box(Modifier.width(12.dp))
                        Text(f, style = RCType.BodyRow.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
                    }
                }
                VSpacer(18.dp)
                when {
                    products.loading -> repeat(3) { Shimmer(Modifier.fillMaxWidth().padding(vertical = 5.dp).height(66.dp), RCShapes.Card) }
                    products.offers.isEmpty() -> Column(
                        Modifier.fillMaxWidth().clip(RCShapes.Card).background(RC.Card).border(1.dp, RC.Border, RCShapes.Card).padding(18.dp),
                    ) {
                        Text("Plans unavailable", style = RCType.CardTitle)
                        VSpacer(4.dp)
                        Text(products.error ?: "Plans could not be loaded.", style = RCType.Body)
                        VSpacer(14.dp)
                        PrimaryButton("Try again", vm::retry, kind = ButtonKind.Surface, icon = Lucide.RefreshCw)
                    }
                    else -> products.offers.forEach { offer ->
                        PlanCard(offer, offer.plan == selected, badgePlan, badgeText) { vm.select(offer.plan) }
                        VSpacer(10.dp)
                    }
                }
                VSpacer(8.dp)
                val selectedOffer = products.offers.firstOrNull { it.plan == selected }
                Box(
                    Modifier.fillMaxWidth().height(56.dp)
                        .shadow(12.dp, RCShapes.Pill, ambientColor = RC.Accent, spotColor = RC.Accent)
                        .clip(RCShapes.Pill).background(if (products.offers.isNotEmpty()) RC.Accent else RC.Accent.copy(alpha = 0.4f))
                        .pressScale(enabled = products.offers.isNotEmpty()) { activity?.let(vm::purchase) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(com.reelcap.app.ui.update.liveText("paywall.button", "").ifEmpty { if (selectedOffer?.trialLabel != null) "Start ${selectedOffer.trialLabel}" else "Start Pro" }, style = RCType.Button.copy(fontWeight = FontWeight.Bold), color = Color.White)
                }
                if (selectedOffer != null) {
                    VSpacer(8.dp)
                    Text(
                        when (selectedOffer.plan) {
                            Plan.LIFETIME -> "One payment, yours forever."
                            else -> "${selectedOffer.price} ${selectedOffer.periodLabel}${if (selectedOffer.trialLabel != null) " after the trial" else ""}. Cancel anytime in Google Play."
                        },
                        style = RCType.Meta,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    listOf(LegalDoc.Terms to "Terms of Use", LegalDoc.Privacy to "Privacy Policy").forEach { (doc, label) ->
                        Text(
                            label,
                            style = RCType.Meta.copy(fontWeight = FontWeight.Medium),
                            color = RC.TextSecondary,
                            modifier = Modifier.pressScale { legal = doc }.padding(horizontal = 10.dp, vertical = 10.dp),
                        )
                    }
                }
                if (BuildConfig.TEST_TOOLS && onClose == null) {
                    Text(
                        "Skip paywall (debug build only)",
                        style = RCType.Meta,
                        color = RC.TextTertiary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().pressScale(onClick = vm::debugUnlock).padding(12.dp),
                    )
                }
                VSpacer(12.dp)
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

@Composable
private fun PlanCard(offer: PlanOffer, selected: Boolean, badgePlan: Plan, badgeText: String, onClick: () -> Unit) {
    val haptic = rememberHaptic()
    val border by animateColorAsState(if (selected) RC.TextPrimary else RC.Border, label = "border")
    val bg by animateColorAsState(if (selected) RC.Card else RC.Card.copy(alpha = 0.55f), label = "bg")
    val shape = RoundedCornerShape(18.dp)
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(bg)
                .border(if (selected) 2.dp else 1.dp, border, shape)
                .pressScale { haptic.tick(); onClick() }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(22.dp).clip(CircleShape).background(if (selected) RC.TextPrimary else Color.Transparent)
                    .border(if (selected) 0.dp else 1.5.dp, RC.SwitchOff, CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (selected) LIcon(Lucide.Check, null, tint = Color.White, size = 13.dp, strokeWidth = 3f) }
            Box(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when (offer.plan) { Plan.YEARLY -> "Yearly"; Plan.MONTHLY -> "Monthly"; Plan.LIFETIME -> "Lifetime" },
                    style = RCType.CardTitle.copy(fontSize = 16.sp),
                )
                Text(offer.trialLabel ?: offer.monthlyEquivalent ?: if (offer.plan == Plan.LIFETIME) "Pay once, keep forever" else "Cancel anytime", style = RCType.Meta.copy(fontSize = 12.sp))
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(offer.price, style = RCType.CardTitle.copy(fontSize = 16.sp, fontWeight = FontWeight.ExtraBold))
                Text(offer.periodLabel, style = RCType.Meta.copy(fontSize = 11.sp))
            }
        }
        if (offer.plan == badgePlan && badgeText.isNotEmpty()) Badge(badgeText, Modifier.align(Alignment.TopEnd).padding(end = 14.dp).offset(y = (-9).dp), bg = RC.Accent, fg = Color.White)
    }
}

/** Fanned-out reel frames behind the paywall sheet. */
@Composable
private fun PaywallMosaic(modifier: Modifier = Modifier) {
    Box(modifier.background(Brush.verticalGradient(if (RC.dark) listOf(Color(0xFF2B211A), Color(0xFF15110E)) else listOf(Color(0xFFEBDCCB), Color(0xFFD9C0A8))))) {
        val frames = listOf(
            Triple(-22, 40, -10f), Triple(60, 18, -5f), Triple(146, 6, 0f), Triple(232, 18, 5f), Triple(314, 40, 10f),
        )
        val caps = listOf("", "NO UMMS", "1.5M", "", "")
        frames.forEachIndexed { i, (x, y, r) ->
            Box(
                Modifier.offset(x.dp, (y + 56).dp).size(96.dp, 170.dp).rotate(r)
                    .shadow(12.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp))
                    .background(Brush.radialGradient(listOf(Color(0xFF6E5241), Color(0xFF2E221B), RC.VideoBg), radius = 420f)),
                contentAlignment = Alignment.BottomCenter,
            ) {
                if (caps[i].isNotEmpty()) com.reelcap.app.ui.onboarding.VideoCaption(
                    caps[i].split(" "), if (i == 2) 1 else -1, Modifier.padding(bottom = 26.dp), size = 11f,
                )
            }
        }
    }
}
