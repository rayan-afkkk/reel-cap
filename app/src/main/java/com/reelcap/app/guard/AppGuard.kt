package com.reelcap.app.guard

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Debug
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.BuildConfig
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.update.Live
import com.reelcap.app.update.LiveConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.security.MessageDigest

/**
 * Notices a copy of Edio that isn't the one from the store: opened up for debugging, or changed and
 * signed again with someone else's key. Such a copy shows a page that points to Google Play instead
 * of the app. Test builds are left alone, and flags.guard in ota/live.json switches the whole thing off.
 */
object AppGuard {
    private val _changed = MutableStateFlow(false)
    val changed: StateFlow<Boolean> = _changed.asStateFlow()

    fun init(context: Context, scope: CoroutineScope) {
        if (BuildConfig.TEST_TOOLS) return
        scope.launch { Live.config.collect { _changed.value = isChanged(context, it) } }
    }

    private fun isChanged(context: Context, live: LiveConfig): Boolean {
        if (!live.flags.guard) return false
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) return true
        if (Debug.isDebuggerConnected()) return true
        // The store signs Edio with its own key, so the real fingerprint is set over the air (never guessed here).
        // A fingerprint that can't be read counts as fine: a real user must never be locked out by a phone's quirk.
        val mine = signers(context)
        return mine.isNotEmpty() && !allowed(live.signers, mine)
    }

    /** True when nothing usable is listed, or one of [mine] is on the list. */
    internal fun allowed(listed: List<String>, mine: Collection<String>): Boolean {
        val ok = listed.map { s -> s.filter { it.isLetterOrDigit() }.lowercase() }.filter { it.length == 64 }
        return ok.isEmpty() || mine.any { it in ok }
    }

    @Suppress("DEPRECATION")
    private fun signers(context: Context): List<String> = runCatching {
        val pm = context.packageManager
        val certs = if (Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            if (info?.hasMultipleSigners() == true) info.apkContentsSigners else info?.signingCertificateHistory
        } else {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures
        }
        certs.orEmpty().map { c -> MessageDigest.getInstance("SHA-256").digest(c.toByteArray()).joinToString("") { "%02x".format(it) } }
    }.getOrDefault(emptyList())
}

/** Covers the app when this copy was changed; the way out is the real one on Google Play. */
@Composable
fun ChangedAppScreen() {
    val changed by AppGuard.changed.collectAsStateWithLifecycle()
    if (!changed) return
    val context = LocalContext.current
    BackHandler { }
    Column(
        Modifier.fillMaxSize().background(RC.Bg).statusBarsPadding().navigationBarsPadding().padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("This isn't the real Edio", style = RCType.ScreenTitle, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        VSpacer(10.dp)
        Text(
            "This copy of the app was changed by someone else, so it may not be safe. Get Edio from Google Play to keep going.",
            style = RCType.Body, color = RC.TextSecondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
        VSpacer(24.dp)
        PrimaryButton("Open Google Play", {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.reelcap.app"))) }
        }, Modifier.fillMaxWidth())
    }
}
