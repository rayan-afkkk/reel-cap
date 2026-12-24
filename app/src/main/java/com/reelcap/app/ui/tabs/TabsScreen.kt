package com.reelcap.app.ui.tabs

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import com.reelcap.app.ui.components.Text
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelcap.app.ui.theme.RCType
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.reelcap.app.data.Project
import com.reelcap.app.ui.components.BottomNav
import com.reelcap.app.ui.components.Tab
import com.reelcap.app.ui.home.HomeScreen
import com.reelcap.app.ui.navigation.LocalPickVideo
import com.reelcap.app.ui.projects.ProjectsScreen
import com.reelcap.app.ui.settings.SettingsScreen
import com.reelcap.app.ui.templates.TemplatesScreen
import com.reelcap.app.ui.theme.RC

@Composable
fun TabsScreen(onOpenProject: (Project) -> Unit, onOpenLegal: (com.reelcap.app.ui.settings.LegalDoc) -> Unit, onOpenUsage: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    com.reelcap.app.ui.navigation.TrackScreen(tab.name)
    androidx.compose.runtime.LaunchedEffect(Unit) {
        com.reelcap.app.ui.navigation.DebugNav.tab.collect { t ->
            if (t != null) { tab = t; com.reelcap.app.ui.navigation.DebugNav.tab.value = null }
        }
    }
    val pick = LocalPickVideo.current
    var createOpen by rememberSaveable { mutableStateOf(false) }
    // While Home shows its own Choose video button, the + steps aside.
    var homeAtTop by rememberSaveable { mutableStateOf(true) }
    val canRemoveMusic = com.reelcap.app.update.Live.current.flags.musicRemoval
    androidx.compose.runtime.LaunchedEffect(Unit) {
        com.reelcap.app.ui.navigation.DebugNav.createMenu.collect { if (it) { createOpen = true; com.reelcap.app.ui.navigation.DebugNav.createMenu.value = false } }
    }
    // Back returns to Home before it leaves the app.
    androidx.activity.compose.BackHandler(enabled = tab != Tab.Home && !createOpen) { tab = Tab.Home }
    val holder = rememberSaveableStateHolder()
    Box(Modifier.fillMaxSize().background(RC.Bg)) {
        Box(Modifier.fillMaxSize()) {
            AnimatedContent(tab, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) }, label = "tab") { t ->
                holder.SaveableStateProvider(t.name) {
                    when (t) {
                        Tab.Home, Tab.Create -> HomeScreen(onOpenProject = onOpenProject, onOpenTemplates = { tab = Tab.Templates }, onOpenProjects = { tab = Tab.Projects }, onAtTop = { homeAtTop = it })
                        Tab.Templates -> TemplatesScreen()
                        Tab.Projects -> ProjectsScreen(onOpenProject = onOpenProject)
                        Tab.Settings -> SettingsScreen(onOpenLegal = onOpenLegal, onOpenUsage = onOpenUsage)
                    }
                }
            }
        }
        CreateMenuScrim(createOpen) { createOpen = false }
        BottomNav(
            selected = tab,
            onSelect = { t ->
                when {
                    t != Tab.Create -> { createOpen = false; tab = t }
                    canRemoveMusic -> createOpen = !createOpen
                    else -> pick(null)
                }
            },
            modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
            createOpen = createOpen,
            showCreate = tab != Tab.Home || !homeAtTop || createOpen,
        )
        CreateMenu(
            open = createOpen,
            onEdit = { createOpen = false; pick(null) },
            onRemoveMusic = { createOpen = false; pick(com.reelcap.app.ui.navigation.PICK_REMOVE_MUSIC) },
            onClose = { createOpen = false },
            modifier = Modifier.align(androidx.compose.ui.Alignment.BottomEnd),
        )
    }
}


/** Dims the screen behind the + menu; a tap outside closes it. */
@Composable
private fun CreateMenuScrim(open: Boolean, onClose: () -> Unit) {
    androidx.compose.animation.AnimatedVisibility(open, enter = fadeIn(tween(180)), exit = fadeOut(tween(160))) {
        Box(
            Modifier.fillMaxSize()
                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = if (RC.dark) 0.5f else 0.22f))
                .clickable(androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = onClose),
        )
    }
}

/**
 * The + menu: a small card that grows out of the + button with the two ways to start,
 * editing a video or taking the music out of one.
 */
@Composable
private fun CreateMenu(open: Boolean, onEdit: () -> Unit, onRemoveMusic: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    if (open) androidx.activity.compose.BackHandler(onBack = onClose)
    val origin = androidx.compose.ui.graphics.TransformOrigin(0.88f, 1f)
    androidx.compose.animation.AnimatedVisibility(
        open,
        modifier = modifier,
        enter = fadeIn(tween(160)) + androidx.compose.animation.scaleIn(
            androidx.compose.animation.core.spring(dampingRatio = 0.72f, stiffness = 520f), initialScale = 0.6f, transformOrigin = origin,
        ),
        exit = fadeOut(tween(120)) + androidx.compose.animation.scaleOut(tween(140), targetScale = 0.8f, transformOrigin = origin),
    ) {
        Column(
            Modifier.navigationBarsPadding().padding(bottom = com.reelcap.app.ui.components.NavBarGap + com.reelcap.app.ui.components.NavBarHeight + 10.dp, end = com.reelcap.app.ui.components.NavBarSide),
            horizontalAlignment = androidx.compose.ui.Alignment.End,
        ) {
            val shape = com.reelcap.app.ui.theme.SmoothCorners(24.dp)
            Column(
                Modifier.width(332.dp)
                    .shadow(24.dp, shape, ambientColor = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.18f), spotColor = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.3f))
                    .clip(shape).background(RC.Card)
                    .border(1.dp, RC.Border, shape)
                    .padding(8.dp),
            ) {
                CreateOption(com.reelcap.app.ui.icons.Lucide.Clapperboard, "Edit a video", "Captions, cuts, pop-ups and AI edits", onEdit)
                Box(Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(1.dp).background(RC.Divider))
                CreateOption(com.reelcap.app.ui.icons.Lucide.AudioLines, "Remove music", "Keep your voice, take the music out", onRemoveMusic)
            }
            // A little point under the card, aimed at the +.
            Box(
                Modifier.padding(end = (com.reelcap.app.ui.components.NavPlusSize - 16.dp) / 2).size(16.dp)
                    .graphicsLayer { rotationZ = 45f; translationY = -8.dp.toPx() }
                    .background(RC.Card),
            )
        }
    }
}

@Composable
private fun CreateOption(icon: com.reelcap.app.ui.icons.LucideIcon, title: String, subtitle: String, onClick: () -> Unit) {
    val haptic = com.reelcap.app.ui.components.rememberHaptic()
    Row(
        Modifier.fillMaxWidth().clip(com.reelcap.app.ui.theme.SmoothCorners(16.dp))
            .clickable { haptic.tick(); onClick() }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(androidx.compose.foundation.shape.CircleShape).background(RC.AccentTint), contentAlignment = androidx.compose.ui.Alignment.Center) {
            com.reelcap.app.ui.icons.LIcon(icon, null, tint = RC.Accent, size = 21.dp)
        }
        Column(Modifier.padding(start = 14.dp).weight(1f)) {
            Text(title, style = RCType.BodyRow.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = RC.TextPrimary)
            Text(subtitle, style = RCType.Meta.copy(fontSize = 12.5.sp), color = RC.TextSecondary)
        }
        com.reelcap.app.ui.icons.LIcon(com.reelcap.app.ui.icons.Lucide.ChevronRight, null, tint = RC.TextTertiary, size = 17.dp)
    }
}
