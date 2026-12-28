package com.reelcap.app.caption

import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Motion-graphic detection against real speech: word timings from a 24 s creator interview
 * (production timeline, then "100 grand a video ... now 1.5 million a video"), as the
 * bundled engine transcribes it at two quality levels.
 */
class GraphicDetectorTest {

    private fun w(t: String, a: Long, b: Long) = Word(t, a, b)

    private val interviewBalanced = listOf(
            w("We", 150, 180),
            w("work", 180, 450),
            w("on", 450, 600),
            w("videos", 600, 1060),
            w("probably", 1060, 1700),
            w("three", 1700, 1900),
            w("or", 1900, 1980),
            w("four", 1980, 2140),
            w("months", 2140, 2460),
            w("in", 2460, 2560),
            w("advance,", 2560, 3220),
            w("but", 3220, 3360),
            w("before", 3360, 3760),
            w("that,", 3760, 4000),
            w("like,", 4000, 4340),
            w("they're", 4340, 4740),
            w("saying", 4740, 5080),
            w("ideation,", 5080, 5680),
            w("where", 5680, 5890),
            w("we", 5890, 5970),
            w("brainstorm", 5970, 6460),
            w("what", 6460, 6520),
            w("they", 6520, 6630),
            w("are", 6630, 6870),
            w("for", 6870, 7080),
            w("a", 7080, 7220),
            w("month", 7220, 7420),
            w("or", 7420, 7520),
            w("two.", 7520, 8000),
            w("So", 8000, 8180),
            w("from", 8180, 8340),
            w("start", 8340, 8630),
            w("to", 8630, 8740),
            w("when", 8740, 8970),
            w("they", 8970, 9200),
            w("get", 9200, 9430),
            w("uploaded,", 9430, 10000),
            w("it's", 10000, 10180),
            w("probably", 10180, 10560),
            w("like", 10560, 10750),
            w("one", 10750, 10870),
            w("to", 10870, 10970),
            w("two", 10970, 11220),
            w("months", 11220, 11490),
            w("coming", 11490, 12000),
            w("up", 12000, 12000),
            w("with", 12000, 12000),
            w("the", 12000, 12000),
            w("idea,", 12000, 12000),
            w("three", 12000, 12300),
            w("to", 12300, 12420),
            w("four", 12420, 12660),
            w("months", 12660, 13020),
            w("working", 13020, 13440),
            w("on", 13440, 13560),
            w("the", 13560, 13860),
            w("idea,", 13860, 14140),
            w("and", 14140, 14350),
            w("then", 14350, 14630),
            w("a", 14630, 14700),
            w("couple", 14700, 15220),
            w("weeks", 15220, 15490),
            w("filming,", 15490, 16000),
            w("and", 16000, 16190),
            w("then", 16190, 16440),
            w("like", 16440, 16690),
            w("three", 16690, 17010),
            w("weeks", 17010, 17330),
            w("editing.", 17330, 18000),
            w("So", 18000, 18110),
            w("probably", 18110, 18490),
            w("five", 18490, 18690),
            w("months", 18690, 19000),
            w("from", 19000, 19220),
            w("start", 19220, 19450),
            w("to", 19450, 19650),
            w("finish.", 19650, 20000),
            w("Two", 20000, 20180),
            w("years", 20180, 20320),
            w("ago,", 20320, 20510),
            w("we", 20510, 20590),
            w("were", 20590, 20750),
            w("spending", 20750, 21060),
            w("100", 21060, 21430),
            w("grand", 21430, 21610),
            w("of", 21610, 21690),
            w("video,", 21690, 22000),
            w("now", 22000, 22180),
            w("we're", 22180, 22480),
            w("spending", 22480, 22960),
            w("probably", 22960, 23490),
            w("1.5", 23490, 24000),
            w("million", 24000, 24000),
            w("of", 24000, 24000),
            w("video.", 24000, 24000)
    )

    private val interviewAccurate = listOf(
            w("We", 130, 180),
            w("work", 180, 400),
            w("on", 400, 530),
            w("videos", 530, 940),
            w("probably", 940, 1490),
            w("three", 1490, 1860),
            w("or", 1860, 2000),
            w("four", 2000, 2160),
            w("months", 2160, 2510),
            w("in", 2510, 2610),
            w("advance,", 2610, 3220),
            w("but", 3220, 3360),
            w("before", 3360, 3760),
            w("that", 3760, 4000),
            w("like", 4000, 4240),
            w("there's", 4240, 5040),
            w("an", 5040, 5120),
            w("ideation", 5120, 5600),
            w("where", 5600, 5880),
            w("we", 5880, 5990),
            w("brainstorm", 5990, 6560),
            w("what", 6560, 6780),
            w("they", 6780, 7030),
            w("are", 7030, 7170),
            w("for", 7170, 7390),
            w("a", 7390, 7460),
            w("month", 7460, 7710),
            w("or", 7710, 7780),
            w("two", 7780, 7950),
            w("so", 7950, 8060),
            w("from", 8060, 8280),
            w("start", 8280, 8550),
            w("to", 8550, 8680),
            w("when", 8680, 8890),
            w("they", 8890, 9110),
            w("get", 9110, 9280),
            w("uploaded", 9280, 9840),
            w("it's", 9840, 10080),
            w("probably", 10080, 10560),
            w("like", 10560, 10800),
            w("one", 10800, 10980),
            w("to", 10980, 11100),
            w("two", 11100, 11280),
            w("months", 11280, 11700),
            w("coming", 11700, 12000),
            w("up", 12000, 12120),
            w("with", 12120, 12360),
            w("the", 12360, 12540),
            w("idea", 12540, 12790),
            w("three", 12790, 13060),
            w("to", 13060, 13090),
            w("four", 13090, 13250),
            w("months", 13250, 13520),
            w("working", 13520, 13840),
            w("on", 13840, 13960),
            w("the", 13960, 14080),
            w("idea", 14080, 14340),
            w("and", 14340, 14530),
            w("then", 14530, 14790),
            w("a", 14790, 14850),
            w("couple", 14850, 15240),
            w("weeks", 15240, 15560),
            w("filming", 15560, 16010),
            w("and", 16010, 16200),
            w("then", 16200, 16540),
            w("like", 16540, 16710),
            w("three", 16710, 17030),
            w("weeks", 17030, 17360),
            w("editing", 17360, 17810),
            w("so", 17810, 17940),
            w("probably", 17940, 18510),
            w("five", 18510, 18750),
            w("months", 18750, 19200),
            w("from", 19200, 19390),
            w("start", 19390, 19630),
            w("to", 19630, 19720),
            w("finish.", 19720, 20160),
            w("Two", 20160, 20270),
            w("years", 20270, 20460),
            w("ago", 20460, 20630),
            w("we're", 20630, 20750),
            w("spending", 20750, 21060),
            w("a", 21060, 21080),
            w("hundred", 21080, 21340),
            w("grand", 21340, 21530),
            w("a", 21530, 21660),
            w("video", 21660, 21750),
            w("now", 21750, 21920),
            w("we're", 21920, 22070),
            w("spending", 22070, 22420),
            w("probably", 22420, 22880),
            w("1.5", 22880, 23270),
            w("million", 23270, 23580),
            w("a", 23580, 23620),
            w("video.", 23620, 24000)
    )

    private fun check(words: List<Word>) {
        GraphicDetector.DEBUG = true
        val g = GraphicDetector.detect(words)
        GraphicDetector.DEBUG = false
        println(g.joinToString("\n") { "${it.type} @${it.atMs} ${it.durationMs}ms ${it.fromValue}->${it.value} '${it.prefix}|${it.suffix}' '${it.label}' reveal=${it.revealMs}" })

        // The money comparison is the headline graphic.
        val chart = g.firstOrNull { it.type == GraphicType.CHART }
        assertNotNull("spend chart", chart)
        chart!!
        assertEquals(100_000.0, chart.fromValue!!, 0.1)
        assertEquals(1_500_000.0, chart.value, 0.1)
        assertEquals("$", chart.prefix)
        assertEquals("SPEND PER VIDEO", chart.label)
        assertTrue("climbs after it appears", chart.revealMs in 500..2600)
        assertEquals("$100K", GraphicDetector.format(chart.fromValue!!, chart.prefix))
        assertEquals("$1.5M", GraphicDetector.format(chart.value, chart.prefix))

        // Durations from the production timeline.
        val counters = g.filter { it.type == GraphicType.COUNTER }
        fun has(lo: Double?, hi: Double, unit: String) = counters.any { it.fromValue == lo && it.value == hi && it.suffix.trim() == unit }
        assertTrue("3-4 months in advance", counters.any { it.fromValue == 3.0 && it.label == "IN ADVANCE" })
        assertTrue("3-4 months working on the idea", counters.any { it.fromValue == 3.0 && it.label == "WORKING ON THE IDEA" })
        assertTrue("2 weeks filming", counters.any { it.value == 2.0 && it.label == "FILMING" })
        assertTrue("labels stop at the clause", counters.none { it.label.endsWith(" AND") || it.label.contains(" SO ") || it.label.startsWith("START TO WHEN") })
        assertTrue("3 weeks editing", counters.any { it.value == 3.0 && it.suffix.trim() == "WEEKS" && it.label == "EDITING" })
        assertTrue("5 months start to finish", counters.any { it.value == 5.0 && it.label == "START TO FINISH" })
        assertTrue("no graphic for 'two years ago'", g.none { it.value == 2.0 && it.suffix.trim() == "YEARS" })

        // Nothing overlaps, and the chart is not cut short by a counter.
        g.zipWithNext().forEach { (a, b) -> assertTrue("overlap ${a.label}/${b.label}", a.atMs + a.durationMs <= b.atMs) }
        assertTrue(chart.durationMs >= chart.revealMs + 1500)
    }

    @Test fun interview_balanced() = check(interviewBalanced)

    @Test fun interview_accurate() = check(interviewAccurate)

    @Test fun spoken_amounts() {
        val words = "Last year our revenue grew from ten thousand to fifty thousand dollars, and eighty percent of it came from short videos."
            .split(" ").mapIndexed { i, t -> w(t, i * 300L, i * 300L + 250) }
        val g = GraphicDetector.detect(words)
        val chart = g.first { it.type == GraphicType.CHART }
        assertEquals(10_000.0, chart.fromValue!!, 0.1)
        assertEquals(50_000.0, chart.value, 0.1)
        assertEquals("$", chart.prefix)
        assertTrue(g.any { it.type == GraphicType.PERCENT && it.value == 80.0 })
    }

    @Test fun lists_and_steps() {
        val words = "Hey everyone, today I will show you three simple tricks. First, always hook your viewers. Second, add bold captions. Third, cut every pause."
            .split(" ").mapIndexed { i, t -> w(t, i * 520L, i * 520L + 450) }
        val g = GraphicDetector.detect(words)
        assertTrue(g.any { it.type == GraphicType.COUNTER && it.value == 3.0 && it.label == "SIMPLE TRICKS" })
        assertEquals(listOf(1.0, 2.0, 3.0), g.filter { it.type == GraphicType.STEP }.map { it.value })
    }

    @Test fun roman_urdu_amounts() {
        val words = "pehle hum das hazaar kamaate the ab pachas hazaar kamaate hain"
            .split(" ").mapIndexed { i, t -> w(t, i * 300L, i * 300L + 250) }
        val g = GraphicDetector.detect(words)
        val chart = g.first { it.type == GraphicType.CHART }
        assertEquals(10_000.0, chart.fromValue!!, 0.1)
        assertEquals(50_000.0, chart.value, 0.1)
    }

    @Test fun social_rating_compare_and_cta() {
        val words = ("This page hit twenty thousand followers last month. Customers rate it 4.8 out of 5. " +
            "So which is better, renting vs buying? I tested both for a whole year and the answer surprised me. " +
            "If this helped you, follow for more.")
            .split(" ").mapIndexed { i, t -> w(t, i * 400L, i * 400L + 350) }
        val g = GraphicDetector.detect(words)
        val social = g.first { it.type == GraphicType.SOCIAL }
        assertEquals(20_000.0, social.value, 0.1)
        assertEquals("followers", social.label)
        val rating = g.first { it.type == GraphicType.RATING }
        assertEquals(4.8, rating.value, 0.01)
        assertEquals(5.0, rating.fromValue!!, 0.01)
        assertEquals("Renting | Buying", g.first { it.type == GraphicType.COMPARE }.label)
        assertTrue(g.any { it.type == GraphicType.CTA && it.label == "Follow for more" })
    }

    @Test
    fun moneyInRomanUrduIsMoney() {
        fun num(text: String) = GraphicDetector.numberAt(text.split(' ').mapIndexed { i, t -> w(t, i * 300L, i * 300L + 280) }, 0)!!
        num("pachas hazaar rupay kamaye").let { assertEquals("Rs ", it.prefix); assertEquals(50_000.0, it.value, 0.0) }
        num("50 hazaar rupay").let { assertEquals("Rs ", it.prefix); assertEquals(50_000.0, it.value, 0.0) }
        assertTrue(num("80 feesad log").percent)
    }
}
