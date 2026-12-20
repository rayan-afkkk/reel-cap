import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Release signing comes from keystore.properties (local) or environment variables (CI secrets).
// When neither is present the release build falls back to the debug key so it still installs.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(key: String, env: String): String? =
    keystoreProps.getProperty(key) ?: System.getenv(env)?.takeIf { it.isNotBlank() }

// The Firebase project behind the AI chat, from app/google-services.json (Firebase console download).
// Read here instead of with the Google Services plugin; without the file the chat stays switched off.
@Suppress("UNCHECKED_CAST")
fun readFirebase(f: File): Map<String, String> {
    if (!f.exists()) return emptyMap()
    val root = groovy.json.JsonSlurper().parse(f) as Map<String, Any?>
    val projectId = (root["project_info"] as? Map<String, Any?>)?.get("project_id") as? String ?: return emptyMap()
    val client = (root["client"] as? List<Map<String, Any?>>)?.firstOrNull { c ->
        val info = (c["client_info"] as? Map<String, Any?>)?.get("android_client_info") as? Map<String, Any?>
        info?.get("package_name") == "com.reelcap.app"
    } ?: return emptyMap()
    val appId = (client["client_info"] as? Map<String, Any?>)?.get("mobilesdk_app_id") as? String ?: return emptyMap()
    val key = ((client["api_key"] as? List<Map<String, Any?>>)?.firstOrNull())?.get("current_key") as? String ?: return emptyMap()
    return mapOf("appId" to appId, "apiKey" to key, "projectId" to projectId)
}
val firebase = readFirebase(rootProject.file("app/google-services.json"))

android {
    namespace = "com.reelcap.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.reelcap.app"
        minSdk = 26
        targetSdk = 36
        // CI passes its run number, so every build has a higher code than the last (Play needs that).
        versionCode = (System.getenv("VERSION_CODE")?.takeIf { it.isNotBlank() } ?: "1").toInt()
        // A release tag like v1.2.0 sets the name people see; otherwise 1.0.0.
        versionName = System.getenv("VERSION_NAME")?.trim()?.removePrefix("v")?.takeIf { it.isNotBlank() } ?: "1.0.0"
        // Test tools (paywall skip, debug launch extras): on for debug and preview, never in release.
        buildConfigField("boolean", "TEST_TOOLS", "false")
        // Anonymous usage for the owner's dashboard. The PostHog project key is public (it can only send
        // events), so it may live in gradle.properties; POSTHOG_KEY in the environment wins.
        val posthogKey = System.getenv("POSTHOG_KEY")?.takeIf { it.isNotBlank() } ?: (project.findProperty("posthogKey") as String?).orEmpty()
        val posthogHost = System.getenv("POSTHOG_HOST")?.takeIf { it.isNotBlank() } ?: (project.findProperty("posthogHost") as String?) ?: "https://us.i.posthog.com"
        buildConfigField("String", "POSTHOG_KEY", "\"${posthogKey.trim()}\"")
        buildConfigField("String", "POSTHOG_HOST", "\"${posthogHost.trim()}\"")
        // CI screenshot builds must not send anything.
        buildConfigField("boolean", "CLOUD_ANALYTICS_OFF", (System.getenv("NO_CLOUD_ANALYTICS") == "1").toString())
        // Firebase (AI chat). Its API key only names the project; App Check is what guards it.
        buildConfigField("String", "FIREBASE_APP_ID", "\"${firebase["appId"].orEmpty()}\"")
        buildConfigField("String", "FIREBASE_API_KEY", "\"${firebase["apiKey"].orEmpty()}\"")
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"${firebase["projectId"].orEmpty()}\"")

        ndk {
            // -Pabis=x86_64 overrides the ABIs (the CI screenshot job runs on an x86_64 emulator).
            val abiOverride = (project.findProperty("abis") as String?).orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
            abiFilters += abiOverride.ifEmpty { listOf("arm64-v8a", "armeabi-v7a") }
        }
        externalNativeBuild {
            cmake {
                cppFlags += listOf("-std=c++17")
                arguments += listOf("-DANDROID_STL=c++_shared")
            }
        }
    }

    signingConfigs {
        // Fixed debug key (committed on purpose, debug-only, not secret) so every CI debug APK has the
        // same signature and installs as an update over the previous one.
        getByName("debug") {
            storeFile = file("ci-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        val storeFilePath = signingValue("storeFile", "RELEASE_KEYSTORE_PATH")
        if (storeFilePath != null) {
            create("release") {
                storeFile = file(storeFilePath)
                storePassword = signingValue("storePassword", "RELEASE_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "RELEASE_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            buildConfigField("boolean", "TEST_TOOLS", "true")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            // Native crash reports in Play Console show function names (the symbols ride inside the AAB).
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
        }
        // Optimised like release (R8, no debuggable overhead) so it plays as smoothly as the real app,
        // but keeps the test tools and installs next to the debug build.
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            buildConfigField("boolean", "TEST_TOOLS", "true")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.media3.common.util.UnstableApi",
        )
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        resources.excludes += setOf("/META-INF/LICENSE*", "/META-INF/NOTICE*", "/META-INF/DEPENDENCIES")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.effect)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.ui.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.haze)
    implementation(libs.billing.ktx)
    implementation(libs.tflite)
    implementation(libs.mlkit.face)
    implementation(libs.onnxruntime)
    implementation(libs.commons.compress)
    implementation(libs.play.app.update)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.ai)
    implementation(libs.firebase.appcheck.playintegrity)
    implementation(libs.firebase.appcheck.debug)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
}
