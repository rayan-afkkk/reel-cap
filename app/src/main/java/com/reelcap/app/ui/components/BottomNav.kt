package com.reelcap.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType

enum class Tab(val label: String, val icon: LucideIcon) {
    Home("Home", Lucide.House),
    Templates("Templates", Lucide.LayoutTemplate),
    Create("Create", Lucide.Plus),
    Projects("Projects", Lucide.Folder),
    Settings("Settings", Lucide.Settings),
}

@Composable
fun BottomNav(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val haptic = rememberHaptic()
    Box(modifier.fillMaxWidth().background(RC.Bg).topLine(RC.Border).navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(84.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            Tab.entries.forEach { tab ->
                val active = tab == selected
                val color by animateColorAsState(if (active) RC.TextPrimary else RC.TextTertiary, label = "navColor")
                val scale by animateFloatAsState(if (active) 1.12f else 1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow), label = "navScale")
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .semantics { this.selected = active }
                        .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { haptic.tick(); onSelect(tab) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (tab == Tab.Create) {
                        Box(
                            Modifier.size(width = 52.dp, height = 36.dp).graphicsLayer { scaleX = scale; scaleY = scale }
                                .clip(RoundedCornerShape(12.dp)).background(RC.Accent),
                            contentAlignment = Alignment.Center,
                        ) { LIcon(Lucide.Plus, "Create", tint = androidx.compose.ui.graphics.Color.White, size = 22.dp, strokeWidth = 2.4f) }
                    } else {
                        LIcon(tab.icon, null, tint = color, size = 24.dp, strokeWidth = if (active) 2.2f else 1.7f, modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale })
                    }
                    androidx.compose.foundation.layout.Spacer(Modifier.height(5.dp))
                    Text(tab.label, style = RCType.NavLabel, color = color)
                }
            }
        }
    }
}
