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

    override fun onCreate() {
        super.onCreate()
        com.reelcap.app.analytics.Analytics.init(this)
        com.reelcap.app.update.Live.init(this)
        com.reelcap.app.update.AppUpdater.init(this)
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
