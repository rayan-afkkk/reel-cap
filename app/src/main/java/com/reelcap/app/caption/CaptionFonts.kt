package com.reelcap.app.caption

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.reelcap.app.R
import com.reelcap.app.data.CaptionFont
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Loads and caches caption typefaces (shared by preview and export). */
@Singleton
class CaptionFonts @Inject constructor(@ApplicationContext private val context: Context) {
    private val cache = ConcurrentHashMap<Int, Typeface>()

    private fun load(res: Int): Typeface = cache.getOrPut(res) {
        runCatching { ResourcesCompat.getFont(context, res) }.getOrNull() ?: Typeface.DEFAULT_BOLD
    }

    fun typeface(font: CaptionFont): Typeface = load(
        when (font) {
            CaptionFont.GEIST_BLACK -> R.font.geist_black
            CaptionFont.GEIST -> R.font.geist_semibold
            CaptionFont.MONTSERRAT -> R.font.montserrat_extrabold
            CaptionFont.ANTON -> R.font.anton_regular
            CaptionFont.BEBAS -> R.font.bebas_neue_regular
            CaptionFont.POPPINS -> R.font.poppins_bold
            CaptionFont.INTER -> R.font.inter_black
        }
    )

    val urdu: Typeface get() = load(R.font.noto_nastaliq_urdu_bold)
    val devanagari: Typeface get() = load(R.font.noto_sans_devanagari_bold)
    val hook: Typeface get() = load(R.font.geist_black)
    val watermark: Typeface get() = load(R.font.geist_bold)
    val label: Typeface get() = load(R.font.geist_semibold)
    val body: Typeface get() = load(R.font.geist_medium)
    /** Tall condensed type for section headings and full-screen cards. */
    val display: Typeface get() = load(R.font.anton_regular)

    /** Picks a typeface that can draw [text] (native-script captions fall back to Noto). */
    fun forText(font: CaptionFont, text: String): Typeface = when {
        Transliterator.hasArabicScript(text) -> urdu
        Transliterator.hasDevanagari(text) -> devanagari
        else -> typeface(font)
    }
}
