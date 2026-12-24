package com.reelcap.app.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.ui.theme.SmoothCorners
import kotlin.math.abs
import kotlin.math.roundToInt

enum class Tab(val label: String, val icon: LucideIcon) {
    Home("Home", Lucide.House),
    Templates("Templates", Lucide.LayoutTemplate),
    Create("New", Lucide.Plus),
    Projects("Projects", Lucide.Folder),
    Settings("Settings", Lucide.Settings),
}

/** Space a scrolling tab screen leaves at the bottom so its last item clears the floating nav. */
val NavBarClearance = 104.dp
val NavBarHeight = 64.dp
val NavBarGap = 8.dp
/** The bar's distance from the sides of the screen, and the size of the + beside it. */
val NavBarSide = 16.dp
val NavPlusSize = 64.dp

private val BarShape = SmoothCorners(26.dp)
private val SpotShape = SmoothCorners(20.dp)
private val BarInk = Color(0xFF17130F)
private val BarInkNight = Color(0xFF211D19)
private val Pages = Tab.entries - Tab.Create

/**
 * The floating tab bar: an ink bar where the open tab opens up into a white chip with its name, and a
 * red + standing on its own beside it. With [showCreate] false the + steps aside and the bar takes the
 * whole width (Home, while its own Choose video button is in view).
 */
@Composable
fun BottomNav(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier, createOpen: Boolean = false, showCreate: Boolean = true) {
    val haptic = rememberHaptic()
    // The + turns into an × while its menu is open.
    val plusTurn = animateFloatAsState(if (createOpen) 45f else 0f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow), label = "plusTurn")
    val plus = animateFloatAsState(if (showCreate) 1f else 0f, spring(dampingRatio = 0.86f, stiffness = 380f), label = "navPlus")
    val place = animateFloatAsState(Pages.indexOf(selected).coerceAtLeast(0).toFloat(), spring(dampingRatio = 0.86f, stiffness = 420f), label = "navSpot")
    // Lists fade out behind the bar, so no half-cut line of text shows under it.
    val ground = RC.Bg
    val fade = remember(ground) { Brush.verticalGradient(0f to ground.copy(alpha = 0f), 0.3f to ground.copy(alpha = 0.92f), 0.42f to ground) }
    // Not over the dimmed page while the + menu is open.
    val fadeSeen = animateFloatAsState(if (createOpen) 0f else 1f, tween(160), label = "navFade")
    Layout(
        modifier = modifier.fillMaxWidth().drawBehind { drawRect(fade, alpha = fadeSeen.value) }.navigationBarsPadding()
            .padding(start = NavBarSide, end = NavBarSide, top = 14.dp, bottom = NavBarGap).height(NavBarHeight),
        content = {
            Box(
                Modifier
                    .shadow(if (RC.dark) 0.dp else 14.dp, BarShape, ambientColor = Color.Black.copy(alpha = 0.14f), spotColor = Color.Black.copy(alpha = 0.26f))
                    .clip(BarShape)
                    .background(if (RC.dark) BarInkNight else BarInk)
                    .then(if (RC.dark) Modifier.border(1.dp, Color.White.copy(alpha = 0.10f), BarShape) else Modifier)
                    .padding(6.dp),
            ) {
                BarPages(selected, { place.value }) { haptic.tick(); onSelect(it) }
            }
            Box(
                Modifier
                    .semantics { contentDescription = "New project" }
                    .pressScale(scaleTo = 0.92f, enabled = showCreate) { haptic.tick(); onSelect(Tab.Create) }
                    .shadow(if (RC.dark) 0.dp else 14.dp, BarShape, ambientColor = RC.Accent.copy(alpha = 0.2f), spotColor = RC.Accent.copy(alpha = 0.45f))
                    .clip(BarShape).background(RC.Accent),
                contentAlignment = Alignment.Center,
            ) {
                LIcon(Lucide.Plus, null, tint = Color.White, size = 27.dp, strokeWidth = 2.6f, modifier = Modifier.graphicsLayer { rotationZ = plusTurn.value })
            }
        },
    ) { (bar, add), c ->
        // Read here and not while composing, so opening and closing only moves things.
        val p = plus.value.coerceIn(0f, 1f)
        val size = NavPlusSize.roundToPx()
        val step = size + 10.dp.roundToPx()
        val h = c.maxHeight
        val b = bar.measure(Constraints.fixed(c.maxWidth - (step * p).roundToInt(), h))
        val a = if (p > 0.01f) add.measure(Constraints.fixed(size, h)) else null
        layout(c.maxWidth, h) {
            b.place(0, 0)
            a?.placeWithLayer(c.maxWidth - size, 0) { alpha = p; scaleX = 0.6f + 0.4f * p; scaleY = scaleX }
        }
    }
}

/** The four pages in the bar. [place] is the spot's position, between two pages while it moves. */
@Composable
private fun BarPages(selected: Tab, place: () -> Float, onSelect: (Tab) -> Unit) {
    val idle = Color.White.copy(alpha = 0.66f)
    Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            Box(Modifier.clip(SpotShape).background(Color.White))
            Pages.forEach { tab ->
                Box(
                    Modifier
                        .semantics { this.selected = tab == selected; contentDescription = tab.label }
                        .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { onSelect(tab) },
                )
                LIcon(tab.icon, null, tint = idle, size = 22.dp, strokeWidth = 2f)
                LIcon(tab.icon, null, tint = RC.Accent, size = 22.dp, strokeWidth = 2.4f)
                Text(
                    tab.label, style = RCType.NavLabel.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = BarInk, maxLines = 1,
                    modifier = Modifier.clearAndSetSemantics { },
                )
            }
        },
    ) { all, c ->
        val at = place().coerceIn(0f, Pages.lastIndex.toFloat())
        val open = (c.maxWidth * 0.42f).coerceIn(112.dp.toPx(), 138.dp.toPx())
        val rest = (c.maxWidth - open) / (Pages.size - 1)
        val share = List(Pages.size) { (1f - abs(it - at)).coerceAtLeast(0f) }
        val widths = share.map { rest + (open - rest) * it }
        val starts = widths.runningFold(0f) { x, w -> x + w }
        val from = at.toInt()
        val spotX = starts[from] + (at - from) * widths[from]
        val spot = all[0].measure(Constraints.fixed(open.roundToInt(), c.maxHeight))
        val loose = Constraints(maxWidth = c.maxWidth, maxHeight = c.maxHeight)
        val taps = Pages.indices.map { all[1 + it * 4].measure(Constraints.fixed(widths[it].roundToInt(), c.maxHeight)) }
        val rows = Pages.indices.map { i -> List(3) { k -> all[2 + i * 4 + k].measure(loose) } }
        val gap = 7.dp.toPx()
        layout(c.maxWidth, c.maxHeight) {
            spot.place(spotX.roundToInt(), 0)
            Pages.indices.forEach { i ->
                val s = share[i]
                val (off, on, label) = rows[i]
                taps[i].place(starts[i].roundToInt(), 0)
                // The icon gives way to its name as the chip opens.
                val x = (starts[i] + (widths[i] - on.width - (gap + label.width) * s) / 2f).roundToInt()
                val y = (c.maxHeight - on.height) / 2
                off.placeWithLayer(x, y) { alpha = 1f - s }
                on.placeWithLayer(x, y) { alpha = s }
                val seen = ((s - 0.55f) / 0.45f).coerceIn(0f, 1f)
                if (seen > 0f) label.placeWithLayer((x + on.width + gap).roundToInt(), (c.maxHeight - label.height) / 2) { alpha = seen }
            }
        }
    }
}
