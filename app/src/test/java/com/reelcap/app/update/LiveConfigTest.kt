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
        // Everything but the analytics key, the free-access switch, the cards on Home and changed words stays at the built-in defaults.
        assertEquals(LiveConfig(), c.copy(analytics = LiveConfig.AnalyticsKey(), freeAccess = LiveConfig.FreeAccess(), reviewCode = "", ui = c.ui.copy(banners = emptyList(), words = emptyMap())))
        c.ui.words.forEach { (from, to) -> assertTrue(from, from.trim().length >= 2 && to.isNotBlank() && to.length <= 300) }
        // A card that would be cut off, or whose link or picture the app would refuse, never goes out.
        assertEquals(c.ui.banners.size, c.ui.banners.map { it.id }.distinct().size)
        c.ui.banners.forEach { b ->
            assertTrue(b.id, b.id.isNotBlank() && b.title.length in 1..60 && b.message.length <= 200 && b.button.orEmpty().length <= 24)
            assertEquals(b.id, b.link, b.safeLink)
            assertEquals(b.id, b.imageUrl, b.safeImage)
        }
        // Only ever a hash (this file is public), or nothing.
        assertTrue(c.reviewCode.isEmpty() || Regex("[0-9a-f]{64}").matches(c.reviewCode))
        assertTrue(c.analytics.key.orEmpty().startsWith("phc_"))
    }

    @Test fun reviewCodeOnlyOpensWithTheRightCode() {
        val hash = com.reelcap.app.data.ReviewCode.hash("EDIO-TEST-2345")
        assertEquals("9cd837615707eed7d0a31b61d962021fb45034a2861df3d2ba16f4dd28b5ffa4", hash)
        assertTrue(com.reelcap.app.data.ReviewCode.opens(" edio test 2345", hash))
        assertFalse(com.reelcap.app.data.ReviewCode.opens("EDIO-TEST-2346", hash))
        assertFalse(com.reelcap.app.data.ReviewCode.opens("", hash))
        assertFalse(com.reelcap.app.data.ReviewCode.opens(null, hash))
        assertFalse(com.reelcap.app.data.ReviewCode.opens("EDIO-TEST-2345", ""))
        // Nobody gets in with the public hash itself.
        assertFalse(com.reelcap.app.data.ReviewCode.opens(hash, hash))
    }

    @Test fun unknownKeysAndMissingFieldsAreFine() {
        val c = parse("""{"schema":1,"somethingNew":42,"flags":{"cameraFollow":false,"smartEdit":true}}""")
        assertFalse(c.flags.cameraFollow)
        assertTrue(c.flags.musicRemoval)
        assertNull(c.announcement)
    }

    @Test fun tuningIsClamped() {
        val t = parse("""{"tuning":{"musicThreshold":5,"musicMinShare":-1,"updateCheckHours":0,"cutPausesFrom":0,"keepAfterWord":9000,"keepBeforeWord":-5}}""").tuning
        assertEquals(0.8f, t.safeMusicThreshold)
        assertEquals(0.01f, t.safeMusicMinShare)
        assertEquals(1, t.safeUpdateCheckHours)
        assertEquals(listOf(200, 400, 30), listOf(t.safeCutPausesFrom, t.safeKeepAfterWord, t.safeKeepBeforeWord))
    }

    @Test fun liveTemplateGetsPrefixedId() {
        val c = parse("""{"templates":[{"id":"glow","name":"Glow","category":"nope","style":{}}]}""")
        val t = c.templates.single().toTemplate()
        assertNotNull(t)
        assertEquals("live_glow", t!!.id)
        assertEquals("live_glow", t.style.templateId)
        assertNull(parse("""{"templates":[{"id":"","name":"x","style":{}}]}""").templates.single().toTemplate())
    }

    @Test fun aNewCaptionLookCanArriveOverTheAir() {
        val style = parse(
            """{"templates":[{"id":"ice","name":"Ice","style":{"highlightColor":"#7FE7FF","textColor":-1,
               "look":{"word":" Marker ","outline":9,"tilt":40,"outlineColor":"#0B2A4A","highlightTo":"nonsense","colors":["#FF0000",-16776961],"newKnob":1}}}]}""",
        ).templates.single().toTemplate()!!.style
        assertEquals(0xFF7FE7FF.toInt(), style.highlightColor)
        assertEquals(-1, style.textColor)
        val look = style.look!!.safe()
        assertEquals("marker", look.word)
        assertEquals(0.2f, look.outline) // kept in range
        assertEquals(15f, look.tilt)
        assertEquals(0xFF0B2A4A.toInt(), look.outlineColor)
        assertEquals(-1, look.highlightTo) // a colour that makes no sense is white, not a crash
        assertEquals(listOf(0xFFFF0000.toInt(), 0xFF0000FF.toInt()), look.colors)
        // Saved in a project and read back the same.
        val back = json.decodeFromString(com.reelcap.app.data.CaptionStyle.serializer(), json.encodeToString(com.reelcap.app.data.CaptionStyle.serializer(), style.copy(look = look)))
        assertEquals(look, back.look)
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

    @Test fun limitsLinksAndOnboardingStaySafe() {
        val c = parse("""{"limits":{"maxVideoMinutes":900,"export4k":false},"links":{"supportEmail":"nope","voiceSetup":"http://x.com/a","captionSetup":"https://x.com/m/"},"onboarding":{"skip":["spark"]}}""")
        assertEquals(30 * 60_000L, c.limits.maxVideoMs)
        assertFalse(c.limits.export4k)
        assertEquals(com.reelcap.app.data.BillingConfig.SUPPORT_EMAIL, c.links.email)
        assertNull(c.links.safeVoiceSetup)
        assertEquals("https://x.com/m", c.links.safeCaptionSetup)
        assertFalse(c.onboarding.shows("Spark"))
        assertTrue(c.onboarding.shows("Goal"))
        assertEquals(15 * 60_000L, LiveConfig().limits.maxVideoMs)
    }

    @Test fun paywallPlansCanBeOrderedButNeverEmpty() {
        val all = listOf("YEARLY", "MONTHLY", "AI")
        assertEquals(listOf("AI", "MONTHLY"), LiveConfig.PaywallUi(plans = listOf("ai", "Monthly", "ai")).arrange(all) { it })
        assertEquals(all, LiveConfig.PaywallUi(plans = listOf("weekly")).arrange(all) { it })
        assertEquals(all, LiveConfig.PaywallUi().arrange(all) { it })
        assertEquals(10_000L, LiveConfig.PaywallUi(closeSeconds = 99).closeMs)
    }

    @Test fun halfWrittenLegalTextIsIgnored() {
        val s = LiveConfig.Legal.Section("a", "b")
        assertNull(LiveConfig.Legal().usable(List(3) { s }))
        assertNull(LiveConfig.Legal().usable(List(6) { s.copy(body = " ") }))
        assertEquals(6, LiveConfig.Legal().usable(List(6) { s })!!.size)
    }

    @Test fun anyWordsCanBeReplacedKeepingNumbers() {
        val w = mapOf("Export video" to "Save it", "# of # free videos left this week" to "# free edits left (of #)", "Hi" to "Yo #1")
        assertEquals("Save it", LiveWords.swap(w, "Export video"))
        assertEquals("2 free edits left (of 3)", LiveWords.swap(w, "2 of 3 free videos left this week"))
        assertEquals("Export", LiveWords.swap(w, "Export"))
        assertEquals("7 days", LiveWords.swap(w, "7 days"))
        assertEquals("Yo #1", LiveWords.swap(w, "Hi"))
    }

    @Test fun guardOnlyBlocksWhenARealFingerprintIsListed() {
        val a = "ab".repeat(32); val b = "cd".repeat(32)
        assertTrue(com.reelcap.app.guard.AppGuard.allowed(emptyList(), listOf(b)))
        assertTrue(com.reelcap.app.guard.AppGuard.allowed(listOf("not a fingerprint"), listOf(b)))
        assertTrue(com.reelcap.app.guard.AppGuard.allowed(listOf(a.uppercase().chunked(2).joinToString(":")), listOf(a)))
        assertFalse(com.reelcap.app.guard.AppGuard.allowed(listOf(a), listOf(b)))
    }

    @Test fun ratingCardWaitsForAFewReelsAndThenALongTime() {
        val day = 86_400_000L
        val r = LiveConfig().rating
        assertFalse(RateApp.due(r, reels = 1, askedAt = 0, now = 100 * day))
        assertTrue(RateApp.due(r, reels = 2, askedAt = 0, now = 100 * day))
        assertFalse(RateApp.due(r, reels = 9, askedAt = 100 * day, now = 159 * day))
        assertTrue(RateApp.due(r, reels = 9, askedAt = 100 * day, now = 160 * day))
        assertFalse(RateApp.due(parse("""{"rating":{"on":false}}""").rating, reels = 9, askedAt = 0, now = 100 * day))
        // A typo over the air can't make it nag.
        assertFalse(RateApp.due(parse("""{"rating":{"afterReels":0,"everyDays":0}}""").rating, reels = 9, askedAt = 100 * day, now = 101 * day))
    }
}
