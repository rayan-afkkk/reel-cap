package com.reelcap.app.smart

import com.reelcap.app.caption.CaptionGrouper
import com.reelcap.app.data.Backdrop
import com.reelcap.app.data.BackdropKind
import com.reelcap.app.data.CaptionGroup
import com.reelcap.app.data.CaptionPosition
import com.reelcap.app.data.CaptionSize
import com.reelcap.app.data.CardColors
import com.reelcap.app.data.ColorFilterKind
import com.reelcap.app.data.Corner
import com.reelcap.app.data.CornerBadge
import com.reelcap.app.data.EditStyle
import com.reelcap.app.data.EditStyles
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.SceneKind
import com.reelcap.app.data.Picture
import com.reelcap.app.data.Project
import com.reelcap.app.data.TitleKind
import com.reelcap.app.data.TitleMark
import com.reelcap.app.data.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatPlannerTest {
    @Test fun aClosingEditorDoesNotHideTheOneThatIsOpen() {
        val e = OpenEditors()
        e.open("a"); e.open("a") // opened again while the first was still closing
        e.close("a")
        assertTrue(e.isOpen("a"))
        e.close("a"); e.close("a")
        assertTrue(!e.isOpen("a"))
        e.open("a")
        assertTrue(e.isOpen("a"))
    }


    private fun words(text: String): List<Word> {
        var t = 0L
        return text.split(" ").filter { it.isNotBlank() }.map { w ->
            val word = Word(w, t, t + 280)
            t += if (w.endsWith('.') || w.endsWith('?') || w.endsWith('!')) 760 else 330
            word
        }
    }

    private fun project(text: String = SPEECH): Project {
        val ws = words(text)
        return Project("p", "Test", "", 0, 0, ws.last().endMs + 500, words = ws, groups = CaptionGrouper.group(ws, 3)).withDerived()
    }

    @Test
    fun writesTitlesOverTheHead() {
        val p = project()
        val line = SmartPlanner.lines(p.words)[1]
        val out = ChatPlanner.apply("say|Done\ntitle|${line.index}|label:Step 1;Pick one;colour:The big folder;strike:Two\nend", p)
        val g = out.project.graphics.single { it.isTitle }
        assertEquals(listOf(TitleKind.CHIP, TitleKind.LINE, TitleKind.BIG, TitleKind.LINE), g.rows.map { it.kind })
        assertEquals("Pick one", g.rows[1].text)
        assertEquals(TitleMark.STRIKE, g.rows[3].mark)
        assertTrue(!g.auto && !out.failed)
        // Sent again on the same line, it takes the old one's place.
        val again = ChatPlanner.apply("say|Changed\ntitle|${line.index}|Something else\nend", out.project).project
        assertEquals("Something else", again.graphics.single { it.isTitle }.rows.single().text)
        assertTrue("1 title;" in ChatPlanner.describe(again))
        assertTrue(ChatPlanner.apply("say|Gone\nremove|titles\nend", again).project.graphics.none { it.isTitle })
    }

    @Test
    fun titlesForTheWholeVideoComeAndGo() {
        val on = ChatPlanner.apply("say|Done\ntitles|on\nend", project()).project
        assertTrue(on.autoTitles && on.graphics.any { it.isTitle } && on.graphics.none { it.isPopUp })
        val off = ChatPlanner.apply("say|Done\ntitles|off\nend", on).project
        assertTrue(!off.autoTitles && off.graphics.none { it.isTitle })
        // A pop-up asked for finds room although titles run all through the video.
        val line = SmartPlanner.lines(on.words).first()
        val pop = ChatPlanner.apply("say|Added\npop|${line.index}|Coffee|coffee\nend", on)
        assertTrue(pop.project.graphics.any { it.isPopUp } && pop.project.graphics.any { it.isTitle })
    }

    @Test
    fun aHookIsATitleWhereTitlesRun() {
        val on = ChatPlanner.apply("say|Done\ntitles|on\nend", project()).project
        val out = ChatPlanner.apply("say|Added\nhook|1|Watch this until the end\nend", on).project
        val first = out.graphics.first { it.isTitle }
        assertEquals(listOf("Watch this", "until the end"), first.rows.map { it.text })
        assertTrue(out.graphics.none { it.type == GraphicType.TEXT })
        // Nothing else is over the head at the same time.
        val titles = out.graphics.filter { it.isTitle }
        assertTrue(titles.zipWithNext().all { (a, b) -> a.atMs + a.durationMs <= b.atMs })
        assertTrue(ChatPlanner.apply("say|Gone\nremove|hook\nend", out).project.graphics.none { it.isTitle && !it.auto })
        // Without titles it stays the box it was.
        assertTrue(ChatPlanner.apply("say|Added\nhook|1|Watch this until the end\nend", project()).project.graphics.any { it.type == GraphicType.TEXT })
    }

    @Test
    fun switchesTheEditingStyleByName() {
        val big = ChatPlanner.apply("say|Done\nstyle|creator\nend", project()).project
        assertTrue(big.titlesOn && big.graphics.any { it.isTitle })
        for (name in listOf("popups", "pop-ups", "Pop-ups")) {
            val pop = ChatPlanner.apply("say|Done\nstyle|$name\nend", big).project
            assertTrue(!pop.titlesOn && pop.graphics.none { it.isTitle } && pop.style.templateId == "bold_pop")
        }
    }

    @Test
    fun appliesLooksAndEffects() {
        val p = project()
        val out = ChatPlanner.apply(
            """
            say|Done! Warmer and bigger.
            grade|warm
            size|XL
            place|top
            on|bars
            off|viral
            captions|hormozi
            look|light
            end
            """.trimIndent(),
            p,
        )
        assertEquals("Done! Warmer and bigger.", out.say)
        assertEquals(ColorFilterKind.WARM, out.project.grade.filter)
        // A new caption look keeps the size and spot asked for before it.
        assertEquals(CaptionSize.XL, out.project.style.size)
        assertEquals(CaptionPosition.TOP, out.project.style.position)
        assertTrue(out.project.effects.cinemaBars)
        assertFalse(out.project.effects.viral)
        assertEquals("hormozi", out.project.style.templateId)
        assertTrue(out.changes.isNotEmpty())
    }

    @Test
    fun placesGraphicsOnLinesAsTheUsersOwn() {
        val p = project()
        val out = ChatPlanner.apply(
            """
            say|Added a title, a pop-up and a zoom.
            hook|1|Morning Routine Secrets
            pop|2|Morning Walk|footprints
            zoom|3
            text|4|Part two soon
            cta|5|Follow for part two
            pop|77|Not A Line|lightbulb
            end
            """.trimIndent(),
            p,
        )
        val g = out.project.graphics
        assertTrue(g.all { !it.auto })
        assertEquals(1, g.count { it.label == "Morning Routine Secrets" })
        assertEquals(1, g.count { it.label == "Morning Walk" && it.type == GraphicType.TOPIC })
        assertEquals(1, g.count { it.type == GraphicType.CTA })
        assertTrue(g.none { it.label == "Not A Line" })
        assertEquals(1, out.project.zooms.size)
        assertFalse(out.project.zooms.single().auto)
    }

    @Test
    fun aZoomAskedForTwiceTakesTheFirstOnesPlace() {
        val first = ChatPlanner.apply("say|ok\nzoom|3\nend", project())
        val again = ChatPlanner.apply("say|ok\nzoom|3\nend", first.project)
        assertEquals(1, again.project.zooms.size)
        assertTrue(again.project.zooms.single().scale > first.project.zooms.single().scale)
        assertTrue(again.changes.isNotEmpty())
    }

    @Test
    fun explainerCardsLandWithTheirLooks() {
        val p = project()
        val out = ChatPlanner.apply(
            """
            say|Tutorial cards added.
            heading|1|Morning Routine
            step|2|1|3|Long Walk
            checklist|3|Water;Walk;Reading
            card|4|Part two
            prompt|5|Plan my perfect morning routine
            end
            """.trimIndent(),
            p,
        )
        val g = out.project.graphics
        assertEquals(3, g.single { it.label == "Morning Routine" }.design)
        val step = g.single { it.type == GraphicType.STEP }
        assertEquals(3, step.design); assertEquals(1.0, step.value, 0.0); assertEquals(3.0, step.fromValue!!, 0.0)
        assertEquals(3, g.single { it.type == GraphicType.LIST }.design)
        assertEquals(4, g.single { it.label == "Part two" }.design)
        assertEquals(5, g.single { it.label.startsWith("Plan my") }.design)
        assertEquals(5, out.changes.size)
    }

    @Test
    fun tutorialStyleTurnsListsIntoTicks() {
        val p = project().let { it.copy(graphics = listOf(com.reelcap.app.data.Graphic("l", GraphicType.LIST, 3000, 3000, label = "A\nB\nC"))) }
        assertEquals(3, EditStyles.apply(p, EditStyle.TUTORIAL).graphics.single().design)
    }

    @Test
    fun aNewHookReplacesTheOldOneAndRemoveTakesThingsOut() {
        val first = ChatPlanner.apply("say|ok\nhook|1|First Title Here\nzoom|2\nend", project()).project
        val second = ChatPlanner.apply("say|ok\nhook|1|Second Title Here\nend", first).project
        assertEquals(listOf("Second Title Here"), second.graphics.filter { it.type == GraphicType.TEXT }.map { it.label })
        val cleared = ChatPlanner.apply("say|Removed.\nremove|hook\nremove|zooms\nend", second).project
        assertTrue(cleared.graphics.none { it.type == GraphicType.TEXT })
        assertTrue(cleared.zooms.isEmpty())
    }

    @Test
    fun openingAndEndingScreensAddTimeInsteadOfCoveringTheVideo() {
        val p = project()
        val out = ChatPlanner.apply("say|Added an opening and an ending screen.\nintro|My Morning Routine|Part 1\noutro|Follow for part two\nend", p).project
        assertEquals("My Morning Routine", out.intro?.title)
        assertEquals("Part 1", out.intro?.sub)
        assertEquals("Follow for part two", out.outro?.title)
        assertTrue(out.leadMs > 0 && out.tailMs > 0)
        assertEquals(p.editedDurationMs + out.leadMs + out.tailMs, out.editedDurationMs)
        // Nothing is drawn over the speaker for it.
        assertEquals(p.graphics, out.graphics)
        val cleared = ChatPlanner.apply("say|Removed.\nremove|intro\nremove|outro\nend", out).project
        assertEquals(null, cleared.intro)
        assertEquals(null, cleared.outro)
        assertEquals(p.editedDurationMs, cleared.editedDurationMs)
    }

    @Test
    fun systemPromptFitsTheServerLimit() {
        assertTrue(ChatPlanner.system.length < ChatPlanner.MAX_SYSTEM)
        // Rules sent over the air never push it past the limit.
        val extra = ChatPlanner.system(List(12) { "x".repeat(240) })
        assertTrue(extra.startsWith("You are Edio") && extra.length <= ChatPlanner.MAX_SYSTEM)
    }

    /** Everything at its longest: a 15 minute video, a long chat, long answers, many pictures. */
    @Test
    fun theLongestChatFitsTheServerLimit() {
        val words = List(2600) { Word(if (it % 9 == 8) "something." else "something", it * 340L, it * 340L + 300) }
        val pictures = List(12) { com.reelcap.app.data.Picture("p$it.img", 1600, 1200, false) }
        val p = project().copy(groups = words.chunked(4).mapIndexed { i, w -> CaptionGroup("g$i", w) }, durationMs = 900_000, pictures = pictures)
        val history = List(9) { ChatPlanner.Turn("ask ".repeat(100), "answer ".repeat(100)) }
        val all = ChatPlanner.memory(SmartPlanner.lines(words)) + ChatPlanner.turn("from 0:05 to 0:10 " + "more ".repeat(80), p, history, "brief ".repeat(100), setOf(1, 2, 3))
        assertTrue("${all.size} messages", all.size <= ChatPlanner.MAX_MESSAGES)
        val letters = ChatPlanner.MAX_SYSTEM + all.sumOf { it.text.length }
        assertTrue("$letters letters", letters <= ChatPlanner.MAX_LETTERS)
    }

    @Test
    fun endingScreenWordsInTheSubtitleSlotStillCount() {
        val out = ChatPlanner.apply("I set your ending screen.\n\noutro||follow for part two|Dark Green", project()).project
        assertEquals("follow for part two", out.outro?.title)
        assertEquals("", out.outro?.sub)
        assertEquals(com.reelcap.app.data.CardColors.parse("dark green"), out.outro?.bg)
        assertEquals(com.reelcap.app.data.CardColors.parse("dark green"), com.reelcap.app.data.CardColors.parse("DARK_GREEN"))
        assertEquals(com.reelcap.app.data.CardColors.parse("dark green"), com.reelcap.app.data.CardColors.parse("DarkGreen"))
    }

    @Test
    fun recoloursTheEndingScreen() {
        val p = ChatPlanner.apply("say|Added.\noutro|Follow for more\nend", project()).project
        assertTrue(ChatPlanner.describe(p).contains("ending screen \"Follow for more\" (black)"))
        val blue = ChatPlanner.apply("say|Blue now.\ncardcolor|outro|blue|yellow\nend", p)
        assertEquals(com.reelcap.app.data.CardColors.parse("blue"), blue.project.outro?.bg)
        assertEquals(com.reelcap.app.data.CardColors.parse("yellow"), blue.project.outro?.ink)
        assertEquals("Follow for more", blue.project.outro?.title)
        assertEquals(listOf("Ending screen colour"), blue.changes)
        // New words keep the colour.
        val reworded = ChatPlanner.apply("say|Changed.\noutro|Thanks for watching\nend", blue.project).project
        assertEquals(blue.project.outro?.bg, reworded.outro?.bg)
        // Hex codes work, and light grounds get dark words.
        val hex = ChatPlanner.apply("say|Done.\ncardcolor|intro|#FFFFFF\nend", p).project
        assertEquals(0xFFFFFFFF.toInt(), hex.intro?.bg)
        assertEquals(0xFF111111.toInt(), hex.intro?.textColor)
        // Shades of a named colour work too.
        val green = com.reelcap.app.data.CardColors.parse("green")!!
        val dark = com.reelcap.app.data.CardColors.parse("dark green")!!
        assertTrue(dark != green && (dark and 0xFF00) < (green and 0xFF00))
    }

    @Test
    fun editsThatCantBeMadeAreNotCalledDone() {
        val out = ChatPlanner.apply("say|Done, the screen is purple.\nrecolor|screen|purple\nend", project())
        assertTrue(out.changes.isEmpty())
        assertFalse(out.say.startsWith("Done"))
    }

    @Test
    fun talkOnlyLeavesTheProjectAlone() {
        val p = project()
        val out = ChatPlanner.apply("say|Edio doesn't add music, but I can make your words pop.\nend", p)
        assertEquals(p, out.project)
        assertTrue(out.changes.isEmpty())
        assertTrue(out.say.startsWith("Edio doesn't add music"))
    }

    @Test
    fun stylesChangeTheWholeLook() {
        val p = project()
        val hype = EditStyles.apply(p, EditStyle.HYPE)
        val story = EditStyles.apply(p, EditStyle.STORY)
        assertTrue(hype.effects.viral && hype.effects.punchCuts)
        assertFalse(story.effects.viral)
        assertNotEquals(hype.style.templateId, story.style.templateId)
        assertNotEquals(hype.grade.filter, story.grade.filter)
        // Every style through the chat too.
        EditStyle.entries.forEach { s ->
            val out = ChatPlanner.apply("say|ok\nstyle|${s.name.lowercase()}\nend", p)
            assertEquals(EditStyles.apply(p, s).style, out.project.style)
        }
    }

    @Test
    fun promptKeepsLineNumbersAndFitsLongVideos() {
        val long = (1..140).joinToString(" ") { "This is sentence number $it about building a small online store from home." }
        val p = project(long)
        val lines = SmartPlanner.lines(p.groups.flatMap { it.words })
        val all = ChatPlanner.memory(lines) + ChatPlanner.turn("make it hype", p, listOf(ChatPlanner.Turn("warmer colours", "Done, warmer now.")))
        val text = all.joinToString("\n") { it.text }
        // The server takes 40,000 characters; the rest is left for the chat so far.
        assertTrue(ChatPlanner.weight(ChatPlanner.system + text) < 26_000)
        assertTrue("1: This is sentence" in text)
        assertTrue(all.last().fromUser && "Request: make it hype" in all.last().text)
        assertTrue(all.any { "Request: warmer colours" in it.text })
    }

    private val logo = Picture("logo.png", 600, 200, seeThrough = true)
    private val photo = Picture("photo.jpg", 1080, 1920)

    @Test
    fun theBackgroundBehindTheSpeakerCanBeChanged() {
        val p = project().copy(pictures = listOf(logo, photo))
        fun after(line: String, from: Project = p) = ChatPlanner.apply("say|Done\n$line\nend", from)
        assertEquals(Backdrop(BackdropKind.STUDIO), after("background|remove").project.backdrop)
        assertEquals(Backdrop(BackdropKind.BLUR), after("background|blur").project.backdrop)
        assertEquals(Backdrop(BackdropKind.COLOR, CardColors.parse("red")!!), after("background|red").project.backdrop)
        assertEquals(Backdrop(BackdropKind.PICTURE, file = "photo.jpg"), after("background|picture|2").project.backdrop)
        val red = after("background|red").project
        assertEquals(null, after("background|original", red).project.backdrop)
        assertEquals(Backdrop(BackdropKind.STUDIO), after("remove|background").project.backdrop)
        // Something that isn't a colour changes nothing, and says so.
        assertTrue(after("background|glittery").let { it.failed && it.project.backdrop == null })
        assertTrue("background original" in ChatPlanner.describe(p) && "background red" in ChatPlanner.describe(red))
    }

    @Test
    fun theBackgroundOfOnlyAPartCanBeChanged() {
        val p = project().copy(pictures = listOf(logo, photo))
        val lines = SmartPlanner.lines(p.words)
        val studio = Backdrop(BackdropKind.STUDIO)
        fun after(line: String, from: Project = p) = ChatPlanner.apply("say|Done\n$line\nend", from)
        // One line: from its first word to the next line, and the rest keeps the room.
        val one = after("background|remove|2").project
        assertEquals(null, one.backdrop)
        val part = one.backdropParts.single()
        assertEquals(lines[1].startMs, part.startMs)
        assertEquals(lines[2].startMs, part.endMs)
        assertEquals(studio, part.backdrop)
        // Several, from the first line on, and to the very end.
        assertEquals(0L to lines[2].startMs, after("background|blur|1-2").project.backdropParts.single().let { it.startMs to it.endMs })
        assertEquals(p.durationMs, after("background|blur|${lines[1].index}-${lines.last().index}").project.backdropParts.single().endMs)
        // Times are those of the video as it is cut now.
        listOf("2s-4s", "0:02-0:04", "2-4 seconds", "2s to 4s").forEach { t ->
            val b = after("background|red|$t").project.backdropParts
            assertTrue("$t: $b", b.isNotEmpty() && b.all { it.backdrop?.kind == BackdropKind.COLOR })
            val map = p.timeMap()
            assertEquals(t, 2000.0, map.toEdited(b.first().startMs).toDouble(), 60.0)
            assertEquals(t, 4000.0, map.toEdited(b.last().endMs).toDouble(), 60.0)
        }
        // A picture, there already or still to come.
        assertEquals("photo.jpg", after("background|picture|2|2").project.backdropParts.single().backdrop?.file)
        val waits = after("background|picture|9|2")
        assertEquals(listOf("background|picture|new|2"), waits.needs)
        val came = ChatPlanner.apply(ChatPlanner.answered(waits.needs, 2), p).project
        assertEquals("photo.jpg", came.backdropParts.single().backdrop?.file)
        // A part that makes no sense never changes the whole video.
        listOf("background|remove|77", "background|remove|somewhere", "background|remove|9s-3s").forEach { assertTrue(it, after(it).let { o -> o.failed && o.project == p }) }
        // Told to the model, and back to the room.
        assertTrue(ChatPlanner.describe(one), "background original, removed (dark studio) from " in ChatPlanner.describe(one))
        assertEquals(emptyList<Any>(), after("background|original|2", one).project.backdropParts)
        assertTrue(after("background|original", one).project.let { it.backdrop == null && it.backdropParts.isEmpty() })
        // "The whole video" takes the parts with it.
        assertTrue(after("background|blur|all", one).project.let { it.backdrop?.kind == BackdropKind.BLUR && it.backdropParts.isEmpty() })
    }

    @Test
    fun theSpeakerCanStandInFrontOfAScene() {
        val p = project()
        val both = ChatPlanner.apply("say|Ok\nscene|2|list|Three habits|Wake early;Drink water;Plan\nfront|2\nend", p).project
        val g = both.graphics.single { it.isScene }
        assertTrue(com.reelcap.app.caption.Scenes.inFront(g))
        // Nothing happens to what is behind them in the rest of the video.
        assertTrue(both.backdrop == null && both.backdropParts.isEmpty())
        assertTrue(ChatPlanner.describe(both), "1 scene (line 2 with the speaker in front)" in ChatPlanner.describe(both))
        val off = ChatPlanner.apply("say|Ok\nfront|2|off\nend", both).project
        assertFalse(com.reelcap.app.caption.Scenes.inFront(off.graphics.single { it.isScene }))
        // The only scene there is, although the line was wrong.
        assertTrue(com.reelcap.app.caption.Scenes.inFront(ChatPlanner.apply("say|Ok\nfront|3\nend", off).project.graphics.single { it.isScene }))
        // The one with the speaker in a card lets them out of it.
        val card = ChatPlanner.apply("say|Ok\nscene|2|you|The cheap one wins\nfront|2\nend", p).project.graphics.single { it.isScene }
        assertTrue(com.reelcap.app.caption.Scenes.inFront(card) && !com.reelcap.app.caption.Scenes.keepsSpeaker(card))
        // No scene there: say so.
        assertTrue(ChatPlanner.apply("say|Ok\nfront|2\nend", p).failed)
    }

    @Test
    fun lineStartsAreOnlyToldWhenATimeIsNamed() {
        val p = project()
        assertTrue("line starts: 1 0:00" in ChatPlanner.turn("remove my background from 5 to 10 seconds", p).last().text)
        assertTrue("line starts" in ChatPlanner.turn("blur it at 0:05", p).last().text)
        assertFalse("line starts" in ChatPlanner.turn("make the captions bigger", p).last().text)
    }

    @Test
    fun aPictureThatIsMissingIsAskedFor() {
        val p = project()
        // Asked for by the model, or used although it isn't there.
        listOf("need|background|picture|new", "background|picture|1").forEach { line ->
            val out = ChatPlanner.apply("say|Send me the red picture.\n$line\nend", p)
            assertEquals(listOf("background|picture|new"), out.needs)
            assertFalse(out.failed)
            assertEquals(null, out.project.backdrop)
            assertEquals("Send me the red picture.", out.say)
        }
        // Then it comes.
        val there = p.copy(pictures = listOf(logo, photo))
        val done = ChatPlanner.apply(ChatPlanner.answered(listOf("background|picture|new"), 2), there)
        assertEquals(Backdrop(BackdropKind.PICTURE, file = "photo.jpg"), done.project.backdrop)
        val ask = ChatPlanner.apply("say|Send me your logo.\nneed|image|new|all|top-left|S|plain\nend", p)
        assertEquals(listOf("image|new|all|top-left|S|plain"), ask.needs)
        val g = ChatPlanner.apply(ChatPlanner.answered(ask.needs, 1), there).project.graphics.single { it.isPicture }
        assertTrue(g.always && g.file == "logo.png" && g.x < 0.4f && g.y < 0.3f)
    }

    @Test
    fun aPictureSentWithTheRequestIsUsedEvenIfTheModelAsksForIt() {
        val asks = "say|Send me the picture.\nneed|background|picture|new\nend"
        assertTrue("background|picture|2" in ChatPlanner.withSent(asks, listOf(2)).lines())
        assertEquals(asks, ChatPlanner.withSent(asks, emptyList()))
        // Used already: what it still asks for is another one.
        val both = "say|Done.\nimage|2|all|top-right|S|plain\nneed|background|picture|new\nend"
        assertEquals(both, ChatPlanner.withSent(both, listOf(2)))
        assertTrue("background|picture|3" in ChatPlanner.withSent(both, listOf(2, 3)).lines())
    }

    @Test
    fun picturesGoWhereTheyAreTold() {
        val p = project().copy(pictures = listOf(logo, photo))
        val lines = SmartPlanner.lines(p.words)
        val corner = ChatPlanner.apply("say|Done\nimage|1|all|top-right|S|plain\nend", p).project
        val g = corner.graphics.single { it.isPicture }
        assertTrue(g.always && !g.auto && g.x > 0.6f && g.y < 0.3f)
        assertTrue("1 (a wide cut-out logo, on for the whole video, top-right)" in ChatPlanner.describe(corner))
        assertTrue("2 (a tall photo, not used, came with this request)" in ChatPlanner.describe(corner, setOf(2)))
        // Sent again it moves, it isn't doubled; on two lines in one answer it shows twice.
        val moved = ChatPlanner.apply("say|Done\nimage|1|all|bottom-left|M|plain\nend", corner).project
        assertEquals(1, moved.graphics.count { it.isPicture })
        assertTrue(moved.graphics.single { it.isPicture }.let { it.x < 0.4f && it.y > 0.5f })
        val twice = ChatPlanner.apply("say|Done\nimage|2|1|top|L|rounded\nimage|2|${lines[2].index}|top|L|rounded\nend", p).project
        assertEquals(listOf(lines[0].startMs, lines[2].startMs), twice.graphics.filter { it.isPicture }.map { it.atMs })
        val full = ChatPlanner.apply("say|Done\nimage|2|1-2|full\nend", p).project.graphics.single { it.isPicture }
        assertTrue(full.fillsFrame && full.durationMs > 1800)
        // Out again, one or all of them; nothing else goes with them.
        assertEquals(0, ChatPlanner.apply("say|Done\nimage|1|off\nend", corner).project.graphics.count { it.isPicture })
        assertEquals(0, ChatPlanner.apply("say|Done\nremove|images\nend", twice).project.graphics.count { it.isPicture })
        assertEquals(1, ChatPlanner.apply("say|Done\nremove|popups\nend", corner).project.graphics.count { it.isPicture })
    }

    @Test
    fun turnsAlternateAndTheVideoComesBeforeTheRequest() {
        val p = project()
        val lines = SmartPlanner.lines(p.groups.flatMap { it.words })
        val memory = ChatPlanner.memory(lines)
        // Same whatever is asked or however the edit looks.
        assertEquals(memory, ChatPlanner.memory(SmartPlanner.lines(ChatPlanner.apply("say|ok\nstyle|hype\nend", p).project.groups.flatMap { it.words })))
        assertTrue(memory.first().fromUser && memory.last().fromUser)
        assertTrue("1: Most people waste" in memory.last().text)
        val turn = ChatPlanner.turn("bigger captions", p, listOf(ChatPlanner.Turn("make it hype", "Done!")), brief = "A morning routine video.")
        val all = memory + turn
        all.zipWithNext().forEach { (a, b) -> assertTrue("roles must alternate", a.fromUser != b.fromUser) }
        assertTrue("brief|A morning routine video." in turn.first().text)
        assertTrue("Request: bigger captions" in turn.last().text)
        assertFalse(turn.any { "Most people waste" in it.text })
        assertEquals("A morning video about routines.", ChatPlanner.brief("brief|A morning video about routines.\nend"))
    }

    /** A project where the app already put a pop-up on every line, like a fresh import. */
    private fun busy(auto: Boolean = true, type: GraphicType = GraphicType.TOPIC): Project = project().let { p ->
        p.copy(graphics = SmartPlanner.lines(p.groups.flatMap { it.words }).map { l -> Graphic("g${l.index}", type, l.startMs, 2000, label = "Old", suffix = "star", auto = auto) })
    }

    @Test
    fun aPopUpAskedForTakesThePlaceOfOneAlreadyThere() {
        val out = ChatPlanner.apply("say|Added a bot.\npop|2|Claude|bot\nend", busy())
        assertFalse(out.failed)
        assertEquals("Added a bot.", out.say)
        assertEquals(listOf("1 pop-up"), out.changes)
        assertEquals("bot", out.project.graphics.single { it.label == "Claude" }.suffix)
        val g = out.project.graphics.single { it.label == "Claude" }
        assertTrue(out.project.graphics.none { it.id != g.id && it.atMs < g.atMs + g.durationMs && g.atMs < it.atMs + it.durationMs })
    }

    @Test
    fun aPopUpOnlyPushesOutWhatThePersonAddedWhenThereIsNoOtherWay() {
        // Their own text is on at the moment: it ends sooner, and the pop-up comes in after it.
        val own = busy(auto = false, type = GraphicType.TEXT).let { p -> p.copy(graphics = p.graphics.take(2).map { it.copy(durationMs = 3500) }) }
        val fits = ChatPlanner.apply("say|Added a bot.\npop|2|Claude|bot\nend", own)
        assertEquals(own.graphics.map { it.id }, fits.project.graphics.filter { it.label != "Claude" }.map { it.id })
        assertEquals(listOf("1 pop-up"), fits.changes)
        // Long texts over each other the whole way: it says that something went.
        val full = busy(auto = false, type = GraphicType.TEXT).let { p -> p.copy(graphics = p.graphics.map { it.copy(durationMs = 9000) }) }
        val out = ChatPlanner.apply("say|Added a bot.\npop|2|Claude|bot\nend", full)
        assertTrue(!out.failed && out.project.graphics.any { it.label == "Claude" })
        assertTrue("Took the place of what was there" in out.changes)
    }

    @Test
    fun whatCannotBeDoneCostsNothing() {
        val p = busy()
        val out = ChatPlanner.apply("say|Added a bot.\npop|900|Claude|bot\nend", p)
        assertTrue(out.failed)
        assertEquals(p.graphics, out.project.graphics)
        assertTrue("didn't use up a request" in out.say)
    }

    @Test
    fun longOrMissingPopUpLabelsStillWork() {
        val long = ChatPlanner.apply("say|ok\npop|2|Claude writes all of my scripts now|bot\nend", project()).project.graphics.single()
        assertTrue(long.label, long.label.length in 2..26 && long.label.startsWith("Claude"))
        assertEquals("Bot", ChatPlanner.apply("say|ok\npop|2||bot\nend", project()).project.graphics.single().label)
    }

    @Test
    fun anIconStaysInACornerForTheWholeVideo() {
        val p = ChatPlanner.apply("say|ok\nbadge|bot|top-left|orange\nend", project())
        assertEquals(CornerBadge("bot", "", Corner.TOP_LEFT, CardColors.parse("orange")), p.project.effects.badge)
        assertEquals(listOf("Icon in the top left corner"), p.changes)
        assertTrue("corner badge bot" in ChatPlanner.describe(p.project))
        // Moving it keeps its icon and colour; a style keeps it too.
        val moved = ChatPlanner.apply("say|ok\nbadge||bottom right\nstyle|hype\nend", p.project).project
        assertEquals(CornerBadge("bot", "", Corner.BOTTOM_RIGHT, CardColors.parse("orange")), moved.effects.badge)
        val name = ChatPlanner.apply("say|ok\nbadge|none|top-right||@sam.films\nend", project()).project.effects.badge
        assertEquals(CornerBadge("", "@sam.films"), name)
        assertTrue(ChatPlanner.apply("say|ok\nbadge|claude|top-right\nend", project()).project.effects.badge!!.icon.isNotEmpty())
        assertEquals(null, ChatPlanner.apply("say|ok\nremove|badge\nend", moved).project.effects.badge)
    }

    @Test
    fun markdownAroundAnswerLinesIsIgnored() {
        val p = project()
        val out = ChatPlanner.apply("```\nsay|Warmer now.\n- grade|warm\n**size|L**\nend\n```", p)
        assertEquals("Warmer now.", out.say)
        assertEquals(com.reelcap.app.data.ColorFilterKind.WARM, out.project.grade.filter)
        assertEquals(com.reelcap.app.data.CaptionSize.L, out.project.style.size)
    }

    private companion object {
        const val SPEECH = "Most people waste their first hour on the phone. I start with a long morning walk outside. " +
            "It changed my whole day completely. Part two is coming soon. Follow for part two."
    }

    @Test
    fun fullScreenScenes() {
        val p = project("I tested three cameras for a month. The cheap one was honestly the best. It only costs two hundred dollars. My sales went from ten thousand to fifty thousand dollars.")
        fun scene(line: String) = ChatPlanner.apply("say|Done.\n$line\nend", p).project.graphics.singleOrNull { it.isScene }
        val price = scene("scene|3|number|$200|for the winner")!!
        assertEquals(200.0, price.value, 0.0)
        assertEquals("$", price.prefix)
        assertEquals(com.reelcap.app.data.SceneKind.NUMBER, price.design)
        // It comes in with the amount, not at the start of the line.
        val said = p.groups.flatMap { it.words }.first { it.text == "two" }.startMs
        assertTrue(kotlin.math.abs(price.atMs - said) < 400)
        assertFalse(price.auto)

        val chart = scene("scene|4|chart|10K>$50K|Sales")!!
        assertEquals(10_000.0, chart.fromValue!!, 0.0)
        assertEquals(50_000.0, chart.value, 0.0)
        assertEquals("$", chart.prefix)
        assertEquals("$", scene("scene|4|chart|10k>50k|Sales")!!.prefix)
        assertEquals(82.0, scene("scene|2|number|82%|of people")!!.value, 0.0)
        assertEquals("%", scene("scene|2|number|82%|of people")!!.suffix)
        assertEquals(" months", scene("scene|1|number|3 months|of testing")!!.suffix)
        assertEquals("One\nTwo\nThree", scene("scene|1|list|My picks|One;Two;Three")!!.label)
        assertEquals("Cheap | Pricey", scene("scene|2|versus|Cheap;Pricey")!!.label)
        assertEquals(9000.0, scene("scene|2|versus|Then;Now|$1,000;$9,000")!!.value, 0.0)
        assertEquals("The cheap one wins", scene("scene|2|you|The cheap one wins")!!.prefix)
        val icon = scene("scene|1|icon|Cameras|camera")!!
        assertEquals(com.reelcap.app.data.SceneKind.ICON, icon.design)
        assertEquals("camera", icon.suffix)
        // An icon that doesn't exist is replaced by one that fits the word.
        assertEquals("coffee", scene("scene|1|icon|Coffee|mug-hot")!!.suffix)
        // What it needs is missing: nothing is added.
        assertEquals(null, scene("scene|2|number|lots|of money"))
        assertEquals(null, scene("scene|99|words|Hello there"))
        assertTrue(ChatPlanner.apply("say|Done.\nscene|2|chart|up|Sales\nend", p).failed)
    }

    @Test
    fun scenesAreChangedNotDoubledAndCanBeTakenOut() {
        val p = project()
        val one = ChatPlanner.apply("say|Ok\nscene|2|words|First try here\nend", p).project
        val two = ChatPlanner.apply("say|Ok\nscene|2|quote|Second try here|Sam\nscenecolor|navy\nend", one).project
        assertEquals(listOf("Second try here"), two.graphics.filter { it.isScene }.map { it.label })
        assertEquals(CardColors.parse("navy"), two.graphics.first { it.isScene }.tint)
        assertTrue(ChatPlanner.describe(two).contains("1 scene (line 2);"))
        val withPop = two.copy(graphics = two.graphics + Graphic("x", GraphicType.CALLOUT, 9000, label = "WOW"))
        assertEquals(1, ChatPlanner.apply("say|Ok\nremove|popups\nend", withPop).project.graphics.count { it.isScene })
        val out = ChatPlanner.apply("say|Ok\nremove|scenes\nend", withPop.copy(autoScenes = true)).project
        assertEquals(listOf("x"), out.graphics.map { it.id })
        assertFalse(out.autoScenes)
    }

    @Test fun aNewScreenIsDrawnAndPlaced() {
        val project = project()
        val lines = SmartPlanner.lines(project.groups.flatMap { it.words })
        val n = lines.first().index
        val answer = "say|Drawing it now.\nscene|$n|draw|A rocket leaving the ground|Rocket\nend"
        val d = ChatPlanner.drawings(answer, project, lines).single()
        assertEquals("Rocket", d.name)
        assertTrue(d.words, d.words.startsWith("0 "))
        assertTrue(d.lengthMs in 2800..4800)
        val svg = "<svg viewBox=\"0 0 360 640\" length=\"3300\"><rect width=\"90\" height=\"90\"/></svg>"
        val done = ChatPlanner.drawn(answer, d, svg)
        val out = ChatPlanner.apply(done, project, lines)
        val g = out.project.graphics.single { it.art != null }
        assertEquals(svg, g.art); assertEquals("Rocket", g.label); assertEquals(3300L, g.durationMs)
        assertEquals(listOf("New scene: Rocket"), out.changes)
        // Asking again on that line changes the drawing that is there.
        assertEquals(svg, ChatPlanner.drawings(answer, out.project, lines).single().current)
        assertTrue(ChatPlanner.describe(out.project), "drawn: \"Rocket\" on line $n" in ChatPlanner.describe(out.project))
        // Later on the same line it is a second scene: the first makes room and both stay.
        val word = lines.first().words.first { it.startMs >= 1500 && it.text.length > 3 }
        val more = "say|Ok\nscene|$n|draw|A map with a route|Map|${word.text.uppercase()}\nend"
        val two = ChatPlanner.drawings(more, out.project, lines).single()
        assertEquals(word.startMs, two.atMs); assertEquals(null, two.current)
        val withBoth = ChatPlanner.apply(ChatPlanner.drawn(more, two, svg), out.project, lines).project
        val both = withBoth.graphics.filter { it.art != null }
        assertEquals(listOf("Rocket", "Map"), both.map { it.label })
        assertTrue(both[0].durationMs in 1200..1700 && both[0].atMs + both[0].durationMs <= both[1].atMs + 1)
        // The same name changes that one, where it is.
        val again = ChatPlanner.drawings("scene|$n|draw|Make it blue|map", withBoth, lines).single()
        assertEquals(word.startMs, again.atMs); assertEquals(both[1].id, again.replaces); assertEquals(svg, again.current)
        // When it couldn't be drawn, the rest still happens and it says so.
        val without = ChatPlanner.drawn(answer, d, null)
        assertTrue("scene|" !in without && "couldn't draw" in without)
    }

    @Test fun aNewScreenLetsTheOneAfterItWait() {
        val project = project()
        val lines = SmartPlanner.lines(project.words)
        val map = project.timeMap()
        val (line, next) = lines.zipWithNext().first { (a, b) -> a.words.any { it.text.length > 3 && map.toEdited(b.startMs) - map.toEdited(it.startMs) in 200..1100 } }
        val word = line.words.first { it.text.length > 3 && map.toEdited(next.startMs) - map.toEdited(it.startMs) in 200..1100 }
        val answer = "say|Ok\nscene|${line.index}|draw|A phone with hearts|Phone|${word.text}\nend"
        val svg = "<svg viewBox=\"0 0 360 640\" length=\"2800\"><rect width=\"90\" height=\"90\"/></svg>"
        fun with(ms: Long): List<Graphic> {
            val p = project.copy(graphics = listOf(Graphic("tips", GraphicType.SCENE, next.startMs, ms, design = SceneKind.LIST, prefix = "Tips", label = "a\nb\nc", auto = false)))
            val d = ChatPlanner.drawings(answer, p, lines).single()
            assertEquals(word.startMs, d.atMs)
            assertEquals(ms > 3500, d.lengthMs == 1800L)
            return ChatPlanner.apply(ChatPlanner.drawn(answer, d, svg), p, lines).project.graphics.filter { it.isScene }
        }
        // Both stay: the new one is short, and the tips come in when it is over and end when they did.
        val (phone, tips) = with(4000)
        assertEquals("Phone", phone.label); assertEquals("tips", tips.id)
        assertEquals(1800L, phone.durationMs)
        assertTrue(map.toEdited(tips.atMs) - map.toEdited(phone.atMs) in 1790..1810)
        assertTrue(map.toEdited(tips.atMs) + tips.durationMs - (map.toEdited(next.startMs) + 4000) in -10..10)
        // With too little of it left to see, the new one takes its place as before.
        assertEquals(listOf("Phone"), with(1600).map { it.label })
    }

    @Test
    fun aNotificationNeedsNoRoom() {
        val p = project()
        val line = SmartPlanner.lines(p.words)[1]
        // A scene, a title and a pop-up of their own are all on at that moment.
        val busy = p.copy(graphics = listOf(
            Graphic("s", GraphicType.SCENE, line.startMs, 3000, label = "BIG", auto = false),
            Graphic("l", GraphicType.LIST, line.startMs, 3000, label = "a\nb\nc", auto = false),
        ))
        val out = ChatPlanner.apply("say|Done\nnotify|${line.index}|Credit Watch|Your score dropped|See what did it before it gets worse.|triangle-alert\nend", busy)
        assertTrue(!out.failed)
        assertEquals(listOf("Notification"), out.changes)
        val g = out.project.graphics.single { it.isNotice }
        assertEquals("Credit Watch", g.prefix); assertEquals("triangle-alert", g.suffix)
        assertEquals("Your score dropped\nSee what did it before it gets worse.", g.label)
        assertTrue(!g.auto && !g.isPopUp && g.durationMs in 3000..5000)
        assertEquals(3, out.project.graphics.size)
        assertTrue(ChatPlanner.describe(out.project), "; 1 notification;" in ChatPlanner.describe(out.project))
        // Asked for again, the new one takes its place; without an app or an icon it still works.
        val again = ChatPlanner.apply("say|Done\nnotify|${line.index}|Your score is ready|Tap to see it\nend", out.project).project
        val n = again.graphics.single { it.isNotice }
        assertEquals("", n.prefix); assertEquals("Your score is ready\nTap to see it", n.label); assertTrue(n.suffix.isNotEmpty())
        // Taking the texts away leaves it, and it goes when asked.
        assertEquals(1, ChatPlanner.apply("say|Gone\nremove|text\nend", again).project.graphics.count { it.isNotice })
        assertEquals(1, ChatPlanner.apply("say|Gone\nremove|popups\nend", again).project.graphics.count { it.isNotice })
        assertEquals(0, ChatPlanner.apply("say|Gone\nremove|notifications\nend", again).project.graphics.count { it.isNotice })
    }

    @Test
    fun whatIsAskedForAlwaysFindsRoom() {
        val p = project()
        val lines = SmartPlanner.lines(p.words)
        val line = lines[1]
        for (type in listOf(GraphicType.LIST, GraphicType.QUOTE, GraphicType.TEXT, GraphicType.CTA, GraphicType.SCENE)) for (from in listOf(-2000L, -300L, 0L, 400L)) {
            val at = (line.startMs + from).coerceAtLeast(0)
            val busy = p.copy(graphics = listOf(Graphic("own", type, at, 6000, label = "a\nb", auto = false)))
            val out = ChatPlanner.apply("say|Done\npop|${line.index}|Credit score|message-circle\nend", busy)
            assertTrue("$type $from", !out.failed)
            val pop = out.project.graphics.single { it.label == "Credit score" }
            if (type == GraphicType.SCENE) assertTrue("$from", out.project.graphics.any { it.id == "own" })
            assertTrue("$type $from ${pop.durationMs}", pop.durationMs >= 1200 && pop.atMs - line.startMs in -200..6600)
            // Two never lie over each other, and what stays is on long enough to be seen.
            out.project.graphics.firstOrNull { it.id == "own" }?.let {
                assertTrue("$type $from", it.atMs + it.durationMs <= pop.atMs || pop.atMs + pop.durationMs <= it.atMs)
                assertTrue("$type $from ${it.durationMs}", it.durationMs >= 1200)
            }
        }
        // A video full of their own pop-ups still takes one more.
        val full = p.copy(graphics = (0 until p.words.last().endMs step 1500L).mapIndexed { i, t -> Graphic("g$i", GraphicType.LIST, t, 1500, label = "a\nb", auto = false) })
        for (l in lines) for (cmd in listOf("pop|${l.index}|Credit score|wallet", "list|${l.index}|One;Two;Three", "quote|${l.index}|Say it")) {
            val out = ChatPlanner.apply("say|Done\n$cmd\nend", full, lines)
            assertTrue(cmd, !out.failed)
            val new = out.project.graphics.filter { g -> full.graphics.none { it.id == g.id } }
            assertEquals(cmd, 1, new.size)
            assertTrue(cmd, new.single().durationMs >= 1200 && new.single().atMs < p.words.last().endMs)
        }
    }
}
