package com.reelcap.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.reelcap.app.data.EntitlementRepository
import com.reelcap.app.data.SettingsRepository
import com.reelcap.app.ui.components.Tab
import com.reelcap.app.ui.navigation.DebugNav
import com.reelcap.app.ui.navigation.LaunchRequest
import com.reelcap.app.whisper.WhisperModel
import kotlinx.coroutines.launch
import com.reelcap.app.ui.navigation.ReelCapRoot
import com.reelcap.app.ui.theme.ReelCapTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var entitlements: EntitlementRepository

    private val launchRequests = MutableStateFlow<LaunchRequest?>(null)
    /** Where the splash drew the sticker "e" (window px), while the in-app intro plays. */
    private val intro = MutableStateFlow<android.graphics.RectF?>(null)
    private val introHold = MutableStateFlow(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { !settings.settings.value.loaded || !entitlements.resolved.value }
        splash.setOnExitAnimationListener { provider ->
            // Let the sticker finish flipping in first: handing over mid-flip made it jump.
            val flipLeft = runCatching {
                provider.iconAnimationStartMillis + provider.iconAnimationDurationMillis - android.os.SystemClock.uptimeMillis()
            }.getOrDefault(0L).coerceIn(0L, 900L)
            window.decorView.postDelayed({ handOff(provider, savedInstanceState) }, flipLeft)
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        watchFrames()
        // Theme: the Appearance setting, or the system's night mode for "Auto". A system change
        // recreates the activity, so reading the configuration here is enough.
        val systemDark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        lifecycleScope.launch {
            kotlinx.coroutines.flow.combine(settings.settings, DebugNav.dark) { s, forced ->
                forced ?: when (s.appearance) {
                    com.reelcap.app.data.Appearance.SYSTEM -> systemDark
                    com.reelcap.app.data.Appearance.LIGHT -> false
                    com.reelcap.app.data.Appearance.DARK -> true
                }
            }.collect { com.reelcap.app.ui.theme.RC.dark = it }
        }
        // A new launch acts on what opened it. Coming back (rotation, theme change, the recents list) must not:
        // a shared video would be imported a second time.
        val fromRecents = (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromRecents) handleIntent(intent)
        else savedInstanceState?.let { s ->
            // Something still waiting to open (say, behind onboarding) carries on.
            launchRequests.value = s.getString(PENDING_PROJECT)?.let { LaunchRequest.OpenProject(it) }
                ?: s.getString(PENDING_VIDEO)?.let { LaunchRequest.ImportVideo(Uri.parse(it)) }
        }
        setContent {
            val dark = com.reelcap.app.ui.theme.RC.dark
            androidx.compose.runtime.LaunchedEffect(dark) {
                val t = android.graphics.Color.TRANSPARENT
                val style = if (dark) SystemBarStyle.dark(t) else SystemBarStyle.light(t, t)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
            }
            com.reelcap.app.ui.components.BarIcons()
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                ReelCapTheme {
                    ReelCapRoot(launchRequests = launchRequests, onLaunchHandled = { launchRequests.value = null })
                }
                val introRect = intro.collectAsState().value
                if (introRect != null) com.reelcap.app.ui.splash.StickerIntro(introRect, hold = introHold.collectAsState().value) { intro.value = null }
            }
        }
    }

    /**
     * Hands the sticker "e" over to the in-app intro at exactly the spot the splash drew it, then fades
     * the system splash away over the identical frame underneath.
     */
    private fun handOff(provider: androidx.core.splashscreen.SplashScreenViewProvider, savedInstanceState: Bundle?) {
        val motionOff = android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        val rect = runCatching {
            val icon: View = provider.iconView
            val at = IntArray(2).also { icon.getLocationInWindow(it) }
            android.graphics.RectF(at[0].toFloat(), at[1].toFloat(), (at[0] + icon.width).toFloat(), (at[1] + icon.height).toFloat())
        }.getOrNull()?.takeIf { it.width() > 0f && !motionOff && savedInstanceState == null }
        intro.value = rect
        provider.view.animate().alpha(0f)
            .setStartDelay(if (rect != null) 80 else 0)
            .setDuration(if (rect != null) 140 else 280)
            .withEndAction {
                provider.remove()
                // Removing it sets the bar icons back to the theme's, whatever is on screen.
                com.reelcap.app.ui.components.refreshBarIcons()
            }
            .start()
    }

    override fun onResume() {
        super.onResume()
        com.reelcap.app.update.AppUpdater.onResume(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        when (val r = launchRequests.value) {
            is LaunchRequest.OpenProject -> outState.putString(PENDING_PROJECT, r.id)
            is LaunchRequest.ImportVideo -> outState.putString(PENDING_VIDEO, r.uri.toString())
            else -> Unit
        }
    }

    override fun onDestroy() {
        frameThread?.quitSafely()
        frameThread = null
        super.onDestroy()
    }

    private var frameThread: android.os.HandlerThread? = null

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        // Intents can come from any app; a malformed one must not crash Edio.
        try {
            if (BuildConfig.TEST_TOOLS) handleDebugIntent(intent)
            intent.getStringExtra(EXTRA_PROJECT_ID)?.let {
                launchRequests.value = LaunchRequest.OpenProject(it)
                return
            }
            if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("video/") == true) {
                val uri = androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                if (uri != null) launchRequests.value = LaunchRequest.ImportVideo(uri)
            }
        } catch (e: RuntimeException) {
            com.reelcap.app.analytics.Analytics.error(e, "open intent")
        }
    }

    /**
     * Debug-build launch hooks used by the CI screenshot job, e.g.
     * `am start -n <pkg>/com.reelcap.app.MainActivity --ez debug_unlock true --es debug_tab templates`.
     */
    private fun handleDebugIntent(intent: Intent) {
        val onboardingDone = intent.getBooleanExtra("debug_onboarding_done", false)
        val model = intent.getStringExtra("debug_model")?.let { m -> WhisperModel.entries.firstOrNull { it.name.equals(m, true) } }
        if (onboardingDone || model != null) lifecycleScope.launch {
            if (onboardingDone) settings.setOnboardingDone(true)
            if (model != null) settings.setModel(model)
        }
        intent.getStringExtra("debug_language")?.let { l ->
            com.reelcap.app.data.Language.entries.firstOrNull { it.name.equals(l, true) }?.let { lifecycleScope.launch { settings.setLanguage(it) } }
        }
        if (intent.getBooleanExtra("debug_unlock", false)) entitlements.debugUnlock()
        // "open" shows the plans, "limit" as when the week's free videos are used up.
        intent.getStringExtra("debug_paywall")?.let { DebugNav.paywall.value = it }
        intent.getStringExtra("debug_tab")?.let { name -> Tab.entries.firstOrNull { it.name.equals(name, true) }?.let { DebugNav.tab.value = it } }
        intent.getStringExtra("debug_panel")?.let { DebugNav.panel.value = it }
        intent.getStringExtra("debug_broll")?.let { DebugNav.broll.value = Uri.parse(it) }
        intent.getStringExtra("debug_picture")?.let { DebugNav.picture.value = it }
        intent.getStringExtra("debug_add_clip")?.let { DebugNav.addClip.value = Uri.parse(it) }
        if (intent.hasExtra("debug_step")) DebugNav.onboardingStep.value = intent.getIntExtra("debug_step", 0)
        // Back to what Settings says.
        if (intent.hasExtra("debug_theme_setting")) DebugNav.dark.value = null
        if (intent.hasExtra("debug_dark")) DebugNav.dark.value = intent.getBooleanExtra("debug_dark", false)
        if (intent.hasExtra("debug_close_ideas")) DebugNav.closeIdeas.value = true
        intent.getStringExtra("debug_text")?.let { DebugNav.text.value = it }
        intent.getStringExtra("debug_legal")?.let { DebugNav.legal.value = it }
        if (intent.hasExtra("debug_create_menu")) DebugNav.createMenu.value = true
        when (intent.getStringExtra("debug_consent")) {
            "allow" -> com.reelcap.app.analytics.CloudAnalytics.setEnabled(true)
            "deny" -> com.reelcap.app.analytics.CloudAnalytics.setEnabled(false)
            "reset" -> com.reelcap.app.analytics.CloudAnalytics.resetConsent()
        }
        intent.getStringExtra("debug_chat")?.let { DebugNav.chat.value = it }
        if (intent.hasExtra("debug_chat_models")) DebugNav.chatModels.value = true
        intent.getStringExtra("debug_grade")?.let { DebugNav.grade.value = it }
        intent.getStringExtra("debug_add_graphic")?.let { DebugNav.addGraphic.value = it }
        if (intent.hasExtra("debug_clear_broll")) DebugNav.clearBroll.value = true
        if (intent.hasExtra("debug_follow")) DebugNav.follow.value = true
        if (intent.hasExtra("debug_seek")) DebugNav.seek.value = intent.getIntExtra("debug_seek", 0)
        intent.getStringExtra("debug_place")?.let { DebugNav.place.value = it }
        if (intent.hasExtra("debug_remove_music")) DebugNav.removeMusic.value = true
        if (intent.hasExtra("debug_simple")) {
            val simple = intent.getBooleanExtra("debug_simple", true)
            lifecycleScope.launch { settings.setSimpleEditor(simple) }
        }
        if (intent.hasExtra("debug_clear")) DebugNav.clearSelection.value = true
        if (intent.hasExtra("debug_graphic")) DebugNav.graphic.value = intent.getIntExtra("debug_graphic", 0)
        intent.getStringExtra("debug_auto_broll")?.let { list -> DebugNav.autoBroll.value = list.split(',').map { Uri.parse(it.trim()) } }
        intent.getStringExtra("debug_update")?.let {
            if (it == "off") com.reelcap.app.update.AppUpdater.debugClear() else com.reelcap.app.update.AppUpdater.debugShow(required = it == "required")
        }
        intent.getStringExtra("debug_announce")?.let { title ->
            val live = com.reelcap.app.update.Live.current
            com.reelcap.app.update.Live.override(
                if (title == "off") live.copy(announcement = null, minVersionCode = 0)
                else if (title == "required") live.copy(minVersionCode = BuildConfig.VERSION_CODE + 1)
                else live.copy(announcement = com.reelcap.app.update.LiveConfig.Announcement(id = "debug", title = title, message = "New caption looks just landed in Templates. Tap one to try it on your next reel.")),
            )
        }
        intent.getStringExtra("debug_review_hash")?.let { com.reelcap.app.update.Live.override(com.reelcap.app.update.Live.current.copy(reviewCode = it)) }
        // The editor with and without its light copy of the video, to compare the two on a long one.
        if (intent.hasExtra("debug_smooth")) com.reelcap.app.update.Live.current.let { live ->
            com.reelcap.app.update.Live.override(live.copy(flags = live.flags.copy(smoothPreview = intent.getBooleanExtra("debug_smooth", true))))
        }
        // Pop-up designs the way they arrive in live.json, as base64 (ota/examples/popups.json in screenshot runs).
        intent.getStringExtra("debug_live_popups")?.let { b64 ->
            runCatching {
                val json = String(android.util.Base64.decode(b64, android.util.Base64.DEFAULT))
                val designs = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                    .decodeFromString(com.reelcap.app.update.LiveConfig.serializer(), "{\"popups\":$json}").popups
                com.reelcap.app.update.Live.override(com.reelcap.app.update.Live.current.copy(popups = designs))
                android.util.Log.i("EdioLive", "LIVEPOPUPS ${com.reelcap.app.data.PopupDesigns.all.size}")
            }.onFailure { android.util.Log.w("EdioLive", "Pop-up designs unreadable", it) }
        }
        intent.getStringExtra("debug_live_ui")?.let { mode ->
            val live = com.reelcap.app.update.Live.current
            com.reelcap.app.update.Live.override(
                live.copy(
                    ui = if (mode == "off") com.reelcap.app.update.LiveConfig.Ui() else com.reelcap.app.update.LiveConfig.Ui(
                        accent = "#1F6FEB",
                        text = mapOf("home.title" to "Your edits", "paywall.headline" to "Go viral without the grind", "paywall.subline" to "Unlimited reels, no watermark, all on your phone."),
                        toolOrder = listOf("Captions", "B-roll", "Style"),
                        banners = listOf(com.reelcap.app.update.LiveConfig.Banner("debug", "Music removal is here", "Clean up any clip and keep just your voice.", link = "https://example.com", button = "See how")),
                        words = mapOf("Pick a talking video. Captions, cuts and pop-ups are done for you." to "Any words in the app can change like this, without a new version."),
                        paywall = com.reelcap.app.update.LiveConfig.PaywallUi(highlight = "monthly", badge = "Most loved"),
                    ),
                    // A caption style no build knows, the way it would arrive in live.json.
                    templates = if (mode == "off") emptyList() else runCatching {
                        kotlinx.serialization.json.Json.decodeFromString(
                            com.reelcap.app.update.LiveConfig.serializer(),
                            """{"templates":[{"id":"ice","name":"Ice","style":{"font":"BEBAS","highlightColor":"#7FE7FF","size":"L","look":{"word":"color","outline":0.07,"outlineColor":"#0B2A4A","highlightTo":"#2F8CFF","glow":0.3,"lean":0.18,"pop":1.15}},"sample":"New styles arrive like this","description":"Sent over the air"}]}""",
                        ).templates
                    }.getOrDefault(emptyList()),
                ),
            )
        }
        intent.getStringExtra("debug_intro")?.let { mode ->
            // Replays the splash intro around a 288dp icon box in the middle of the window ("hold" stops on its last frame).
            val m = resources.displayMetrics
            val side = 288f * m.density
            val w = window.decorView.width.takeIf { it > 0 } ?: m.widthPixels
            val h = window.decorView.height.takeIf { it > 0 } ?: m.heightPixels
            intro.value = null
            introHold.value = mode == "hold"
            if (mode != "off") intro.value = android.graphics.RectF((w - side) / 2f, (h - side) / 2f, (w + side) / 2f, (h + side) / 2f)
        }
        intent.getStringExtra("debug_open")?.let { launchRequests.value = LaunchRequest.OpenLatest(it) }
    }

    /** Counts every drawn frame (and the slow ones) for the current screen in usage insights. */
    private fun watchFrames() {
        val thread = android.os.HandlerThread("frames").apply { start() }.also { frameThread = it }
        @Suppress("DEPRECATION")
        val hz = (if (Build.VERSION.SDK_INT >= 30) display?.refreshRate else windowManager.defaultDisplay.refreshRate)?.takeIf { it > 1f } ?: 60f
        val budgetMs = 1000f / hz
        window.addOnFrameMetricsAvailableListener({ _, metrics, _ ->
            val ms = metrics.getMetric(android.view.FrameMetrics.TOTAL_DURATION) / 1_000_000f
            val deadline = if (Build.VERSION.SDK_INT >= 31) metrics.getMetric(android.view.FrameMetrics.DEADLINE) / 1_000_000f else budgetMs
            com.reelcap.app.analytics.Analytics.frame(ms, ms > deadline.coerceAtLeast(4f) * 1.5f)
        }, android.os.Handler(thread.looper))
    }

    companion object {
        const val EXTRA_PROJECT_ID = "project_id"
        private const val PENDING_PROJECT = "pending_project"
        private const val PENDING_VIDEO = "pending_video"
    }
}
