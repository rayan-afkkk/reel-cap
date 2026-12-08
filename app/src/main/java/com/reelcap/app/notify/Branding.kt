package com.reelcap.app.notify

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.reelcap.app.R
import java.io.File

/** Every notification gets the brand mark and the recording-red accent (icon tint, progress bar, actions). */
fun NotificationCompat.Builder.branded(context: Context): NotificationCompat.Builder =
    setSmallIcon(R.drawable.ic_notification)
        .setColor(ContextCompat.getColor(context, R.color.rc_accent))

/** A small, decoded-once frame of the video for the notification's large icon and picture. */
fun notificationThumb(file: File): Bitmap? = runCatching {
    if (!file.exists()) return null
    BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 2 })
}.getOrNull()
