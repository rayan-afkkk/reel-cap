package com.reelcap.app.smart

import com.reelcap.app.caption.CaptionGrouper
import com.reelcap.app.data.CaptionPosition
import com.reelcap.app.data.CaptionSize
import com.reelcap.app.data.ColorFilterKind
import com.reelcap.app.data.EditStyle
import com.reelcap.app.data.EditStyles
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.Project
import com.reelcap.app.data.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatPlannerTest {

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
        val prompt = ChatPlanner.prompt("make it hype", lines, p, listOf(ChatPlanner.Turn("warmer colours", "Done, warmer now.")))
        assertTrue(ChatPlanner.weight(prompt) < 15_000)
        assertTrue("1: This is sentence" in prompt)
        assertTrue("Request: make it hype" in prompt)
        assertTrue("Request: warmer colours" in prompt)
        assertTrue(prompt.endsWith("<think>\n\n</think>\n\n"))
    }

    @Test
    fun theVideoIsReadOnceAndEachMessageOnlyAddsItself() {
        val p = project()
        val lines = SmartPlanner.lines(p.groups.flatMap { it.words })
        val memory = ChatPlanner.memoryPrompt(lines)
        // The memory is the same whatever is asked or however the edit looks, so it can be kept.
        assertEquals(memory, ChatPlanner.memoryPrompt(SmartPlanner.lines(ChatPlanner.apply("say|ok\nstyle|hype\nend", p).project.groups.flatMap { it.words })))
        assertTrue("1: Most people waste" in memory)
        assertTrue(memory.endsWith("<think>\n\n</think>\n\n"))
        val turn = ChatPlanner.turnPrompt("bigger captions", p, listOf(ChatPlanner.Turn("make it hype", "Done!")))
        assertTrue(turn.startsWith("<|im_end|>\n"))
        assertTrue("Request: bigger captions" in turn && "Request: make it hype" in turn)
        assertFalse("Most people waste" in turn)
        assertTrue(turn.length < 1_500)
        assertEquals("A morning video about routines.", ChatPlanner.brief("brief|A morning video about routines.\nend"))
    }

    @Test
    fun grammarDefinesEveryRuleItUses() {
        listOf(ChatPlanner.GRAMMAR, ChatPlanner.BRIEF_GRAMMAR).forEach { grammar -> checkRules(grammar) }
    }

    private fun checkRules(grammar: String) {
        val rules = grammar.lines().filter { "::=" in it }
        val defined = rules.map { it.substringBefore("::=").trim() }.toSet()
        val used = rules.flatMap { r ->
            r.substringAfter("::=").replace(Regex("\"(\\\\.|[^\"\\\\])*\""), " ").replace(Regex("\\[[^\\]]*\\]"), " ")
                .split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
        }.toSet()
        assertTrue("undefined: ${used - defined}", defined.containsAll(used))
        assertTrue("root" in defined)
    }

    private companion object {
        const val SPEECH = "Most people waste their first hour on the phone. I start with a long morning walk outside. " +
            "It changed my whole day completely. Part two is coming soon. Follow for part two."
    }
}
