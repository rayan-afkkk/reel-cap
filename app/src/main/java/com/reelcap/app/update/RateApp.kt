package com.reelcap.app.update

import android.app.Activity
import android.content.Context
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.google.android.play.core.review.ReviewManagerFactory
import com.reelcap.app.analytics.Analytics

/**
 * Google Play's own rating card, shown now and then right after a reel is finished ([LiveConfig.Rating]).
 * Play has the last word on whether it appears, never says what was tapped, and doesn't allow a question
 * of our own ("Do you like Edio?") before it.
 */
object RateApp {
    private const val DAY_MS = 86_400_000L

    private fun notes(context: Context) = context.applicationContext.getSharedPreferences("rate", Context.MODE_PRIVATE)

    fun due(r: LiveConfig.Rating, reels: Int, askedAt: Long, now: Long): Boolean =
        r.on && reels >= r.reels && (askedAt == 0L || now - askedAt !in 0 until r.days * DAY_MS)

    /** A finished export; [file] keeps the same one from counting twice. */
    fun reelDone(context: Context, file: String) {
        val n = notes(context)
        if (n.getString("last", null) != file) n.edit().putString("last", file).putInt("reels", n.getInt("reels", 0) + 1).apply()
    }

    fun askIfDue(activity: Activity?) {
        // Only people who got Edio from Google Play can rate it there.
        if (activity == null || !AppUpdater.fromPlay) return
        val n = notes(activity)
        if (!due(Live.current.rating, n.getInt("reels", 0), n.getLong("asked", 0L), System.currentTimeMillis())) return
        runCatching {
            val play = ReviewManagerFactory.create(activity)
            play.requestReviewFlow().addOnSuccessListener { card ->
                // They may have gone off to share the reel meanwhile: it can wait for the next one.
                val here = (activity as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true
                if (!here || activity.isFinishing) return@addOnSuccessListener
                n.edit().putLong("asked", System.currentTimeMillis()).apply()
                runCatching { play.launchReviewFlow(activity, card) }
                Analytics.event("rating_card")
            }
        }
    }
}
