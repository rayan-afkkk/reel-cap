package com.reelcap.app

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.animation.doOnEnd
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.reelcap.app.data.EntitlementRepository
import com.reelcap.app.data.SettingsRepository
import com.reelcap.app.ui.navigation.LaunchRequest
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

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { !settings.settings.value.loaded || !entitlements.resolved.value }
        splash.setOnExitAnimationListener { provider ->
            val icon: View = provider.iconView
            val set = AnimatorSet().apply {
                playTogether(
                    ObjectAnimator.ofFloat(icon, View.SCALE_X, 1f, 1.25f),
                    ObjectAnimator.ofFloat(icon, View.SCALE_Y, 1f, 1.25f),
                    ObjectAnimator.ofFloat(provider.view, View.ALPHA, 1f, 0f),
                )
                duration = 320
                doOnEnd { provider.remove() }
            }
            set.start()
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        handleIntent(intent)
        setContent {
            ReelCapTheme {
                ReelCapRoot(launchRequests = launchRequests, onLaunchHandled = { launchRequests.value = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        intent.getStringExtra(EXTRA_PROJECT_ID)?.let {
            launchRequests.value = LaunchRequest.OpenProject(it)
            return
        }
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("video/") == true) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
            if (uri != null) launchRequests.value = LaunchRequest.ImportVideo(uri)
        }
    }

    companion object {
        const val EXTRA_PROJECT_ID = "project_id"
    }
}
