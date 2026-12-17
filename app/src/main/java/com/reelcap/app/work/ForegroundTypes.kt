package com.reelcap.app.work

import android.content.pm.ServiceInfo
import android.os.Build

/** Which kind of foreground work a long job is, as Android and Google Play require it to be declared. */
object ForegroundTypes {
    /** Captioning and music removal transform the person's own video: "media processing" on Android 15+. */
    val mediaProcessing: Int
        get() = if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC

    /** Downloading the caption and smart-edit engine files. */
    const val download: Int = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
}
