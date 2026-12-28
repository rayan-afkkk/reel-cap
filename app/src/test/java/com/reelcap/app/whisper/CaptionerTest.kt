package com.reelcap.app.whisper

import com.reelcap.app.audio.AudioDecoder
import com.reelcap.app.data.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class CaptionerTest {
    @Test
    fun wordsMadeUpInSilenceGo() {
        val rate = AudioDecoder.SAMPLE_RATE
        // Singing for two seconds, then nothing, then singing again.
        val pcm = FloatArray(rate * 6) { i -> if (i / rate in 2..3) 0f else 0.2f * sin(i * 0.1f) }
        val words = listOf(Word("one", 200, 900), Word("two", 1000, 1900), Word("thanks", 2300, 3400), Word("three", 4100, 4800), Word("late", 5900, 6400))
        assertEquals(listOf("one", "two", "three", "late"), Captioner.heard(words, pcm).map { it.text })
        assertEquals(emptyList<Word>(), Captioner.heard(words, FloatArray(rate * 6)))
        assertEquals(emptyList<Word>(), Captioner.heard(emptyList(), pcm))
    }

    @Test
    fun theFastEngineRunsOnlyWhereEveryCoreCan() {
        val new = "Features\t: fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics fphp asimdhp cpuid asimdrdm lrcpc dcpop asimddp"
        val old = "Features\t: fp asimd evtstrm aes pmull sha1 sha2 crc32 cpuid"
        assertTrue(Cores.fast("processor\t: 0\n$new\n\nprocessor\t: 1\n$new\n"))
        assertFalse(Cores.fast("processor\t: 0\n$new\n\nprocessor\t: 1\n$old\n"))
        assertFalse(Cores.fast(old))
        assertFalse(Cores.fast(""))
    }
}
