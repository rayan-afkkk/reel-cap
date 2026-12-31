package com.reelcap.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.reelcap.app.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelcap.app.data.BillingConfig
import com.reelcap.app.ui.components.SubHeader
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.bottomLine
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType

enum class LegalDoc(val title: String) { Privacy("Privacy Policy"), Terms("Terms of Use") }

private data class Library(val name: String, val license: String, val url: String)

private val libraries = listOf(
    Library("whisper.cpp & ggml", "MIT License", "https://github.com/ggml-org/whisper.cpp"),
    Library("Whisper speech models", "MIT License", "https://github.com/openai/whisper"),
    Library("Silero voice activity detector", "MIT License", "https://github.com/snakers4/silero-vad"),
    Library("AndroidX, Jetpack Compose & Media3", "Apache License 2.0", "https://developer.android.com/jetpack/androidx"),
    Library("Kotlin & kotlinx", "Apache License 2.0", "https://kotlinlang.org"),
    Library("Dagger Hilt", "Apache License 2.0", "https://dagger.dev/hilt"),
    Library("Coil", "Apache License 2.0", "https://coil-kt.github.io/coil"),
    Library("TensorFlow Lite", "Apache License 2.0", "https://www.tensorflow.org/lite"),
    Library("YAMNet sound classifier", "Apache License 2.0", "https://github.com/tensorflow/models/tree/master/research/audioset/yamnet"),
    Library("ML Kit Face Detection", "ML Kit Terms of Service", "https://developers.google.com/ml-kit/terms"),
    Library("PP-Matting person cut-out, by the PaddleSeg authors", "Apache License 2.0", "https://github.com/PaddlePaddle/PaddleSeg"),
    Library("Ultimate Vocal Remover (UVR) voice separation, by Anjok07 and aufr33", "MIT License", "https://github.com/Anjok07/ultimatevocalremovergui"),
    Library("Roman-Urdu-Parl spellings", "Apache License 2.0", "https://huggingface.co/datasets/Mavkif/Roman-Urdu-Parl-split"),
    Library("ONNX Runtime", "MIT License", "https://onnxruntime.ai"),
    Library("Google Play Billing Library", "Android SDK License", "https://developer.android.com/google/play/billing"),
    Library("Google Play In-App Updates", "Android SDK License", "https://developer.android.com/guide/playcore/in-app-updates"),
    Library("Google Play In-App Review", "Android SDK License", "https://developer.android.com/guide/playcore/in-app-review"),
    Library("Lucide icons", "ISC License", "https://lucide.dev"),
    Library("Geist", "SIL Open Font License 1.1", "https://vercel.com/font"),
    Library("Montserrat", "SIL Open Font License 1.1", "https://fonts.google.com/specimen/Montserrat"),
    Library("Anton", "SIL Open Font License 1.1", "https://fonts.google.com/specimen/Anton"),
    Library("Bebas Neue", "SIL Open Font License 1.1", "https://fonts.google.com/specimen/Bebas+Neue"),
    Library("Poppins", "SIL Open Font License 1.1", "https://fonts.google.com/specimen/Poppins"),
    Library("Inter", "SIL Open Font License 1.1", "https://fonts.google.com/specimen/Inter"),
    Library("Noto Nastaliq Urdu & Noto Sans Devanagari", "SIL Open Font License 1.1", "https://fonts.google.com/noto"),
)

internal const val UPDATED = "31 December 2026"

internal val privacy = listOf(
    "The short version" to "Edio edits your videos on your phone. We have no accounts, no servers that receive your videos, and no ads. Your videos, captions and projects never leave your device unless you share or export them yourself. The one exception is the optional AI chat on the AI plan, explained below.",
    "What stays on your device" to "Videos and photos you pick, the audio we turn into captions, your transcripts, projects, B-roll and exported reels. All of it is stored in the app's private storage or in your gallery when you export. Uninstalling the app removes everything except videos you exported to your gallery.",
    "Captions are made on your phone" to "Speech-to-text runs entirely on your device. During setup the app downloads its caption engine files once from a public file host. That request contains no personal data, only the file being downloaded, plus the standard technical information any web request carries (such as your IP address), which the host may log under its own policy.",
    "AI chat (AI plan, beta)" to "Only if you use the AI chat: each request you type, the numbered text transcript of that video and a short summary of its current edit are sent through Edio's server (hosted on Vercel), which passes them to Google's Gemini service to work out the edit and keeps none of it. A random ID made by the app and Google Play's receipt for your AI plan go with them, to check the plan and its limits. Edio's server only keeps a count of how many requests and scenes a subscription has used, under a scrambled purchase ID (not your name or email) and stored with PostHog, so the monthly limit is the same on all your phones. Your video, sound and images are never sent; about a picture you attach, only its number, its shape and whether it is a photo or a logo are told. Google processes this under its Gemini API terms. Not using the chat means nothing is sent.",
    "Purchases" to "Subscriptions are handled by Google Play. We never see your card or payment details. The app only checks with Google Play whether you have an active purchase.",
    "Permissions" to "Photos and videos: only the items you pick, to edit them. Notifications: to show progress while a reel is processing or exporting. Nothing else.",
    "Sound and face checks" to "To keep Edio for voice videos, the app checks a video's sound for music before editing it. Camera follow finds where your face is in the frame so it can keep you framed. Both run on your phone; nothing is uploaded.",
    "Updates" to "Edio checks for a newer version and reads a small public settings file (from Edio's website or GitHub) so features and caption styles can be updated without a new install. These checks send nothing about you or your videos. Store installs are updated through Google Play.",
    "Music removal" to "If you choose Remove music, Edio separates your voice from the music on your phone and keeps just the voice. The first time, it downloads the separation files once (about 30 MB) from Hugging Face, a public file host; no video or sound is sent anywhere.",
    "Backgrounds" to "If you change the background behind you, or have yourself put in front of a scene, your phone finds you in the picture and makes the new video itself. The first time, it downloads the file for this once (about 36 MB) from Hugging Face, a public file host (older versions: from Google's public file storage); no video or picture is sent anywhere.",
    "Usage insights" to "The app keeps simple usage stats on your phone: time on each screen, which tools you use, how smoothly screens run, how long captioning and exports take, and crash notes. They stay on your phone to help find slow screens and crashes, and are deleted when you uninstall Edio.",
    "Anonymous usage sharing" to "To find what to improve, Edio sends anonymous usage events to our analytics provider, PostHog: which screens and tools are used and for how long, how smoothly the app runs, how long captioning and exports take, crash notes, onboarding answers, and paywall and purchase steps (never card details). Each event carries a random install ID, the app version, phone model, Android version and language. It never includes your videos, sound, captions, name, email or contacts, and there is no account. PostHog may see your IP address to estimate your country. Edio asks before sharing anything: it stays off unless you tap Allow, and you can change your answer anytime in Settings → Share anonymous usage. If you say no, events waiting on your phone are deleted and nothing is sent.",
    "Advertising and tracking" to "None. Edio has no ads, does not track you across other apps or websites, and does not build a profile about you.",
    "Children" to "Edio is not directed at children under 13 and does not knowingly collect information from anyone.",
    "Changes" to "If this policy changes, the new version will appear in the app with a new date at the top.",
    "Contact" to "Questions about privacy: ${BillingConfig.SUPPORT_EMAIL}",
)

internal val terms = listOf(
    "Agreement" to "By using Edio you agree to these terms. If you do not agree, please do not use the app.",
    "Plans" to "Edio is free to use for a set number of new videos each week, shown in the app. Edio Pro (a monthly or yearly subscription) removes that limit. The AI plan (monthly) includes Pro and the AI chat. Prices are shown in the app before you buy and are charged by Google Play.",
    "Renewal and cancellation" to "Subscriptions renew automatically at the end of each period unless cancelled at least 24 hours before. You can cancel anytime in Google Play → Payments & subscriptions. If a free trial is offered, you are charged when it ends unless you cancel before. Refunds follow Google Play's refund policy.",
    "Your content" to "You own the videos you edit and the reels you export. Edio claims no rights over them. You are responsible for having the rights to the footage, photos and voices you use.",
    "Acceptable use" to "Don't use Edio to create content that is illegal, infringes others' rights, or harms people. Don't reverse-engineer or resell the app.",
    "AI chat (beta)" to "The AI plan includes a set number of chat edits each month, shown in the app; unused edits don't carry over. The chat is in beta: its edits can be wrong, it needs an internet connection, and it may change or be removed. Undo reverses any chat edit.",
    "Automatic features" to "Captions, cuts, zooms, graphics and B-roll placement are generated automatically and can contain mistakes. Please review your reel before publishing it.",
    "No warranty" to "The app is provided as is. We work hard to keep it reliable but cannot guarantee it will be error-free or always available.",
    "Liability" to "To the extent the law allows, Edio is not liable for indirect or consequential losses, or for lost content. Keep copies of footage that matters to you.",
    "Changes" to "We may update these terms. Continuing to use the app after an update means you accept the new terms.",
    "Contact" to BillingConfig.SUPPORT_EMAIL,
)

@Composable
fun LegalScreen(doc: LegalDoc, onBack: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().background(RC.Bg).statusBarsPadding()) {
        SubHeader(doc.title, onBack)
        Column(Modifier.fillMaxSize().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)) {
            // Newer text sent over the air replaces the built-in one, once it is complete.
            val live by com.reelcap.app.update.Live.config.collectAsStateWithLifecycle()
            val sent = live.legal?.let { l -> l.usable(if (doc == LegalDoc.Privacy) l.privacy else l.terms) }?.map { it.title to it.body }
            val updated = live.legal?.updated?.trim()?.takeIf { sent != null && it.isNotEmpty() } ?: UPDATED
            Text("Last updated $updated", style = RCType.Meta, color = RC.TextTertiary)
            VSpacer(14.dp)
            (sent ?: if (doc == LegalDoc.Privacy) privacy else terms).forEach { (h, body) ->
                Text(h, style = RCType.CardTitle.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold))
                VSpacer(4.dp)
                Text(body, style = RCType.Body.copy(lineHeight = 21.sp), color = RC.TextOnCard)
                VSpacer(16.dp)
            }
            // Credits for the open-source projects, only at the very end of the Privacy Policy.
            if (doc == LegalDoc.Privacy) {
                VSpacer(12.dp)
                Text("Open-source licenses", style = RCType.SubTitle.copy(fontSize = 19.sp, fontWeight = FontWeight.ExtraBold))
                VSpacer(4.dp)
                Text("Edio is built with these open-source projects. Thank you to everyone who made them.", style = RCType.Meta)
                VSpacer(12.dp)
                Column(Modifier.fillMaxWidth()) {
                    libraries.forEachIndexed { i, lib ->
                        Row(
                            Modifier.fillMaxWidth()
                                .pressScale(scaleTo = 0.99f) { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(lib.url))) } }
                                .then(if (i < libraries.lastIndex) Modifier.bottomLine(RC.Border) else Modifier)
                                .padding(vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(lib.name, style = RCType.BodyRow.copy(fontSize = 14.sp))
                                Text(lib.license, style = RCType.Meta.copy(fontSize = 12.sp))
                            }
                            LIcon(Lucide.ExternalLink, null, tint = RC.TextTertiary, size = 15.dp)
                        }
                    }
                }
            }
            VSpacer(28.dp)
            Box(Modifier.fillMaxWidth())
        }
    }
}
