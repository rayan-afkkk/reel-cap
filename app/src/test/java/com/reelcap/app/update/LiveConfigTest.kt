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
        // Everything but the analytics key and the free-access switch stays at the built-in defaults.
        assertEquals(LiveConfig(), c.copy(analytics = LiveConfig.AnalyticsKey(), freeAccess = LiveConfig.FreeAccess()))
        assertTrue(c.analytics.key.orEmpty().startsWith("phc_"))
    }

    @Test fun unknownKeysAndMissingFieldsAreFine() {
        val c = parse("""{"schema":1,"somethingNew":42,"flags":{"cameraFollow":false,"smartEdit":true}}""")
        assertFalse(c.flags.cameraFollow)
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

    @Test fun freeAccessNeedsTheSwitchThisBuildAndADate() {
        val today = "2026-12-17"
        assertFalse(LiveConfig().freeAccess.activeNow(10, today))
        assertFalse(LiveConfig.FreeAccess(on = true).activeNow(10, today)) // no build named: stays locked
        assertTrue(LiveConfig.FreeAccess(on = true, maxVersionCode = 10).activeNow(10, today))
        assertFalse(LiveConfig.FreeAccess(on = true, maxVersionCode = 10).activeNow(11, today)) // newer build
        assertFalse(LiveConfig.FreeAccess(on = false, maxVersionCode = 10).activeNow(10, today))
        assertTrue(LiveConfig.FreeAccess(on = true, maxVersionCode = 10, until = today).activeNow(10, today))
        assertFalse(LiveConfig.FreeAccess(on = true, maxVersionCode = 10, until = "2026-12-16").activeNow(10, today))
        assertFalse(LiveConfig.FreeAccess(on = true, maxVersionCode = 10, until = "17-12-2026").activeNow(10, today))
        assertTrue(parse("""{"freeAccess":{"on":true,"maxVersionCode":10}}""").freeAccess.activeNow(10, today))
    }

    @Test fun uiTextIsTrimmedAndCapped() {
        val ui = parse("{\"ui\":{\"text\":{\"a\":\"  hi  \",\"b\":\"   \",\"c\":\"${"x".repeat(500)}\"}}}").ui
        assertEquals("hi", ui.text("a"))
        assertNull(ui.text("b"))
        assertEquals(Live.MAX_TEXT, ui.text("c")!!.length)
        assertNull(ui.text("missing"))
    }

    @Test fun colorsParseOnlyWhenValid() {
        assertEquals(0xFF1F6FEB.toInt(), Live.parseColor("#1F6FEB"))
        assertEquals(0xFF1F6FEB.toInt(), Live.parseColor("1f6feb"))
        assertNull(Live.parseColor("#12345"))
        assertNull(Live.parseColor("red"))
        assertNull(Live.parseColor(null))
    }

    @Test fun toolOrderPutsListedFirst() {
        val tools = listOf("Brief", "Smart", "Captions", "Style", "BRoll", "Trim")
        val out = com.reelcap.app.ui.update.orderedByLive(tools, listOf("b-roll", "Captions", "nope")) { it }
        assertEquals(listOf("BRoll", "Captions", "Brief", "Smart", "Style", "Trim"), out)
        assertEquals(tools, com.reelcap.app.ui.update.orderedByLive(tools, emptyList()) { it })
    }

    @Test fun bannersOnlyAllowHttps() {
        val b = LiveConfig.Banner("x", "T", imageUrl = "http://a/b.png", link = "javascript:alert(1)")
        assertNull(b.safeImage); assertNull(b.safeLink)
        assertTrue(b.activeNow(1))
        assertFalse(LiveConfig.Banner("", "T").activeNow(1))
    }
}
