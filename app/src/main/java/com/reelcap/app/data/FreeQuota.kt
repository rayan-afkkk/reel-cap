package com.reelcap.app.data

import android.content.Context
import com.reelcap.app.update.Live
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The free plan: a few new videos in any 7 days (3 unless ota/live.json says otherwise). Each new
 * video counts when it's imported, even if it's deleted later. Pro has no limit.
 */
@Singleton
class FreeQuota @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("free_plan", Context.MODE_PRIVATE)
    private val _uses = MutableStateFlow(load())
    /** When each recent free video was made (epoch ms). */
    val uses: StateFlow<List<Long>> = _uses.asStateFlow()

    val perWeek: Int get() = Live.current.free.perWeek

    fun left(uses: List<Long> = _uses.value, now: Long = System.currentTimeMillis()): Int =
        freeLeft(uses, perWeek, now)

    /** When the next free video comes back, or null if one is free now. */
    fun nextAt(uses: List<Long> = _uses.value, now: Long = System.currentTimeMillis()): Long? =
        nextFreeAt(uses, perWeek, now)

    @Synchronized
    fun take(now: Long = System.currentTimeMillis()) {
        val next = (recent(_uses.value, now) + now).takeLast(100)
        _uses.value = next
        prefs.edit().putString(KEY, next.joinToString(",")).apply()
    }

    /**
     * Puts back the free video used for a project made at [madeAt], for one Edio can't edit (it has music).
     * It never got captions, so it shouldn't cost one.
     */
    @Synchronized
    fun giveBack(madeAt: Long) {
        val use = closestUse(_uses.value, madeAt) ?: return
        val next = _uses.value - use
        _uses.value = next
        prefs.edit().putString(KEY, next.joinToString(",")).apply()
    }

    private fun load(): List<Long> =
        prefs.getString(KEY, null).orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.sorted()

    companion object {
        private const val KEY = "uses"
        const val WEEK_MS = 7L * 24 * 60 * 60 * 1000

        /** The use that paid for a project made at [madeAt]: both are written within moments of each other. */
        fun closestUse(uses: List<Long>, madeAt: Long): Long? =
            uses.minByOrNull { kotlin.math.abs(it - madeAt) }?.takeIf { kotlin.math.abs(it - madeAt) < 2 * 60 * 1000 }

        /** Uses inside the last 7 days. A use dated in the future (clock moved back) still counts. */
        fun recent(uses: List<Long>, now: Long): List<Long> = uses.filter { it > now - WEEK_MS }

        fun freeLeft(uses: List<Long>, perWeek: Int, now: Long): Int = (perWeek - recent(uses, now).size).coerceAtLeast(0)

        fun nextFreeAt(uses: List<Long>, perWeek: Int, now: Long): Long? {
            val r = recent(uses, now).sorted()
            if (r.size < perWeek) return null
            // The oldest use that has to expire before one is free again.
            return r.getOrNull(r.size - perWeek)?.plus(WEEK_MS)
        }
    }
}
