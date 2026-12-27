package com.reelcap.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentCallbacks2
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.reelcap.app.whisper.WhisperEngine
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class ReelCapApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var whisper: WhisperEngine
    @Inject lateinit var entitlements: dagger.Lazy<com.reelcap.app.data.EntitlementRepository>

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    private val guardScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default + com.reelcap.app.analytics.Analytics.coroutineErrors)

    override fun onCreate() {
        super.onCreate()
        // State that screens read must exist before the first one is drawn. Made later, by the first live
        // config arriving on another thread while that screen is being built, reading it crashes.
        com.reelcap.app.update.LiveWords.set(emptyMap())
        com.reelcap.app.ui.theme.RC.dark
        com.reelcap.app.analytics.Analytics.init(this)
        com.reelcap.app.update.Live.init(this)
        com.reelcap.app.update.AppUpdater.init(this)
        com.reelcap.app.guard.AppGuard.init(this, guardScope)
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStart(owner: androidx.lifecycle.LifecycleOwner) {
                com.reelcap.app.analytics.Analytics.onForeground()
                com.reelcap.app.update.Live.refresh()
                com.reelcap.app.update.AppUpdater.checkIfDue()
                entitlements.get().refreshOnForeground()
            }
            override fun onStop(owner: androidx.lifecycle.LifecycleOwner) = com.reelcap.app.analytics.Analytics.onBackground()
        })
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_PROCESSING, "Captioning", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_DOWNLOADS, "Setup", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_READY, "Reel ready", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When a video has been captioned and is ready to edit"
                enableLights(true)
                lightColor = getColor(R.color.rc_accent)
            },
        )
        // Smart edit's download (about 1.1 GB) and its memory cache are gone from the app: free the space.
        Thread {
            java.io.File(filesDir, "models").listFiles { f -> f.name.startsWith("smart-edit") }?.forEach { it.delete() }
            java.io.File(cacheDir, "smart").deleteRecursively()
            // Half-made exports from a run that was closed midway can be as big as the video itself.
            val dayAgo = System.currentTimeMillis() - 24 * 60 * 60_000L
            java.io.File(cacheDir, "export").listFiles { f -> f.lastModified() < dayAgo }?.forEach { it.deleteRecursively() }
            // Light copies of videos nobody opened for two weeks; opening one makes a new copy.
            java.io.File(cacheDir, "preview").listFiles { f -> f.lastModified() < dayAgo - 13 * 86_400_000L }?.forEach { it.delete() }
        }.start()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE) whisper.release()
    }

    companion object {
        const val CHANNEL_PROCESSING = "processing"
        const val CHANNEL_DOWNLOADS = "downloads"
        const val CHANNEL_READY = "ready"
    }
}
