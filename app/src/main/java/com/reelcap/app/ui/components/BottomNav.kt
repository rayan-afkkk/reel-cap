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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

enum class Tab(val label: String, val icon: LucideIcon) {
    Home("Home", Lucide.House),
    Templates("Templates", Lucide.LayoutTemplate),
    Create("New", Lucide.Plus),
    Projects("Projects", Lucide.Folder),
    Settings("Settings", Lucide.Settings),
}

/** Space a scrolling tab screen leaves at the bottom so its last item clears the floating nav. */
val NavBarClearance = 104.dp

private val NavShape = SmoothCorners(34.dp)

/** Floating frosted-glass tab bar. Content scrolls underneath and shows through, blurred. */
@Composable
fun BottomNav(selected: Tab, onSelect: (Tab) -> Unit, hazeState: HazeState, modifier: Modifier = Modifier, createOpen: Boolean = false) {
    val haptic = rememberHaptic()
    // The + turns into an × while its menu is open.
    val plusTurn by animateFloatAsState(if (createOpen) 45f else 0f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow), label = "plusTurn")
    // Lists fade out behind the bar, so no half-cut line of text shows under it.
    val ground = RC.Bg
    val fade = remember(ground) { Brush.verticalGradient(0f to ground.copy(alpha = 0f), 0.55f to ground.copy(alpha = 0.85f), 0.8f to ground) }
    Box(modifier.fillMaxWidth().background(fade).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 4.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(68.dp)
                .shadow(18.dp, NavShape, ambientColor = RC.TextPrimary.copy(alpha = 0.14f), spotColor = RC.TextPrimary.copy(alpha = 0.2f))
                .clip(NavShape)
                .hazeEffect(
                    state = hazeState,
                    style = HazeStyle(
                        backgroundColor = RC.Bg,
                        tints = listOf(HazeTint(RC.Bg.copy(alpha = 0.62f))),
                        blurRadius = 22.dp,
                        noiseFactor = 0f,
                    ),
                )
                .border(1.dp, RC.GlassEdge, NavShape)
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tab.entries.forEach { tab ->
                val active = tab == selected
                val color by animateColorAsState(if (active) RC.Accent else RC.NavIdle, label = "navColor")
                val scale by animateFloatAsState(if (active) 1.1f else 1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow), label = "navScale")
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
                        Box(
                            Modifier.size(50.dp)
                                .shadow(10.dp, CircleShape, ambientColor = RC.Accent, spotColor = RC.Accent)
                                .clip(CircleShape).background(RC.Accent),
                            contentAlignment = Alignment.Center,
                        ) { LIcon(Lucide.Plus, null, tint = Color.White, size = 25.dp, strokeWidth = 2.6f, modifier = Modifier.graphicsLayer { rotationZ = plusTurn }) }
                    } else {
                        LIcon(tab.icon, null, tint = color, size = 23.dp, strokeWidth = if (active) 2.2f else 1.8f, modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale })
                        Spacer(Modifier.height(3.dp))
                        Text(tab.label, style = RCType.NavLabel.copy(fontSize = 11.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold), color = color, maxLines = 1)
                    }
                }
            }
        }
    }
}
