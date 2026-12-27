package com.reelcap.app.caption

import com.reelcap.app.data.CaptionGroup
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.Project
import com.reelcap.app.data.TitleRow
import com.reelcap.app.data.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CaptionEditsTest {
    private fun group(id: String, start: Long, vararg words: String) =
        CaptionGroup(id, words.mapIndexed { i, w -> Word(w, start + i * 300, start + i * 300 + 300) })

    private val groups = listOf(group("a", 1000, "Open", "the", "cat"), group("b", 2100, "app."), group("c", 6000, "Cat", "and", "category"))
    private val project = Project(id = "p", name = "", sourceUri = "", createdAt = 0, updatedAt = 0, durationMs = 8000, groups = groups)

    @Test fun `a new caption only goes where nothing is said`() {
        assertNull(CaptionEdits.roomAt(groups, 1200, 8000))
        assertEquals(3000L to 4500L, CaptionEdits.roomAt(groups, 3000, 8000))
        // Close to the next one it starts a little earlier, and never runs into it.
        assertEquals(5400L to 6000L, CaptionEdits.roomAt(groups, 5900, 8000))
        // A gap of 200 ms is too short to read anything in.
        assertNull(CaptionEdits.roomAt(groups, 2000, 8000))
        assertEquals(7400L to 8000L, CaptionEdits.roomAt(groups, 7990, 8000))
        assertEquals(0L to 1000L, CaptionEdits.roomAt(groups, 0, 8000))
    }

    @Test fun `whole words are found whatever their capitals`() {
        assertEquals(2, CaptionEdits.count(project, "cat"))
        assertEquals(1, CaptionEdits.count(project, "the  CAT"))
        assertEquals(1, CaptionEdits.count(project, "app"))
        assertEquals(0, CaptionEdits.count(project, " "))
    }

    @Test fun `replacing keeps the timing and touches titles too`() {
        val title = Graphic("t", GraphicType.TITLE, 1000, rows = listOf(TitleRow("CAT"), TitleRow("facts")))
        val out = CaptionEdits.replace(project.copy(graphics = listOf(title)), "cat", "big $1 dog")
        assertEquals("Open the big $1 dog", out.groups[0].text)
        assertEquals(1000L, out.groups[0].startMs)
        assertEquals(1900L, out.groups[0].endMs)
        assertEquals("big $1 dog and category", out.groups[2].text)
        assertEquals(groups[1], out.groups[1])
        assertEquals("big $1 dog", out.graphics[0].rows[0].text)
    }

    @Test fun `replacing with nothing takes the word out`() {
        val out = CaptionEdits.replace(project, "the", "")
        assertEquals("Open cat", out.groups[0].text)
        // Only a full stop would be left of this one, so the caption goes.
        assertEquals(listOf("a", "c"), CaptionEdits.replace(project, "app", "").groups.map { it.id })
    }
}
