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
import androidx.compose.runtime.remember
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

/** Passed to [LocalPickVideo] in place of a template: take the music out of the picked video first. */
const val PICK_REMOVE_MUSIC = "remove-music"

/** Opens the plans (Settings, upgrade buttons). */
val LocalOpenPaywall = compositionLocalOf<() -> Unit> { {} }

/** Free videos left this week, or null with Pro. */
val LocalFreeLeft = compositionLocalOf<Int?> { null }

object Routes {
    const val TABS = "tabs"
    const val NEW = "new/{id}"
    const val EDITOR = "editor/{id}"
    const val EXPORT = "export/{id}"
    const val LEGAL = "legal/{doc}"
    const val USAGE = "usage"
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
                    Gate.Paywall -> { TrackScreen("Paywall"); PaywallScreen(onClose = vm::closeIntroPaywall, closeAfterMs = com.reelcap.app.update.Live.current.ui.paywall.closeMs) }
                    Gate.Main -> MainNav(vm, launchRequests, onLaunchHandled)
                }
            }
            // One pop-up at a time: the usage question first, updates after it, and neither over the plans.
            val plansOpen by vm.plansOpen.collectAsStateWithLifecycle()
            val asked by com.reelcap.app.analytics.CloudAnalytics.asked.collectAsStateWithLifecycle()
            val live by com.reelcap.app.update.Live.config.collectAsStateWithLifecycle()
            val free = gate == Gate.Main && !plansOpen
            com.reelcap.app.ui.update.UpdateOverlay(optionalPrompts = free && asked)
            com.reelcap.app.guard.ChangedAppScreen()
            UsageConsent(active = free && com.reelcap.app.update.AppUpdater.versionCode >= live.minVersionCode)
        }
    }
}

/** Asks once, after onboarding, whether Edio may share anonymous usage. Nothing is sent before a yes. */
@Composable
private fun UsageConsent(active: Boolean) {
    val asked by com.reelcap.app.analytics.CloudAnalytics.asked.collectAsStateWithLifecycle()
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(active, asked) {
        ready = false
        if (active && !asked) { kotlinx.coroutines.delay(900); ready = true }
    }
    com.reelcap.app.ui.components.AppAlert(
        visible = ready && active && !asked,
        title = com.reelcap.app.ui.update.liveText("consent.title", "Help make Edio better?"),
        message = com.reelcap.app.ui.update.liveText(
            "consent.body",
            "Allow Edio to share anonymous usage, like which tools you use and how fast exports run. Never your videos, voice, captions or name. You can change this anytime in Settings.",
        ),
        actions = listOf(
            com.reelcap.app.ui.components.AlertAction("Allow", { com.reelcap.app.analytics.CloudAnalytics.setEnabled(true) }, preferred = true),
            com.reelcap.app.ui.components.AlertAction("Don't allow", { com.reelcap.app.analytics.CloudAnalytics.setEnabled(false) }),
        ),
        onDismiss = { com.reelcap.app.analytics.CloudAnalytics.setEnabled(false) },
        icon = com.reelcap.app.ui.icons.Lucide.ShieldCheck,
    )
}

@Composable
private fun MainNav(vm: RootViewModel, launchRequests: StateFlow<LaunchRequest?>, onLaunchHandled: () -> Unit) {
    val nav = rememberNavController()
    val context = androidx.compose.ui.platform.LocalContext.current
    var pendingTemplate by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val removeMusic = pendingTemplate == PICK_REMOVE_MUSIC
            vm.createProject(uri, pendingTemplate.takeUnless { removeMusic }, removeMusic) { id -> nav.navigate(Routes.new(id)) }
        }
        pendingTemplate = null
    }
    // The plans over everything; a reason says the week's free videos are used up.
    var paywallOpen by rememberSaveable { mutableStateOf(false) }
    var paywallReason by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(paywallOpen) { vm.plansOpen.value = paywallOpen }
    val openPaywall: (String?) -> Unit = { reason -> paywallReason = reason; paywallOpen = true }
    val pick: (String?) -> Unit = { template ->
        val blocked = vm.blockedReason()
        if (blocked != null) openPaywall(blocked)
        else {
            pendingTemplate = template
            // A phone with no gallery or files app has nothing to open: say so instead of closing.
            runCatching { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }.onFailure {
                android.widget.Toast.makeText(context, com.reelcap.app.update.LiveWords.of("Couldn't open your gallery."), android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    val freeLeft by vm.freeLeft.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        DebugNav.paywall.collect { mode ->
            if (mode == null) return@collect
            DebugNav.paywall.value = null
            openPaywall(if (mode == "limit") "You've made your 3 free videos this week. Your next free one is ready Tuesday, 3:40 PM." else null)
        }
    }

    LaunchedEffect(Unit) {
        DebugNav.legal.collect { mode ->
            if (mode == null) return@collect
            DebugNav.legal.value = null
            if (mode == "usage") { nav.navigate(Routes.USAGE); return@collect }
            val doc = com.reelcap.app.ui.settings.LegalDoc.entries.firstOrNull { it.name.equals(mode, true) } ?: com.reelcap.app.ui.settings.LegalDoc.Terms
            nav.navigate(Routes.legal(doc))
        }
    }

    val request by launchRequests.collectAsStateWithLifecycle()
    LaunchedEffect(request) {
        when (val r = request) {
            is LaunchRequest.OpenProject -> {
                val ready = vm.isReady(r.id)
                val here = nav.currentBackStackEntry
                // Already looking at it (also while it exports): a second editor on the same project would fight the first.
                val open = here?.arguments?.getString("id") == r.id && (here.destination.route != Routes.NEW || ready != true)
                when {
                    ready == null -> android.widget.Toast.makeText(context, com.reelcap.app.update.LiveWords.of("This project isn't on your phone anymore."), android.widget.Toast.LENGTH_SHORT).show()
                    open -> Unit
                    else -> nav.navigate(if (ready) Routes.editor(r.id) else Routes.new(r.id)) {
                        // An export under way keeps going under the new screen; anything else is closed.
                        if (here?.destination?.route != Routes.EXPORT) popUpTo(Routes.TABS)
                    }
                }
            }
            is LaunchRequest.ImportVideo -> vm.blockedReason()?.let { openPaywall(it) } ?: vm.createProject(r.uri, null) { id -> nav.navigate(Routes.new(id)) }
            is LaunchRequest.OpenLatest -> vm.latestProjectId()?.let { id ->
                nav.navigate(
                    when (r.target) {
                        "export" -> Routes.export(id)
                        "new" -> Routes.new(id)
                        else -> Routes.editor(id)
                    },
                ) {
                    // One editor per project: a second one on top would leave chat edits to the hidden one.
                    if (r.target == "editor") popUpTo(Routes.TABS)
                }
            }
            null -> return@LaunchedEffect
        }
        onLaunchHandled()
    }

    CompositionLocalProvider(LocalPickVideo provides pick, LocalOpenPaywall provides { openPaywall(null) }, LocalFreeLeft provides freeLeft) {
        Box(Modifier.fillMaxSize()) {
            AppNavHost(nav)
            androidx.compose.animation.AnimatedVisibility(
                visible = paywallOpen,
                enter = fadeIn(tween(250)) + androidx.compose.animation.slideInVertically(tween(300)) { it / 8 },
                exit = fadeOut(tween(200)),
            ) {
                TrackScreen("Paywall")
                PaywallScreen(onClose = { paywallOpen = false }, reason = paywallReason)
            }
        }
    }
}

/** One tap, one step: a second tap while the screen is still moving is ignored, and Home can't be closed by it. */
private fun NavHostController.back() {
    if (currentBackStackEntry?.lifecycle?.currentState == androidx.lifecycle.Lifecycle.State.RESUMED && previousBackStackEntry != null) popBackStack()
}

/** Opens a screen once, however fast its button is tapped. */
private fun NavHostController.open(route: String, options: androidx.navigation.NavOptionsBuilder.() -> Unit = {}) {
    if (currentBackStackEntry?.lifecycle?.currentState == androidx.lifecycle.Lifecycle.State.RESUMED) navigate(route, options)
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
                onOpenProject = { p -> nav.open(if (p.stage == com.reelcap.app.data.Stage.READY) Routes.editor(p.id) else Routes.new(p.id)) },
                onOpenLegal = { doc -> nav.open(Routes.legal(doc)) },
                onOpenUsage = { nav.open(Routes.USAGE) },
            )
        }
        composable(Routes.NEW, arguments = idArg) {
            TrackScreen("Making a reel")
            NewProjectScreen(
                onBack = { nav.back() },
                onOpenEditor = { id -> nav.open(Routes.editor(id)) { popUpTo(Routes.TABS) } },
            )
        }
        composable(Routes.EDITOR, arguments = idArg) {
            TrackScreen("Editor")
            EditorScreen(onBack = { nav.back() }, onExport = { id -> nav.open(Routes.export(id)) })
        }
        composable(Routes.EXPORT, arguments = idArg) {
            TrackScreen("Export")
            ExportScreen(onBack = { nav.back() }, onHome = { nav.popBackStack(Routes.TABS, inclusive = false) })
        }
        composable(Routes.USAGE) {
            TrackScreen("Usage")
            com.reelcap.app.ui.settings.UsageScreen(onBack = { nav.back() })
        }
        composable(Routes.LEGAL, arguments = listOf(navArgument("doc") { type = NavType.StringType })) { entry ->
            val doc = runCatching { com.reelcap.app.ui.settings.LegalDoc.valueOf(entry.arguments?.getString("doc").orEmpty()) }.getOrDefault(com.reelcap.app.ui.settings.LegalDoc.Privacy)
            TrackScreen(doc.title)
            com.reelcap.app.ui.settings.LegalScreen(doc, onBack = { nav.back() })
        }
    }
}

/** Counts time on this screen in usage insights while it's showing. */
@Composable
fun TrackScreen(name: String) {
    LaunchedEffect(name) { com.reelcap.app.analytics.Analytics.screen(name) }
}
