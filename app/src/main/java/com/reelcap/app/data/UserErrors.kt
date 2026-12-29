package com.reelcap.app.data

import android.system.ErrnoException
import android.system.OsConstants

/** A failure whose message was written for the person using the app, so it can be shown as is. */
class UserFacingException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Turns exceptions into short messages a person can act on, instead of raw system text. */
object UserErrors {
    const val NOT_A_VIDEO = "This file isn't a video Edio can read. Try a different video."
    const val CANT_PLAY = "Your phone can't play this kind of video, so Edio can't edit it. Save it as a normal MP4 (1080p) in your camera or gallery app, then pick that one."

    /** Trying the same video again can't help with these: only another video can. */
    val needsAnotherVideo = setOf(NOT_A_VIDEO, CANT_PLAY)

    fun message(e: Throwable, fallback: String): String = when {
        e is UserFacingException -> e.message ?: fallback
        isNoSpace(e) -> "Your phone is out of storage. Free up some space and try again."
        e is OutOfMemoryError -> "Your phone ran out of memory. Close other apps and try again."
        causes(e).any { it is SecurityException } -> "Edio lost access to this file. Pick it again from your gallery."
        causes(e).any { it is java.io.FileNotFoundException } -> "That file was moved or deleted. Pick it again."
        else -> fallback
    }

    fun isNoSpace(e: Throwable): Boolean = causes(e).any { t ->
        (t is ErrnoException && t.errno == OsConstants.ENOSPC) ||
            t.message.orEmpty().let { it.contains("ENOSPC") || it.contains("No space left", ignoreCase = true) }
    }

    private fun causes(e: Throwable): Sequence<Throwable> = generateSequence(e) { t -> t.cause?.takeIf { it !== t } }.take(8)
}
