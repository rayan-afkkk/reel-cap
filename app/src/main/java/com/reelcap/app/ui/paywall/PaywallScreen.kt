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
import com.reelcap.app.ui.components.rememberHaptic
import com.reelcap.app.ui.components.staggeredAppear
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType

private val features = listOf(
    "No watermark, ever",
    "4K & 60 fps exports",
    "All caption templates",
    "Studio-accurate Urdu & Hinglish captions",
    "Custom fonts & brand colors",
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

    val float = rememberInfiniteTransition(label = "crown")
    val dy by float.animateFloat(-5f, 5f, infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "dy")

    Box(
        Modifier
            .fillMaxSize()
            .background(RC.Bg)
            .background(Brush.verticalGradient(listOf(RC.AccentTint, RC.Bg), endY = 900f)),
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                if (onClose != null) HeaderIconButton(Lucide.X, "Close", onClose, tint = RC.TextSecondary)
                else Box(Modifier.size(44.dp))
            }
            Box(
                Modifier.size(64.dp).graphicsLayer { translationY = dy * density }.clip(RoundedCornerShape(18.dp)).background(RC.Accent),
                contentAlignment = Alignment.Center,
            ) { LIcon(Lucide.Crown, null, tint = Color.White, size = 32.dp, strokeWidth = 2f) }
            VSpacer(22.dp)
            Text(
                "Make every reel look pro",
                style = RCType.ScreenTitle.copy(fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.045).em, lineHeight = 36.sp),
            )
            VSpacer(8.dp)
            Text("Unlock ReelCap to caption, auto-edit and export your videos.", style = RCType.OnboardBody)
            VSpacer(22.dp)
            features.forEachIndexed { i, f ->
                Row(Modifier.padding(vertical = 7.dp).staggeredAppear(i), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(24.dp).clip(CircleShape).background(RC.Accent), contentAlignment = Alignment.Center) {
                        LIcon(Lucide.Check, null, tint = Color.White, size = 14.dp, strokeWidth = 3f)
                    }
                    Box(Modifier.width(12.dp))
                    Text(f, style = RCType.BodyRow)
                }
            }
            VSpacer(24.dp)
            when {
                products.loading -> repeat(3) { Shimmer(Modifier.fillMaxWidth().padding(vertical = 5.dp).size(height = 74.dp, width = 1.dp), RCShapes.Card) }
                products.offers.isEmpty() -> Column(
                    Modifier.fillMaxWidth().clip(RCShapes.Card).background(RC.Surface).border(1.dp, RC.Border, RCShapes.Card).padding(18.dp),
                ) {
                    Text("Plans unavailable", style = RCType.CardTitle)
                    VSpacer(4.dp)
                    Text(products.error ?: "Plans could not be loaded.", style = RCType.Body)
                    VSpacer(14.dp)
                    PrimaryButton("Try again", vm::retry, kind = ButtonKind.Surface, icon = Lucide.RefreshCw)
                }
                else -> products.offers.forEach { offer ->
                    PlanCard(offer, offer.plan == selected) { vm.select(offer.plan) }
                    VSpacer(10.dp)
                }
            }
            VSpacer(14.dp)
            val selectedOffer = products.offers.firstOrNull { it.plan == selected }
            PrimaryButton(
                text = if (selectedOffer?.trialLabel != null) "Start ${selectedOffer.trialLabel}" else "Continue",
                onClick = { activity?.let(vm::purchase) },
                kind = ButtonKind.Cream,
                enabled = products.offers.isNotEmpty(),
            )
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
            VSpacer(16.dp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (restoring) "Restoring…" else "Restore purchase",
                    style = RCType.Meta.copy(fontWeight = FontWeight.Medium),
                    color = RC.TextSecondary,
                    modifier = Modifier.pressScale(onClick = vm::restore).padding(10.dp),
                )
                Text("·", style = RCType.Meta)
                Text(
                    "Terms",
                    style = RCType.Meta.copy(fontWeight = FontWeight.Medium),
                    color = RC.TextSecondary,
                    modifier = Modifier.pressScale {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BillingConfig.TERMS_URL))) }
                    }.padding(10.dp),
                )
            }
            if (BuildConfig.DEBUG && onClose == null) {
                Text(
                    "Skip paywall (debug build only)",
                    style = RCType.Meta,
                    color = RC.TextTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().pressScale(onClick = vm::debugUnlock).padding(12.dp),
                )
            }
            VSpacer(24.dp)
        }
    }

    when (val e = event) {
        is PurchaseEvent.Error -> ErrorSheet("Purchase not completed", e.message, onDismiss = vm::consumeEvent)
        PurchaseEvent.Success, PurchaseEvent.Cancelled, null -> Unit
    }
    restoreMessage?.let { ErrorSheet("Nothing to restore", it, onDismiss = vm::clearRestoreMessage, icon = Lucide.RotateCcw) }
}

@Composable
private fun PlanCard(offer: PlanOffer, selected: Boolean, onClick: () -> Unit) {
    val haptic = rememberHaptic()
    val border by animateColorAsState(if (selected) RC.Accent else RC.Border, label = "border")
    val bg by animateColorAsState(if (selected) RC.AccentTint else RC.Surface, label = "bg")
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RCShapes.Card)
            .background(bg)
            .border(if (selected) 1.5.dp else 1.dp, border, RCShapes.Card)
            .pressScale { haptic.tick(); onClick() }
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(22.dp).clip(CircleShape).border(2.dp, if (selected) RC.Accent else RC.SwitchOff, CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (selected) Box(Modifier.size(11.dp).clip(CircleShape).background(RC.Accent)) }
        Box(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (offer.plan) { Plan.YEARLY -> "Yearly"; Plan.MONTHLY -> "Monthly"; Plan.LIFETIME -> "Lifetime" },
                    style = RCType.CardTitle.copy(fontSize = 17.sp),
                )
                if (offer.plan == Plan.YEARLY) { Box(Modifier.width(8.dp)); Badge("BEST VALUE") }
            }
            Text(offer.trialLabel ?: offer.monthlyEquivalent ?: if (offer.plan == Plan.LIFETIME) "Pay once" else "Billed monthly", style = RCType.Meta)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(offer.price, style = RCType.CardTitle.copy(fontSize = 17.sp))
            Text(offer.periodLabel, style = RCType.Meta)
        }
    }
}
