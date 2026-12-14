package com.reelcap.app.ui.tabs

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import dev.chrisbanes.haze.hazeSource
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
fun TabsScreen(onOpenProject: (Project) -> Unit, onOpenLegal: (com.reelcap.app.ui.settings.LegalDoc) -> Unit, onOpenInsights: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    com.reelcap.app.ui.navigation.TrackScreen(tab.name)
    androidx.compose.runtime.LaunchedEffect(Unit) {
        com.reelcap.app.ui.navigation.DebugNav.tab.collect { t ->
            if (t != null) { tab = t; com.reelcap.app.ui.navigation.DebugNav.tab.value = null }
        }
    }
    val pick = LocalPickVideo.current
    val holder = rememberSaveableStateHolder()
    val hazeState = androidx.compose.runtime.remember { dev.chrisbanes.haze.HazeState() }
    Box(Modifier.fillMaxSize().background(RC.Bg)) {
        Box(Modifier.fillMaxSize().hazeSource(hazeState)) {
            AnimatedContent(tab, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) }, label = "tab") { t ->
                holder.SaveableStateProvider(t.name) {
                    when (t) {
                        Tab.Home, Tab.Create -> HomeScreen(onOpenProject = onOpenProject, onOpenTemplates = { tab = Tab.Templates }, onOpenProjects = { tab = Tab.Projects })
                        Tab.Templates -> TemplatesScreen()
                        Tab.Projects -> ProjectsScreen(onOpenProject = onOpenProject)
                        Tab.Settings -> SettingsScreen(onOpenLegal = onOpenLegal, onOpenInsights = onOpenInsights)
                    }
                }
            }
        }
        BottomNav(
            selected = tab,
            onSelect = { t -> if (t == Tab.Create) pick(null) else tab = t },
            hazeState = hazeState,
            modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
        )
    }
}

