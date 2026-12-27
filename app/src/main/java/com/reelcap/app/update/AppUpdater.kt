package com.reelcap.app.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.reelcap.app.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Where a new version comes from: the Play Store, or the app's GitHub releases (test builds). */
enum class UpdateSource { PLAY, GITHUB }

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    /** The check itself didn't get through (no internet): nothing is known about a new version. */
    data object CheckFailed : UpdateState
    data class Available(val versionCode: Int, val versionName: String, val notes: List<String>, val required: Boolean, val source: UpdateSource) : UpdateState
    data class Downloading(val progress: Float, val required: Boolean) : UpdateState
    /** Downloaded: restart (Play) or open the installer (GitHub). */
    data class Ready(val required: Boolean, val source: UpdateSource) : UpdateState
    /** Android needs the user to allow installs from Edio first (test builds). */
    data object NeedsPermission : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Keeps the app itself up to date, from inside the app. Store installs use Google Play's in-app
 * updates. Test builds (installed from CI) download the newest APK for their channel from the repo's
 * "edio-dev" GitHub release and hand it to Android's installer. Live config can make an update
 * required ([LiveConfig.minVersionCode]).
 */
object AppUpdater {
    private const val TAG = "EdioUpdate"
    private const val RELEASE_BASE = "https://github.com/rayan-afkkk/reel-cap/releases/download/edio-dev/"
    private const val PREFS = "updates"

    @Serializable
    data class ReleaseInfo(
        val versionCode: Int,
        val versionName: String = "",
        val notes: List<String> = emptyList(),
        /** Build type → APK file name in the release. */
        val apks: Map<String, String> = emptyMap(),
    )

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.reelcap.app.analytics.Analytics.coroutineErrors)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private lateinit var app: Context
    private var lastCheck = 0L
    private var release: ReleaseInfo? = null
    private var playManager: AppUpdateManager? = null
    private var download: Job? = null

    val versionName: String get() = BuildConfig.VERSION_NAME
    val versionCode: Int get() = BuildConfig.VERSION_CODE

    /** Live config can require at least this build. */
    val updateRequired: Boolean get() = versionCode < Live.current.minVersionCode

    fun init(context: Context) {
        app = context.applicationContext
    }

    val fromPlay: Boolean
        get() = runCatching {
            val pm = app.packageManager
            val installer = if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(app.packageName).installingPackageName
            else @Suppress("DEPRECATION") pm.getInstallerPackageName(app.packageName)
            installer == "com.android.vending"
        }.getOrDefault(false)

    /** Test builds can update themselves from GitHub; store builds only through Play. */
    private val canSelfUpdate: Boolean get() = BuildConfig.BUILD_TYPE != "release"

    /** Checks when the app comes to the front, at most every few hours (live-tunable). */
    fun checkIfDue() {
        if (!::app.isInitialized) return
        val gap = Live.current.tuning.safeUpdateCheckHours * 3_600_000L
        val now = SystemClock.elapsedRealtime()
        if (lastCheck != 0L && now - lastCheck < gap && !updateRequired) return
        check()
    }

    fun check() {
        if (!::app.isInitialized) return
        val s = _state.value
        if (s is UpdateState.Downloading || s is UpdateState.Ready) return
        lastCheck = SystemClock.elapsedRealtime()
        _state.value = UpdateState.Checking
        when {
            fromPlay -> checkPlay()
            canSelfUpdate -> scope.launch { checkGitHub() }
            else -> _state.value = UpdateState.UpToDate
        }
    }

    // ------------------------------------------------------------------------------- Play

    private fun checkPlay() {
        val m = playManager ?: AppUpdateManagerFactory.create(app).also { playManager = it }
        m.appUpdateInfo.addOnSuccessListener { info ->
            when {
                info.installStatus() == InstallStatus.DOWNLOADED -> _state.value = UpdateState.Ready(updateRequired, UpdateSource.PLAY)
                info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE ||
                    info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS ->
                    _state.value = UpdateState.Available(info.availableVersionCode(), "", emptyList(), updateRequired, UpdateSource.PLAY)
                else -> _state.value = UpdateState.UpToDate
            }
        }.addOnFailureListener {
            Log.w(TAG, "Play update check failed", it)
            _state.value = UpdateState.CheckFailed
        }
    }

    private val playListener = InstallStateUpdatedListener { st ->
        when (st.installStatus()) {
            InstallStatus.DOWNLOADING -> {
                val total = st.totalBytesToDownload().coerceAtLeast(1)
                _state.value = UpdateState.Downloading(st.bytesDownloaded().toFloat() / total, updateRequired)
            }
            InstallStatus.DOWNLOADED -> _state.value = UpdateState.Ready(updateRequired, UpdateSource.PLAY)
            // Stopped from Play's own notification: offer it again.
            InstallStatus.CANCELED -> { _state.value = UpdateState.Idle; check() }
            InstallStatus.FAILED -> _state.value = UpdateState.Failed("The update didn't download. Try again later.")
            else -> Unit
        }
    }

    // ------------------------------------------------------------------------------- GitHub (test builds)

    private fun checkGitHub() {
        try {
            val text = get(RELEASE_BASE + "version.json").decodeToString()
            val info = json.decodeFromString(ReleaseInfo.serializer(), text)
            release = info
            val hasApk = info.apks[BuildConfig.BUILD_TYPE] != null
            Log.i(TAG, "Latest test build ${info.versionCode}, this is $versionCode (${BuildConfig.BUILD_TYPE})")
            _state.value = if (hasApk && info.versionCode > versionCode) {
                UpdateState.Available(info.versionCode, info.versionName, info.notes.take(6), updateRequired, UpdateSource.GITHUB)
            } else UpdateState.UpToDate
        } catch (e: Exception) {
            Log.w(TAG, "Update check failed: ${e.message}")
            _state.value = UpdateState.CheckFailed
        }
    }

    private fun get(url: String, onProgress: ((Float) -> Unit)? = null, into: File? = null): ByteArray {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
        }
        try {
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong
            if (into == null) return conn.inputStream.use { it.readBytes() }
            conn.inputStream.use { input ->
                into.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    var done = 0L
                    while (true) {
                        val r = input.read(buf)
                        if (r < 0) break
                        out.write(buf, 0, r)
                        done += r
                        if (total > 0) onProgress?.invoke(done.toFloat() / total)
                    }
                }
            }
            return ByteArray(0)
        } finally {
            conn.disconnect()
        }
    }

    private fun apkFile() = File(app.cacheDir, "updates/edio-update.apk")

    // ------------------------------------------------------------------------------- actions

    /** "Update now". */
    fun start(activity: Activity) {
        val s = _state.value as? UpdateState.Available ?: return
        if (s.source == UpdateSource.PLAY) {
            val m = playManager ?: return
            m.appUpdateInfo.addOnSuccessListener { info ->
                val type = if (s.required && info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)) AppUpdateType.IMMEDIATE else AppUpdateType.FLEXIBLE
                if (type == AppUpdateType.FLEXIBLE) {
                    m.unregisterListener(playListener) // once, however often Update is tapped
                    m.registerListener(playListener)
                }
                runCatching {
                    m.startUpdateFlowForResult(info, activity, AppUpdateOptions.newBuilder(type).build(), REQUEST_CODE)
                }.onFailure { _state.value = UpdateState.Failed("Couldn't start the update.") }
            }.addOnFailureListener { _state.value = UpdateState.Failed("Couldn't reach Google Play. Try again later.") }
            return
        }
        val info = release ?: return
        val name = info.apks[BuildConfig.BUILD_TYPE] ?: return
        if (download?.isActive == true) return
        _state.value = UpdateState.Downloading(0f, s.required)
        download = scope.launch {
            try {
                val f = apkFile().apply { parentFile?.mkdirs(); delete() }
                var last = 0L
                get(RELEASE_BASE + name, into = f, onProgress = { p ->
                    val now = SystemClock.elapsedRealtime()
                    if (now - last > 150) { last = now; _state.value = UpdateState.Downloading(p, s.required) }
                })
                if (!isActive) return@launch
                if (f.length() < 1_000_000) error("Download incomplete")
                _state.value = UpdateState.Ready(s.required, UpdateSource.GITHUB)
                install(activity)
            } catch (e: Exception) {
                Log.w(TAG, "Update download failed", e)
                _state.value = UpdateState.Failed("The update didn't download. Check your internet and try again.")
            }
        }
    }

    /** "Restart" (Play) or "Install" (GitHub): finishes a downloaded update. */
    fun install(activity: Activity) {
        val s = _state.value
        if (s is UpdateState.Ready && s.source == UpdateSource.PLAY) { playManager?.completeUpdate(); return }
        if (Build.VERSION.SDK_INT >= 26 && !app.packageManager.canRequestPackageInstalls()) {
            _state.value = UpdateState.NeedsPermission
            activity.runOnUiThread {
                runCatching {
                    activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}")))
                }
            }
            return
        }
        val f = apkFile()
        if (!f.exists()) { _state.value = UpdateState.Failed("The update file is missing. Try again."); return }
        val uri = androidx.core.content.FileProvider.getUriForFile(app, "${app.packageName}.updates", f)
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        activity.runOnUiThread {
            runCatching { activity.startActivity(intent) }.onFailure { _state.value = UpdateState.Failed("Couldn't open the installer.") }
        }
        _state.value = UpdateState.Ready(updateRequired, UpdateSource.GITHUB)
    }

    /** After coming back from the "allow installs" screen. */
    fun onResume(activity: Activity) {
        if (!::app.isInitialized) return
        if (_state.value == UpdateState.NeedsPermission && Build.VERSION.SDK_INT >= 26 && app.packageManager.canRequestPackageInstalls()) {
            _state.value = UpdateState.Ready(updateRequired, UpdateSource.GITHUB)
            install(activity)
        }
        // A Play update downloaded while the app was away.
        if (fromPlay) playManager?.appUpdateInfo?.addOnSuccessListener { info ->
            if (info.installStatus() == InstallStatus.DOWNLOADED) _state.value = UpdateState.Ready(updateRequired, UpdateSource.PLAY)
        }
    }

    // ------------------------------------------------------------------------------- "Later"

    private fun prefs() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The prompt doesn't come back for this version (Settings still offers it). */
    fun skip(versionCode: Int) = prefs().edit().putInt("skipped", versionCode).apply()
    fun isSkipped(versionCode: Int): Boolean = ::app.isInitialized && prefs().getInt("skipped", 0) >= versionCode

    fun dismissFailure() { if (_state.value is UpdateState.Failed) _state.value = UpdateState.Idle }

    /** Screenshot runs: show a made-up available update. */
    fun debugShow(required: Boolean) {
        _state.value = UpdateState.Available(versionCode + 1, "${versionName.substringBefore('-')} (${versionCode + 1})", listOf("Move captions one by one or all at once", "Remove music from a video"), required, UpdateSource.GITHUB)
    }

    fun debugClear() { _state.value = UpdateState.Idle }

    const val REQUEST_CODE = 4810
}
