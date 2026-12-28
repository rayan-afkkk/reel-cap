package com.reelcap.app.whisper

import com.reelcap.app.data.Language

/** The caption engine a video is waiting for, and how far its one-time download is. */
data class CaptionSetup(val model: WhisperModel, val state: ModelState) {
    companion object {
        /**
         * [picked] is the quality from Settings. Urdu and Hindi are written by the accurate engine on a phone with [room]
         * for it (see [Captioner]), so there the picked one is asked for only when it has to stand in.
         */
        fun of(language: Language, picked: WhisperModel, states: Map<WhisperModel, ModelState>, room: Boolean): CaptionSetup {
            val own = CaptionSetup(picked, states[picked] ?: ModelState.NotDownloaded)
            if (!room || !Language.twoScripts(language)) return own
            val accurate = CaptionSetup(WhisperModel.SMALL, states[WhisperModel.SMALL] ?: ModelState.NotDownloaded)
            return when {
                accurate.state is ModelState.Ready || accurate.state is ModelState.Downloading -> accurate
                own.state is ModelState.NotDownloaded -> accurate
                else -> own
            }
        }
    }
}
