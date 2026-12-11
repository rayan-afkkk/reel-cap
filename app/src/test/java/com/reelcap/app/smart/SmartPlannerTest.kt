package com.reelcap.app.smart

import com.reelcap.app.data.Graphic
import com.reelcap.app.caption.TopicDetector
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SmartPlannerTest {

    /** Words spaced 330 ms apart, with a longer pause after each sentence. */
    private fun words(text: String): List<Word> {
        var t = 0L
        return text.split(" ").filter { it.isNotBlank() }.map { w ->
            val word = Word(w, t, t + 280)
            t += if (w.endsWith('.') || w.endsWith('?') || w.endsWith('!')) 760 else 330
            word
        }
    }

    @Test
    fun splits_into_sentence_lines() {
        val ls = SmartPlanner.lines(words("I started a side hustle. It made money fast. Follow for more."))
        assertEquals(3, ls.size)
        assertEquals("I started a side hustle.", ls[0].text)
        assertEquals(2, ls[1].index)
    }

    @Test
    fun parses_every_kind_and_keeps_clear_of_numbers() {
        val ls = SmartPlanner.lines(words(SAMPLES.getValue("business")))
        val reply = """
            hook|3|Fifty Dollars To Ten Grand
            pop|1|Side Hustle|rocket
            zoom|2
            burst|4|Online Store|store|New order;Payment received;5-star review
            pop|4|Same Line Again|wallet
            list|7|Better photos;Lower price;Post daily
            quote|9|Consistency beats talent every single time
            cta|11|Follow for part two
            pop|99|Not A Line|lightbulb
            end
        """.trimIndent()
        val taken = listOf(Graphic("n", GraphicType.COUNTER, ls[5].startMs, 2000, value = 300.0))
        val plan = SmartPlanner.parse(reply, ls, taken)
        val types = plan.graphics.map { it.type }
        assertTrue(GraphicType.LIST in types && GraphicType.QUOTE in types && GraphicType.CTA in types)
        val burst = plan.graphics.single { it.type == GraphicType.TOPIC && TopicDetector.isCluster(it.design) }
        assertEquals("Online Store", burst.label)
        assertEquals(3, SmartPlanner.decodeNotes(burst.prefix).size)
        assertTrue(plan.graphics.none { it.label == "Same Line Again" })
        assertTrue(plan.graphics.none { it.label == "Not A Line" })
        assertEquals(1, plan.zooms.size)
        // The hook lands on the opening, whatever line it was given.
        val hook = plan.graphics.single { it.type == GraphicType.TEXT }
        assertEquals(ls.first().startMs, hook.atMs)
        // Nothing overlaps the counter that was already there.
        val c = taken.first()
        assertTrue(plan.graphics.none { it.atMs < c.atMs + c.durationMs && c.atMs < it.atMs + it.durationMs })
    }

    @Test
    fun call_to_action_only_where_the_speaker_asks() {
        val ls = SmartPlanner.lines(words(SAMPLES.getValue("fitness")))
        // Line 6 is "The biggest mistake...", which asks nothing: dropped.
        assertTrue(SmartPlanner.parse("cta|6|Biggest mistake\nend", ls).graphics.isEmpty())
        // One line early still lands on the ask ("Save this video...").
        val cta = SmartPlanner.parse("cta|7|Save this video\nend", ls).graphics.single()
        assertEquals(ls.last().startMs, cta.atMs)
        assertTrue(SmartPlanner.asks("Comment karo agar aap bhi business start karna chahte ho."))
    }

    @Test
    fun grammar_lists_every_icon_and_ends() {
        val g = SmartPlanner.GRAMMAR
        assertTrue(g.contains("\"trending-up\""))
        assertTrue(g.startsWith("root ::= plain root | quote "))
        // Every state that is referenced is defined, and the last one only allows pops, zooms or end.
        val defined = Regex("^(\\w+) ::=", RegexOption.MULTILINE).findAll(g).map { it.groupValues[1] }.toSet()
        val used = Regex("\\bs\\d+\\b").findAll(g).map { it.value }.toSet()
        assertTrue(defined.containsAll(used))
        assertTrue(g.contains("s31 ::= plain s31 | \"end\""))
    }

    /** Writes sample prompts and the grammar for the "Smart edit sample" workflow, which runs the real model on them. */
    @Test
    fun dump_samples_for_ci() {
        val dir = File("build/smart").apply { mkdirs() }
        File(dir, "grammar.gbnf").writeText(SmartPlanner.GRAMMAR)
        for (think in listOf(false, true)) {
            val sub = File(dir, if (think) "nothink" else "plain").apply { mkdirs() }
            SAMPLES.forEach { (name, text) ->
                val language = SmartPlanner.languageName(LANGS[name] ?: "en", roman = true)
                File(sub, "$name.prompt").writeText(SmartPlanner.prompt(SmartPlanner.lines(words(text)), skipThinking = think, language = language))
            }
        }
        assertTrue(File(dir, "plain/business.prompt").length() > 500)
    }

    @Test
    fun names_languages_for_the_prompt() {
        assertEquals("Spanish", SmartPlanner.languageName("es", roman = true))
        assertEquals("Portuguese", SmartPlanner.languageName("pt", roman = false))
        assertTrue(SmartPlanner.languageName("ur", roman = true)!!.startsWith("Roman Urdu"))
        assertEquals("Urdu", SmartPlanner.languageName("ur", roman = false))
        assertEquals(null, SmartPlanner.languageName("auto", roman = true))
    }

    companion object {
        /** Whisper language codes of the samples; the rest are English. */
        val LANGS = mapOf("hinglish" to "hi", "spanish" to "es", "portuguese" to "pt")

        val SAMPLES = mapOf(
            "business" to "Two years ago I started a side hustle with just fifty dollars. My family thought it was a waste of time. " +
                "I was working a full time job and coming home exhausted. Then I opened a small online store selling phone cases. " +
                "The first three months I barely made anything. I made 300 dollars in month four and I almost quit. " +
                "So I changed three things. Better product photos, faster shipping, and replying to every single customer. " +
                "Last month the store did ten thousand dollars in sales. Honestly consistency beats talent every single time. " +
                "If you're thinking about starting, start small and start today. Follow for part two where I show my exact suppliers.",
            "hinglish" to "Dosto aaj main aapko bataunga ke maine apna pehla business kaise start kiya. Mere paas paisa nahi tha bilkul. " +
                "Maine ghar se chai ka stall lagaya college ke bahar. Pehle hafte sirf das customer aaye. " +
                "Phir maine Instagram pe reels daalni shuru ki. Ek reel viral ho gayi aur agle din line lag gayi. " +
                "Ab mere teen stall hain aur paanch log kaam karte hain. Sabse bada sabak ye hai ke galti se mat daro. " +
                "Comment karo agar aap bhi business start karna chahte ho.",
            "cooking" to "Okay this is the easiest dinner I make every week. One pan, fifteen minutes. " +
                "First, chicken thighs skin side down until they are golden. Then garlic, lemon and a little honey. " +
                "My kids usually hate chicken but they asked for seconds. Honestly the secret is not touching the pan. " +
                "Try it tonight and tell me in the comments how it went.",
            "travel" to "I spent three days in Istanbul with only two hundred dollars. Day one, I walked the old city and ate simit for breakfast. " +
                "The ferry across the Bosphorus costs less than a dollar and the view is unreal. " +
                "I almost missed my flight because I got lost in the Grand Bazaar. " +
                "Best tip, stay in Kadikoy, it is cheaper and the food is better. Follow for the full guide.",
            "study" to "I went from failing math to getting an A in one semester. Here is what changed. " +
                "I stopped rereading my notes and started doing practice questions. I studied in fifty minute blocks with my phone in another room. " +
                "And every Sunday I taught the week's topic to my little sister. If you remember one thing, testing yourself beats rereading. " +
                "Save this before your next exam.",
            "gaming" to "This is how I finally reached the top rank after two years stuck in gold. " +
                "I stopped playing ten games a day and played three focused ones instead. I recorded every loss and watched it back. " +
                "The biggest change was turning off voice chat with angry teammates. Last night I hit the top rank. Subscribe if you want my settings.",
            "spanish" to "Hace un año abrí mi pastelería desde casa con solo cien dólares. Al principio vendía tres pasteles por semana. " +
                "Empecé a subir videos haciendo los pasteles y uno se hizo viral. Ahora tengo pedidos todos los días y contraté a mi hermana. " +
                "El secreto es mostrar el proceso, no solo el resultado. Sígueme para ver cómo hago mi pastel de chocolate.",
            "portuguese" to "Eu acordo às cinco da manhã há trezentos dias seguidos. No começo foi horrível, eu dormia no sofá à tarde. " +
                "Então eu comecei a dormir às dez da noite e deixar o celular fora do quarto. Agora eu leio, treino e trabalho antes das oito. " +
                "A disciplina começa na noite anterior. Salva esse vídeo e me segue para mais dicas.",
            "fitness" to "I lost twenty kilos in six months without a gym membership. Here is exactly what I did. " +
                "First, I walked ten thousand steps every single day. Second, I stopped drinking my calories, no soda, no juice. " +
                "Third, I slept eight hours, which nobody talks about. The biggest mistake people make is trying to change everything at once. " +
                "Pick one habit and own it for two weeks. Save this video so you don't forget.",
        )
    }
}
