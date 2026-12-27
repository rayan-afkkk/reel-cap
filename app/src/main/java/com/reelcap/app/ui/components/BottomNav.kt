package com.reelcap.app.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.RC
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

enum class Tab(val label: String, val icon: LucideIcon) {
    Home("Home", Lucide.House),
    Templates("Templates", Lucide.LayoutTemplate),
    Create("New", Lucide.Plus),
    Projects("Projects", Lucide.Folder),
    Settings("Settings", Lucide.Settings),
}

/** Space a scrolling tab screen leaves at the bottom so its last item clears the floating nav. */
val NavBarClearance = 112.dp
val NavBarHeight = 68.dp
val NavBarGap = 6.dp

/** The bar's distance from the sides of the screen. */
private val Side = 24.dp
private val PlusSize = 54.dp

/**
 * The floating tab bar: a pill of frosted glass with the page blurred behind it ([backdrop]). The open tab
 * sits on a clear drop that slides to the next one, and the red + stands in the middle.
 */
@Composable
fun BottomNav(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier, createOpen: Boolean = false, backdrop: Backdrop? = null) {
    val haptic = rememberHaptic()
    // The + turns into an × while its menu is open.
    val plusTurn = animateFloatAsState(if (createOpen) 45f else 0f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow), label = "plusTurn")
    val place = animateFloatAsState(Tab.entries.indexOf(selected).toFloat(), spring(dampingRatio = 0.74f, stiffness = 340f), label = "navDrop")
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(start = Side, end = Side, bottom = NavBarGap), contentAlignment = Alignment.Center) {
        Layout(
            modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth().height(NavBarHeight).frostedPill(backdrop).padding(6.dp),
            content = {
                Drop()
                Tab.entries.forEach { tab ->
                    if (tab == Tab.Create) Box(
                        Modifier
                            .semantics { contentDescription = "New project" }
                            .pressScale(scaleTo = 0.92f) { haptic.tick(); onSelect(Tab.Create) }
                            .clip(CircleShape).background(RC.Accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        LIcon(Lucide.Plus, null, tint = Color.White, size = 26.dp, strokeWidth = 2.6f, modifier = Modifier.graphicsLayer { rotationZ = plusTurn.value })
                    } else {
                        val on = animateFloatAsState(if (tab == selected) 1f else 0f, tween(200), label = "navIcon")
                        Box(
                            Modifier
                                .semantics { this.selected = tab == selected; contentDescription = tab.label }
                                .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { haptic.tick(); onSelect(tab) },
                            contentAlignment = Alignment.Center,
                        ) {
                            LIcon(tab.icon, null, tint = RC.TextPrimary, size = 25.dp, strokeWidth = 2.1f, modifier = Modifier.graphicsLayer { alpha = 1f - on.value })
                            LIcon(tab.icon, null, tint = RC.Accent, size = 25.dp, strokeWidth = 2.1f, modifier = Modifier.graphicsLayer { alpha = on.value })
                        }
                    }
                }
            },
        ) { all, c ->
            val slot = c.maxWidth / Tab.entries.size.toFloat()
            // Read here and not while composing, so a change of tab only moves things.
            val at = place.value
            // It stretches a little on the way, like a drop pulled along.
            val stretch = 12.dp.toPx() * sin(PI * (at - kotlin.math.floor(at))).toFloat()
            val drop = all[0].measure(Constraints.fixed((slot + stretch).roundToInt(), c.maxHeight))
            val plusSize = PlusSize.roundToPx()
            val tabs = Tab.entries.mapIndexed { i, t ->
                all[i + 1].measure(if (t == Tab.Create) Constraints.fixed(plusSize, plusSize) else Constraints.fixed(slot.roundToInt(), c.maxHeight))
            }
            layout(c.maxWidth, c.maxHeight) {
                drop.place((at * slot - stretch / 2).roundToInt().coerceIn(0, (c.maxWidth - drop.width).coerceAtLeast(0)), 0)
                tabs.forEachIndexed { i, t -> t.place((i * slot + (slot - t.width) / 2).roundToInt(), (c.maxHeight - t.height) / 2) }
            }
        }
    }
}

/** What the open tab sits on. */
@Composable
private fun Drop() {
    val fill = if (RC.dark) Color.Black.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.92f)
    val shade = Color(0xFF110D0A).copy(alpha = if (RC.dark) 0f else 0.16f)
    val shape = remember { Path() }
    Box(
        Modifier.fillMaxSize().drawBehind {
            val r = CornerRadius(size.height / 2)
            shape.rewind()
            shape.addRoundRect(RoundRect(Rect(0f, 0f, size.width, size.height), r))
            if (shade.alpha > 0f) pillShadow(shape, 7.dp, 2.dp, shade)
            drawPath(shape, fill)
        },
    )
}
