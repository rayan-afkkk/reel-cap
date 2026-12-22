package com.reelcap.app.ui.components

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.reelcap.app.ui.theme.RC

private class DarkBars(val status: Boolean, val nav: Boolean)

private val asks = mutableStateListOf<DarkBars>()

private val round = mutableIntStateOf(0)

/** Puts the icons right again after something outside the app's screens changed them (the system splash does as it leaves). */
fun refreshBarIcons() { round.intValue++ }

/** Says that this screen has something dark behind the status bar and/or the navigation bar, so their icons turn white. */
@Composable
fun DarkBehindBars(status: Boolean, nav: Boolean = false) {
    DisposableEffect(status, nav) {
        val ask = DarkBars(status, nav)
        asks += ask
        onDispose { asks -= ask }
    }
}

/** Sets the bar icons for the newest screen that asked, or for the theme. Used once, around the whole app. */
@Composable
fun BarIcons() {
    val view = LocalView.current
    val window = (LocalContext.current as? Activity)?.window ?: return
    val dark = RC.dark
    val ask = asks.lastOrNull()
    LaunchedEffect(ask, dark, round.intValue) {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark && ask?.status != true
            isAppearanceLightNavigationBars = !dark && ask?.nav != true
        }
    }
}
