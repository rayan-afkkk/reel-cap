package com.reelcap.app.audio

import com.reelcap.app.data.Segment
import com.reelcap.app.data.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

class SpeechMapTest {
    private val rate = AudioDecoder.SAMPLE_RATE

    /** A recording of [ms] with a voice at [talk], over room noise [noiseDb] loud. */
    private fun recording(ms: Int, talk: List<IntRange>, noiseDb: Float = -60f, voiceDb: Float = -18f): FloatArray {
        val rnd = Random(4)
        val noise = 10f.pow(noiseDb / 20) * 1.7f
        val voice = 10f.pow(voiceDb / 20) * 1.4f
        return FloatArray(ms * rate / 1000) { i ->
            val t = i * 1000 / rate
            val on = talk.any { t in it }
            // Four syllables a second, never quite silent in between.
            val swell = 0.45f + 0.55f * abs(sin(2 * PI * 2 * t / 1000.0)).toFloat()
            val s = if (on) voice * swell * (sin(2 * PI * 210 * i / rate) + 0.5 * sin(2 * PI * 640 * i / rate)).toFloat() * 0.7f else 0f
            s + noise * (rnd.nextFloat() * 2 - 1)
        }
    }

    /** What the voice detector says about it: sure of the voice, and running a little over its ends. */
    private fun voice(ms: Int, talk: List<IntRange>): FloatArray =
        FloatArray((ms * rate / 1000 + SpeechMap.STEP - 1) / SpeechMap.STEP) { i ->
            val t = (i * SpeechMap.STEP_MS).toInt()
            if (talk.any { t in it.first - 20..it.last + 40 }) 0.96f else 0.03f
        }

    private val talk = listOf(400..2000, 3200..5000, 5450..7000)

    private fun check(cuts: List<Segment>) {
        assertEquals("$cuts", 4, cuts.size)
        // Every cut is in the quiet, and leaves a little of it on both sides.
        assertTrue("$cuts", cuts[0].startMs == 0L && cuts[0].endMs in 250..399)
        assertTrue("$cuts", cuts[1].startMs in 2050..2220 && cuts[1].endMs in 3050..3190)
        assertTrue("$cuts", cuts[2].startMs in 5050..5220 && cuts[2].endMs in 5300..5440)
        assertTrue("$cuts", cuts[3].startMs in 7200..7450 && cuts[3].endMs >= 9000)
    }

    @Test fun findsThePausesOfAQuietRoom() {
        val pcm = recording(9000, talk)
        check(SpeechMap.of(pcm, voice(9000, talk)).pauses(tight = true))
        check(SpeechMap.of(pcm, null).pauses(tight = true))
    }

    /** The old rule wanted every pause under -40 dB, which a fan or a street never is. */
    @Test fun findsThemOverRoomNoise() {
        for (noise in listOf(-45f, -38f, -32f)) {
            val pcm = recording(9000, talk, noise)
            check(SpeechMap.of(pcm, voice(9000, talk)).pauses(tight = true))
            if (noise < -35f) check(SpeechMap.of(pcm, null).pauses(tight = true))
        }
        // As loud as this only the voice detector can tell. Without it nothing is cut, rather than a word.
        assertTrue(SpeechMap.of(recording(9000, talk, -27f), null).pauses(tight = true).isEmpty())
        check(SpeechMap.of(recording(9000, talk, -27f), voice(9000, talk)).pauses(tight = true))
    }

    /** Someone who talks quietly or far from the phone isn't cut to pieces. */
    @Test fun aQuietVoiceIsNotAPause() {
        for (level in listOf(-42f, -34f)) check(SpeechMap.of(recording(9000, talk, -70f, level), voice(9000, talk)).pauses(tight = true))
    }

    /** The caption engine makes each word last until the next one, right through the pause. */
    @Test fun wordsThatLastThroughAPauseDontHideIt() {
        val words = listOf(
            Word("so", 300, 1100), Word("listen.", 1100, 3180), Word("This", 3180, 4000), Word("matters.", 4000, 5420),
            Word("Every", 5420, 6200), Word("day.", 6200, 9000),
        )
        val map = SpeechMap.of(recording(9000, talk), voice(9000, talk))
        val fitted = map.fit(words)
        assertEquals(words.map { it.text }, fitted.map { it.text })
        assertTrue("$fitted", fitted[1].endMs in 1950..2120 && fitted[3].endMs in 4950..5120 && fitted[5].endMs in 6950..7120)
        assertTrue("$fitted", fitted[0].startMs in 340..420)
        check(map.pauses(tight = true, words = fitted))
        // And the same with the times as they came.
        check(map.pauses(tight = true, words = words))
    }

    /** "listen" was given the start of "This", from after the pause. */
    @Test fun talkingAfterAPauseGoesToTheNextWord() {
        val map = SpeechMap.of(recording(9000, talk), voice(9000, talk))
        val fitted = map.fit(listOf(Word("listen.", 1100, 3500), Word("This", 3500, 4000), Word("matters.", 4000, 5420)))
        assertTrue("$fitted", fitted[0].endMs <= 2120 && fitted[1].startMs in 3140..3260 && fitted[1].endMs == 4000L)
    }

    /** A short word, then a pause, then more of the next word than of this one: it's still said before the pause. */
    @Test fun aShortWordBeforeAPauseStaysThere() {
        val map = SpeechMap.of(recording(9000, talk), voice(9000, talk))
        val fitted = map.fit(listOf(Word("I", 1850, 3600), Word("know.", 3600, 4200)))
        assertTrue("$fitted", fitted[0].startMs == 1850L && fitted[0].endMs <= 2120 && fitted[1].startMs in 3140..3260)
    }

    @Test fun aWordPlacedInThePauseMovesToTheTalking() {
        val map = SpeechMap.of(recording(9000, talk), voice(9000, talk))
        val fitted = map.fit(listOf(Word("one", 1500, 2000), Word("two", 2900, 3150), Word("three", 3150, 3700)))
        assertTrue("$fitted", fitted[1].startMs in 3140..3260 && fitted[1].endMs == fitted[2].startMs && fitted[2].endMs == 3700L)
        fitted.zipWithNext { a, b -> assertTrue("$fitted", a.endMs <= b.startMs && a.endMs - a.startMs >= 40) }
    }

    /** Captions typed by hand over a quiet part stay on screen. */
    @Test fun aCaptionOverSilenceIsKept() {
        val cuts = SpeechMap.of(recording(9000, talk), voice(9000, talk)).pauses(tight = true, words = listOf(Word("Look", 2400, 2700)))
        assertTrue("$cuts", cuts.none { it.startMs < 2700 && it.endMs > 2400 })
    }

    @Test fun aLoudSoundWithNoVoiceIsKept() {
        val pcm = recording(9000, talk)
        for (i in 2300 * 16 until 2900 * 16) pcm[i] = 0.3f * (if (i / 9 % 2 == 0) 1 else -1)
        val cuts = SpeechMap.of(pcm, voice(9000, talk)).pauses(tight = true)
        assertTrue("$cuts", cuts.none { it.startMs < 2800 && it.endMs > 2350 })
    }

    @Test fun strengthCutsMoreOrLess() {
        val gaps = listOf(200..1500, 1790..3000, 3340..4500, 5100..6500)
        val pcm = recording(6600, gaps)
        val counts = listOf(-1f, 0f, 1f).map { SpeechMap.of(pcm, voice(6600, gaps), it).pauses(tight = true, strength = it).size }
        assertTrue("$counts", counts[0] < counts[1] && counts[1] < counts[2])
        assertEquals(1, SpeechMap.of(pcm, voice(6600, gaps)).pauses(tight = false).size)
    }

    @Test fun nothingIsCutWithoutAVoice() {
        assertTrue(SpeechMap.of(FloatArray(0), null).pauses(tight = true).isEmpty())
        assertTrue(SpeechMap.of(FloatArray(rate * 3), null).pauses(tight = true).isEmpty())
        assertTrue(SpeechMap.of(recording(3000, emptyList(), -30f), voice(3000, emptyList())).pauses(tight = true).isEmpty())
        val words = listOf(Word("hi", 0, 400))
        assertEquals(words, SpeechMap.of(FloatArray(rate), null).fit(words))
    }

    @Test
    fun singingCountsAsAVoiceOnceTheMusicIsGone() {
        val rate = AudioDecoder.SAMPLE_RATE
        // Two seconds sung, two of nothing, two sung again. The detector took none of it for talking.
        val pcm = FloatArray(rate * 6) { i -> if (i / rate in 2..3) 0f else 0.2f * kotlin.math.sin(i * 0.15f) }
        val heard = FloatArray((pcm.size + SpeechMap.STEP - 1) / SpeechMap.STEP) { 0.05f }
        assertFalse(SpeechMap.of(pcm, heard.copyOf()).hasSpeech)
        SpeechMap.addSung(heard, pcm)
        val map = SpeechMap.of(pcm, heard)
        assertTrue(map.spoken(500, 1500))
        assertFalse(map.spoken(2400, 3600))
        assertTrue(map.spoken(4500, 5500))
        assertEquals(1, map.pauses(tight = true).size)
    }
}
