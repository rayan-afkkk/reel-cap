package com.reelcap.app.data

import java.security.MessageDigest

/**
 * The code Google Play's reviewers type in Settings to see the paid features. The app and the public
 * live file only ever hold its SHA-256 (made by scripts/review-code.py), never the code.
 */
object ReviewCode {
    /** What was typed, without spaces, dashes and capitals mattering. */
    fun clean(typed: String): String = typed.uppercase(java.util.Locale.US).filter { it in 'A'..'Z' || it in '0'..'9' }

    fun hash(typed: String): String =
        MessageDigest.getInstance("SHA-256").digest(clean(typed).toByteArray()).joinToString("") { "%02x".format(it) }

    /** True when [typed] is the code behind [liveHash]. A blank or broken hash lets nobody in. */
    fun opens(typed: String?, liveHash: String): Boolean {
        val want = liveHash.trim().lowercase()
        if (typed.isNullOrBlank() || want.length != 64) return false
        return hash(typed) == want
    }
}
