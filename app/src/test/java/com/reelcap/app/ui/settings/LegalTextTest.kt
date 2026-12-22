package com.reelcap.app.ui.settings

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The privacy policy and terms on the website (dashboard/app/legal/legal.json, shown at /privacy
 * and /terms) must say exactly what the app says. Play checks the public page.
 */
class LegalTextTest {
    private val web = Json.parseToJsonElement(File("../dashboard/app/legal/legal.json").readText()).jsonObject

    private fun section(name: String): List<Pair<String, String>> =
        web.getValue(name).jsonArray.map { it.jsonArray.let { p -> p[0].jsonPrimitive.content to p[1].jsonPrimitive.content } }

    @Test fun websiteMatchesTheApp() {
        assertEquals(UPDATED, web.getValue("updated").jsonPrimitive.content)
        assertEquals(privacy, section("privacy"))
        assertEquals(terms, section("terms"))
    }

    /** legal-site/ is written by scripts/legal-site.py; run it again when this fails. */
    @Test fun ownDomainPagesMatchTheApp() {
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        for ((name, text) in listOf("privacy" to privacy, "terms" to terms)) {
            val page = File("../legal-site/$name/index.html").readText()
            assertTrue(page.contains("Last updated $UPDATED"))
            val found = Regex("<h2>(.*?)</h2>\\s*<p>(.*?)</p>", RegexOption.DOT_MATCHES_ALL).findAll(page).map { it.groupValues[1] to it.groupValues[2] }.toList()
            assertEquals(text.map { esc(it.first) to esc(it.second) }, found)
        }
    }
}
