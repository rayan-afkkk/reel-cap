package com.reelcap.app.caption

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UrduRomanTest {
    private val roman = UrduRoman(File("src/main/assets/speech/urdu.txt").reader())

    private fun write(s: String) = roman.write(s.split(' ')).joinToString(" ")

    @Test
    fun speechReadsTheWayPeopleTypeIt() {
        assertEquals("Doctor sahab, mujhe teen hafton se kamar mein dard hai.", write("ڈاکٹر صاحب، مجھے تین ہفتوں سے کمر میں درد ہے۔"))
        assertEquals("Kya aap theek hain? Main bhi theek hoon.", write("کیا آپ ٹھیک ہیں؟ میں بھی ٹھیک ہوں۔"))
        assertEquals("Main bhaga bhaga sadiyon se jaga", write("میں بھاگا بھاگا صدیوں سے جاگا"))
    }

    @Test
    fun wordsWrittenAlikeAreToldApart() {
        assertEquals("Main ne kaam kiya hai", write("میں نے کام کیا ہے"))
        assertEquals("Yeh kya hai?", write("یہ کیا ہے؟"))
        assertEquals("Aap ne kya kiya", write("آپ نے کیا کیا"))
        assertEquals("Agar aap ne abhi tak subscribe nahi kiya", write("اگر آپ نے ابھی تک سبسکرائب نہیں کیا"))
        assertEquals("Main ne socha ke kya karoon", write("میں نے سوچا کہ کیا کروں"))
        assertEquals("Us ne bataya. Aap kya karte hain?", write("اس نے بتایا۔ آپ کیا کرتے ہیں؟"))
        assertEquals("Yeh kaam kal shuru kiya gaya", write("یہ کام کل شروع کیا گیا"))
        assertEquals("Ghar mein koi nahi", write("گھر میں کوئی نہیں"))
        assertEquals("Dosto main aap ko batata hoon", write("دوستو میں آپ کو بتاتا ہوں"))
        assertEquals("Lekin main nahi jata", write("لیکن میں نہیں جاتا"))
    }

    @Test
    fun englishWordsAreInEnglish() {
        assertEquals("Mere channel ko subscribe karein aur video ko like karein.", write("میرے چینل کو سبسکرائب کریں اور ویڈیو کو لائک کریں۔"))
        assertEquals("Social media marketing aur business", write("سوشل میڈیا مارکیٹنگ اور بزنس"))
        assertEquals("A I tools", write("اے آئی ٹولز"))
    }

    /** The pop-ups and big titles find numbers and money by these spellings. */
    @Test
    fun numbersAreSpelledTheWayThePopUpsLookForThem() {
        assertEquals("Ek do teen char paanch das bees pachas sau", write("ایک دو تین چار پانچ دس بیس پچاس سو"))
        assertEquals("Pachas hazaar rupay, do lakh, teen crore", write("پچاس ہزار روپے، دو لاکھ، تین کروڑ"))
        assertEquals("Pehla doosra teesra kabhi galti sach", write("پہلا دوسرا تیسرا کبھی غلطی سچ"))
    }

    @Test
    fun numbersAndEnglishStayAsTheyAre() {
        assertEquals("Sirf 25 din, 3.5% aur AI", write("صرف ۲۵ دن، ۳٫۵٪ اور AI"))
        assertEquals(listOf("Hello", "world."), roman.write(listOf("Hello", "world.")))
        assertEquals(listOf("...", "", "Theek"), roman.write(listOf("...", "", "ٹھیک")))
    }

    @Test
    fun aWordItDoesNotKnowCanStillBeRead() {
        for (w in listOf("کلمبسوں", "فرزانوی", "غزنفرانہ", "مخملینہ", "ٹرامپولین")) {
            val out = roman.write(listOf(w)).single()
            assertTrue("$w: $out", out.length >= 5 && out.all { it in 'a'..'z' || it in 'A'..'Z' } && !Regex("[^aeiouhAEIOUH]{4}").containsMatchIn(out))
        }
    }

    @Test
    fun everyWordOfTheListIsInEnglishLetters() {
        val lines = File("src/main/assets/speech/urdu.txt").readLines()
        val words = lines.takeWhile { it.isNotEmpty() }
        assertTrue(words.size > 15_000)
        for (l in words) {
            val (u, r) = l.split('\t')
            assertTrue(l, u.isNotEmpty() && r.isNotEmpty() && r.all { it in 'a'..'z' || it in 'A'..'Z' || it == ' ' })
        }
    }
}
