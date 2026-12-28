package com.reelcap.app.whisper

import com.reelcap.app.data.Language
import org.junit.Assert.assertEquals
import org.junit.Test

class CaptionSetupTest {
    private val ready = ModelState.Ready(1)
    private val loading = ModelState.Downloading(0.5f, 1, 2)
    private fun model(language: Language, vararg states: Pair<WhisperModel, ModelState>, room: Boolean = true) =
        CaptionSetup.of(language, WhisperModel.BASE, mapOf(*states), room)

    @Test fun otherLanguagesUseThePickedQuality() {
        assertEquals(CaptionSetup(WhisperModel.BASE, ModelState.NotDownloaded), model(Language.ENGLISH, WhisperModel.SMALL to ready))
        assertEquals(CaptionSetup(WhisperModel.BASE, ModelState.NotDownloaded), model(Language.AUTO))
        assertEquals(CaptionSetup(WhisperModel.BASE, ready), model(Language.ENGLISH, WhisperModel.BASE to ready))
    }

    @Test fun urduAsksOnlyForTheAccurateOne() {
        assertEquals(CaptionSetup(WhisperModel.SMALL, ready), model(Language.URDU, WhisperModel.SMALL to ready))
        assertEquals(CaptionSetup(WhisperModel.SMALL, loading), model(Language.HINDI, WhisperModel.SMALL to loading, WhisperModel.BASE to ready))
        assertEquals(CaptionSetup(WhisperModel.SMALL, ModelState.NotDownloaded), model(Language.URDU))
    }

    @Test fun thePickedOneStandsInWhenItMust() {
        // Written with the one that is there, so nothing to ask for.
        assertEquals(CaptionSetup(WhisperModel.BASE, ready), model(Language.URDU, WhisperModel.BASE to ready))
        assertEquals(CaptionSetup(WhisperModel.BASE, loading), model(Language.URDU, WhisperModel.BASE to loading))
        assertEquals(CaptionSetup(WhisperModel.BASE, ModelState.NotDownloaded), model(Language.URDU, WhisperModel.SMALL to ready, room = false))
    }
}
