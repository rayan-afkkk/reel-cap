package com.reelcap.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.reelcap.app.ui.components.ListRow
import com.reelcap.app.ui.components.SubHeader

private data class Library(val name: String, val license: String, val url: String)

private val libraries = listOf(
    Library("whisper.cpp & ggml", "MIT License", "https://github.com/ggml-org/whisper.cpp"),
    Library("OpenAI Whisper models", "MIT License", "https://github.com/openai/whisper"),
    Library("AndroidX, Jetpack Compose & Media3", "Apache License 2.0", "https://developer.android.com/jetpack/androidx"),
    Library("Kotlin & kotlinx", "Apache License 2.0", "https://kotlinlang.org"),
    Library("Dagger Hilt", "Apache License 2.0", "https://dagger.dev/hilt"),
    Library("Coil", "Apache License 2.0", "https://coil-kt.github.io/coil"),
    Library("Google Play Billing Library", "Android SDK License", "https://developer.android.com/google/play/billing"),
    Library("Lucide icons", "ISC License", "https://lucide.dev"),
    Library("Geist", "SIL Open Font License 1.1", "https://vercel.com/font"),
    Library("Montserrat", "SIL Open Font License 1.1", "https://fonts.google.com/specimen/Montserrat"),
    Library("Anton", "SIL Open Font License 1.1", "https://fonts.google.com/specimen/Anton"),
    Library("Bebas Neue", "SIL Open Font License 1.1", "https://fonts.google.com/specimen/Bebas+Neue"),
    Library("Poppins", "SIL Open Font License 1.1", "https://fonts.google.com/specimen/Poppins"),
    Library("Inter", "SIL Open Font License 1.1", "https://fonts.google.com/specimen/Inter"),
    Library("Noto Nastaliq Urdu & Noto Sans Devanagari", "SIL Open Font License 1.1", "https://fonts.google.com/noto"),
)

@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        SubHeader("Open-source licenses", onBack)
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
            items(libraries) { lib ->
                ListRow(null, lib.name, subtitle = lib.license, onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(lib.url))) }
                })
            }
        }
    }
}
