package com.reelcap.app.ui.navigation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.reelcap.app.ui.components.LocalHapticsEnabled
import com.reelcap.app.ui.editor.EditorScreen
import com.reelcap.app.ui.export.ExportScreen
import com.reelcap.app.ui.newproject.NewProjectScreen
import com.reelcap.app.ui.onboarding.OnboardingScreen
import com.reelcap.app.ui.paywall.PaywallScreen
import com.reelcap.app.ui.tabs.TabsScreen
import com.reelcap.app.ui.theme.RC
import kotlinx.coroutines.flow.StateFlow

/** Opens the system photo picker (video only). Optional template id is applied to the new project. */
val LocalPickVideo = compositionLocalOf<(String?) -> Unit> { {} }

object Routes {
    const val TABS = "tabs"
    const val NEW = "new/{id}"
    const val EDITOR = "editor/{id}"
    const val EXPORT = "export/{id}"
    const val LEGAL = "legal/{doc}"
    const val INSIGHTS = "insights"
    fun legal(doc: com.reelcap.app.ui.settings.LegalDoc) = "legal/${doc.name}"
    fun new(id: String) = "new/$id"
    fun editor(id: String) = "editor/$id"
    fun export(id: String) = "export/$id"
}

@Composable
fun ReelCapRoot(launchRequests: StateFlow<LaunchRequest?>, onLaunchHandled: () -> Unit) {
    val vm: RootViewModel = hiltViewModel()
    val gate by vm.gate.collectAsStateWithLifecycle()
    val haptics by vm.haptics.collectAsStateWithLifecycle()

    CompositionLocalProvider(LocalHapticsEnabled provides haptics) {
        Box(Modifier.fillMaxSize().background(RC.Bg)) {
            AnimatedContent(
                targetState = gate,
                transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(250)) },
                label = "gate",
            ) { g ->
                when (g) {
                    Gate.Loading -> Box(Modifier.fillMaxSize().background(RC.Bg))
                    Gate.Onboarding -> { TrackScreen("Onboarding"); OnboardingScreen(onFinish = vm::finishOnboarding) }
                    Gate.Paywall -> { TrackScreen("Paywall"); PaywallScreen(onClose = null) }
                    Gate.Main -> MainNav(vm, launchRequests, onLaunchHandled)
                }
            }
            com.reelcap.app.ui.update.UpdateOverlay(optionalPrompts = gate == Gate.Main)
        }
    }
}

@Composable
private fun MainNav(vm: RootViewModel, launchRequests: StateFlow<LaunchRequest?>, onLaunchHandled: () -> Unit) {
    val nav = rememberNavController()
    var pendingTemplate by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.createProject(uri, pendingTemplate) { id -> nav.navigate(Routes.new(id)) }
        pendingTemplate = null
    }
    val pick: (String?) -> Unit = { template ->
        pendingTemplate = template
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    }

    val request by launchRequests.collectAsStateWithLifecycle()
    LaunchedEffect(request) {
        when (val r = request) {
            is LaunchRequest.OpenProject -> nav.navigate(if (vm.isReady(r.id)) Routes.editor(r.id) else Routes.new(r.id))
            is LaunchRequest.ImportVideo -> vm.createProject(r.uri, null) { id -> nav.navigate(Routes.new(id)) }
            is LaunchRequest.OpenLatest -> if (r.target == "insights") nav.navigate(Routes.INSIGHTS) else vm.latestProjectId()?.let { id ->
                nav.navigate(
                    when (r.target) {
                        "export" -> Routes.export(id)
                        "new" -> Routes.new(id)
                        else -> Routes.editor(id)
                    },
                )
            }
            null -> return@LaunchedEffect
        }
        onLaunchHandled()
    }

    CompositionLocalProvider(LocalPickVideo provides pick) {
        AppNavHost(nav)
    }
}

@Composable
private fun AppNavHost(nav: NavHostController) {
    val slide = with(LocalDensity.current) { 24.dp.roundToPx() }
    val spec = tween<androidx.compose.ui.unit.IntOffset>(300, easing = FastOutSlowInEasing)
    val fade = tween<Float>(300, easing = FastOutSlowInEasing)
    val idArg = listOf(navArgument("id") { type = NavType.StringType })
    NavHost(
        navController = nav,
        startDestination = Routes.TABS,
        modifier = Modifier.fillMaxSize().background(RC.Bg),
        enterTransition = { fadeIn(fade) + slideInHorizontally(spec) { slide } },
        exitTransition = { fadeOut(fade) + slideOutHorizontally(spec) { -slide } },
        popEnterTransition = { fadeIn(fade) + slideInHorizontally(spec) { -slide } },
        popExitTransition = { fadeOut(fade) + slideOutHorizontally(spec) { slide } },
    ) {
        composable(Routes.TABS) {
            TabsScreen(
                onOpenProject = { p -> nav.navigate(if (p.stage == com.reelcap.app.data.Stage.READY) Routes.editor(p.id) else Routes.new(p.id)) },
                onOpenLegal = { doc -> nav.navigate(Routes.legal(doc)) },
                onOpenInsights = { nav.navigate(Routes.INSIGHTS) },
            )
        }
        composable(Routes.INSIGHTS) {
            TrackScreen("Insights")
            com.reelcap.app.ui.settings.InsightsScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.NEW, arguments = idArg) {
            TrackScreen("Making a reel")
            NewProjectScreen(
                onBack = { nav.popBackStack() },
                onOpenEditor = { id -> nav.navigate(Routes.editor(id)) { popUpTo(Routes.TABS) } },
            )
        }
        composable(Routes.EDITOR, arguments = idArg) {
            TrackScreen("Editor")
            EditorScreen(onBack = { nav.popBackStack() }, onExport = { id -> nav.navigate(Routes.export(id)) })
        }
        composable(Routes.EXPORT, arguments = idArg) {
            TrackScreen("Export")
            ExportScreen(onBack = { nav.popBackStack() }, onHome = { nav.popBackStack(Routes.TABS, inclusive = false) })
        }
        composable(Routes.LEGAL, arguments = listOf(navArgument("doc") { type = NavType.StringType })) { entry ->
            val doc = runCatching { com.reelcap.app.ui.settings.LegalDoc.valueOf(entry.arguments?.getString("doc").orEmpty()) }.getOrDefault(com.reelcap.app.ui.settings.LegalDoc.Privacy)
            TrackScreen(doc.title)
            com.reelcap.app.ui.settings.LegalScreen(doc, onBack = { nav.popBackStack() })
        }
    }
}

/** Counts time on this screen in usage insights while it's showing. */
@Composable
fun TrackScreen(name: String) {
    LaunchedEffect(name) { com.reelcap.app.analytics.Analytics.screen(name) }
}
