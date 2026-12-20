# ReelCap

AI captions and quick reel edits, fully on-device. Kotlin + Jetpack Compose, whisper.cpp for speech-to-text, Media3 for playback and export.

## Getting an APK

Every push builds a debug APK on GitHub Actions (`.github/workflows/android.yml`).

1. Open the repo's **Actions** tab and pick the latest **Android build** run.
2. Download the **ReelCap-debug-apk** artifact (a zip containing `app-debug.apk`).
3. Install it on an arm64 or armv7 phone running Android 8.0 or newer.

The debug build installs as `com.reelcap.app.debug`, next to any release build. Sideloaded builds can't buy through Google Play, so the debug paywall has a **Skip paywall (debug build only)** button.

A release APK and AAB are built when the workflow is run manually or a `v*` tag is pushed.

## Release signing

Add these repository secrets (Settings → Secrets and variables → Actions):

| Secret | Value |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | `base64 -w0 release.jks` |
| `RELEASE_KEYSTORE_PASSWORD` | keystore password |
| `RELEASE_KEY_ALIAS` | key alias |
| `RELEASE_KEY_PASSWORD` | key password |

Without them, release builds are signed with the debug key and can't be uploaded to Play.

Locally, put the same values in `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). The file is git-ignored.

## Play Console products

The app is freemium: without Pro, people can make 3 new videos a week (`free.videosPerWeek` in `ota/live.json`). The paywall shows once after onboarding (it can be closed) and again when the free videos run out. Create these products in Play Console. Prices come from Play and are never hardcoded.

| Type | Product ID | Base plan / notes |
|---|---|---|
| Subscription | `reelcap_pro` | base plans `monthly` and `yearly` (an optional free-trial offer on either is shown automatically) |
| Subscription | `edio_ai` | base plan `monthly`: Pro plus the AI chat. Add a free-trial offer and the app shows it |

IDs live in `app/src/main/java/com/reelcap/app/data/BillingConfig.kt`. Purchases only work for builds installed from Play (internal testing track or later) with a licence-tester account.

## Speech models

Whisper models (`ggml-tiny`, `ggml-base`, `ggml-small`, multilingual) are downloaded on first use from Hugging Face into app storage. The default model is chosen during onboarding and can be changed in Settings.

## Building locally

Requires JDK 17, Android SDK 36, NDK and CMake 3.22.1.

```bash
git submodule update --init --recursive
./gradlew assembleDebug
```
