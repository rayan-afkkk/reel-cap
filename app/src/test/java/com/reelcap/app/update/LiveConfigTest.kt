package com.reelcap.app.update

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LiveConfigTest {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }
    private fun parse(s: String) = json.decodeFromString(LiveConfig.serializer(), s)

    @Test fun repoFileParsesToDefaults() {
        val file = listOf(File("../ota/live.json"), File("ota/live.json")).first { it.exists() }
        val c = parse(file.readText())
        assertEquals(LiveConfig(), c)
    }

    @Test fun unknownKeysAndMissingFieldsAreFine() {
        val c = parse("""{"schema":1,"somethingNew":42,"flags":{"smartEdit":false}}""")
        assertFalse(c.flags.smartEdit)
        assertTrue(c.flags.musicRemoval)
        assertNull(c.announcement)
    }

    @Test fun tuningIsClamped() {
        val t = parse("""{"tuning":{"musicThreshold":5,"musicMinShare":-1,"updateCheckHours":0}}""").tuning
        assertEquals(0.8f, t.safeMusicThreshold)
        assertEquals(0.01f, t.safeMusicMinShare)
        assertEquals(1, t.safeUpdateCheckHours)
    }

    @Test fun liveTemplateGetsPrefixedId() {
        val c = parse("""{"templates":[{"id":"glow","name":"Glow","category":"nope","style":{}}]}""")
        val t = c.templates.single().toTemplate()
        assertNotNull(t)
        assertEquals("live_glow", t!!.id)
        assertEquals("live_glow", t.style.templateId)
        assertNull(parse("""{"templates":[{"id":"","name":"x","style":{}}]}""").templates.single().toTemplate())
    }

    @Test fun announcementRespectsDatesAndVersions() {
        val a = LiveConfig.Announcement("a", "Hi", until = "2000-01-01")
        assertFalse(a.activeNow(10))
        assertTrue(LiveConfig.Announcement("b", "Hi", from = "2000-01-01").activeNow(10))
        assertFalse(LiveConfig.Announcement("c", "Hi", maxVersionCode = 5).activeNow(10))
    }
}
