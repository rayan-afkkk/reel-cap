package com.reelcap.app.whisper

import com.reelcap.app.data.Word
import org.junit.Assert.assertEquals
import org.junit.Test

class WhisperEngineTest {
    private fun kept(line: String) =
        WhisperEngine.withoutSigns(line.split(" ").filter { it.isNotEmpty() }.mapIndexed { i, w -> Word(w, i * 100L, i * 100L + 90) }).joinToString(" ") { it.text }

    @Test fun notesAboutTheSoundAreNoCaptions() {
        assertEquals("", kept("(Speaks in foreign language)"))
        assertEquals("", kept("(S)"))
        assertEquals("Hello everyone, let's go", kept("Hello everyone, [upbeat music playing]. let's go"))
        assertEquals("one two", kept("(laughs) one (door closes) two"))
    }

    @Test fun whatIsSaidStays() {
        assertEquals("I made 20 (maybe more dollars today and then I went home again", kept("I made 20 (maybe more dollars today and then I went home again"))
        assertEquals("a (b] c", kept("a (b] c"))
        assertEquals("", kept(""))
    }
}
