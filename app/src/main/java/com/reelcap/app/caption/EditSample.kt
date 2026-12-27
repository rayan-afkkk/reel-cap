package com.reelcap.app.caption

import com.reelcap.app.data.EditStyle
import com.reelcap.app.data.EditStyles
import com.reelcap.app.data.Effects
import com.reelcap.app.data.Project
import com.reelcap.app.data.TimeMap
import com.reelcap.app.data.Word

/** One short talk edited in each [EditStyle], by the same code that edits a real video, so the styles can be compared before picking one. */
class EditSample private constructor(val project: Project, val timeline: CaptionTimeline) {
    companion object {
        private const val TALK = "I made 50,000 dollars with just my phone. You need three things: a camera, good light and one idea."
        /** Long enough for the last words to stay a moment before it starts over. */
        const val LENGTH_MS = 8200L

        /** The sample in [style] for a [width] by [height] picture, with the speaker's head between [headTop] and [headBottom] of it. */
        fun of(style: EditStyle, width: Int, height: Int, headTop: Float, headBottom: Float): EditSample {
            var at = 250L
            val words = TALK.split(' ').map { w ->
                val end = at + 170 + w.length * 26L
                Word(w, at, end).also { at = end + if (w.endsWith('.')) 420 else if (w.endsWith(',') || w.endsWith(':')) 160 else 40 }
            }
            val base = Project(
                "sample-${style.name}", "Sample", "", 0, 0, LENGTH_MS, words = words, width = width, height = height, autoScenes = false,
                groups = EmphasisDetector.markKeys(CaptionGrouper.group(words, 3)),
                effects = Effects(headTop = headTop, headBottom = headBottom), cutSilences = false, cutFillers = false,
            ).withDerived()
            val p = EditStyles.start(base, style)
            return EditSample(p, CaptionTimeline.of(p, TimeMap(p.keepSegments)))
        }
    }
}
