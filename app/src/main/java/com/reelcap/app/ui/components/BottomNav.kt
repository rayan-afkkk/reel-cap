package com.reelcap.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.theme.SmoothCorners
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType

enum class Tab(val label: String, val icon: LucideIcon) {
    Home("Home", Lucide.House),
    Templates("Templates", Lucide.LayoutTemplate),
    Create("New", Lucide.Plus),
    Projects("Projects", Lucide.Folder),
    Settings("Settings", Lucide.Settings),
}

/** Space a scrolling tab screen leaves at the bottom so its last item clears the floating nav. */
val NavBarClearance = 108.dp
val NavBarHeight = 68.dp
val NavBarGap = 6.dp

private val NavShape = SmoothCorners(26.dp)
private val SpotShape = SmoothCorners(18.dp)

/** Floating tab bar: a solid card with a soft spot that slides to the open tab, and + in the middle. */
@Composable
fun BottomNav(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier, createOpen: Boolean = false) {
    val haptic = rememberHaptic()
    // The + turns into an × while its menu is open.
    val plusTurn by animateFloatAsState(if (createOpen) 45f else 0f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow), label = "plusTurn")
    val place by animateFloatAsState(selected.ordinal.toFloat(), spring(dampingRatio = 0.82f, stiffness = 420f), label = "navSpot")
    // Lists fade out behind the bar, so no half-cut line of text shows under it.
    val ground = RC.Bg
    val fade = remember(ground) { Brush.verticalGradient(0f to ground.copy(alpha = 0f), 0.3f to ground.copy(alpha = 0.92f), 0.42f to ground) }
    Box(modifier.fillMaxWidth().background(fade).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = NavBarGap)) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(NavBarHeight)
                .shadow(if (RC.dark) 0.dp else 16.dp, NavShape, ambientColor = Color.Black.copy(alpha = 0.10f), spotColor = Color.Black.copy(alpha = 0.16f))
                .clip(NavShape)
                .background(RC.Card)
                .border(1.dp, RC.Border, NavShape)
                .padding(horizontal = 6.dp),
        ) {
            val slot = maxWidth / Tab.entries.size
            Box(
                Modifier.align(Alignment.CenterStart).width(slot).height(56.dp)
                    .graphicsLayer { translationX = slot.toPx() * place }
                    .padding(horizontal = 3.dp).clip(SpotShape).background(if (RC.dark) RC.SurfaceRaised else RC.Surface),
            )
            Row(Modifier.fillMaxWidth().fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                Tab.entries.forEach { tab ->
                    val active = tab == selected
                    val icon by animateColorAsState(if (active) RC.Accent else RC.NavIdle, label = "navIcon")
                    val label by animateColorAsState(if (active) RC.TextPrimary else RC.TextTertiary, label = "navLabel")
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .semantics { this.selected = active; if (tab == Tab.Create) contentDescription = "New project" }
                            .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { haptic.tick(); onSelect(tab) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        if (tab == Tab.Create) {
                            Box(Modifier.width(54.dp).height(46.dp).clip(SpotShape).background(RC.Accent), contentAlignment = Alignment.Center) {
                                LIcon(Lucide.Plus, null, tint = Color.White, size = 24.dp, strokeWidth = 2.6f, modifier = Modifier.graphicsLayer { rotationZ = plusTurn })
                            }
                        } else {
                            LIcon(tab.icon, null, tint = icon, size = 22.dp, strokeWidth = if (active) 2.3f else 1.9f)
                            Spacer(Modifier.height(4.dp))
                            Text(tab.label, style = RCType.NavLabel.copy(fontSize = 11.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium), color = label, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
