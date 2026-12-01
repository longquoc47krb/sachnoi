package app.sachnoi.text.english

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishIpaTest {
    private val ipa = EnglishIpa.instance

    @Test
    fun `dictionary words get English sounds with their own stress`() {
        assertEquals("məʃˈiːn", ipa.word("machine"))
        assertEquals("mədɹˈɪd", ipa.word("Madrid"))
        assertEquals("stˈænfɚd", ipa.word("Stanford"))
        assertEquals("θˈɪŋk", ipa.word("think"))
    }

    @Test
    fun `words missing from the dictionary are guessed and stressed on their first vowel`() {
        val guessed = ipa.word("zorbaxle")
        assertTrue(guessed != null && guessed.contains('ˈ'))
        assertNull(ipa.word("123"))
    }

    @Test
    fun `a phrase becomes space-separated words`() {
        assertEquals("məʃˈiːn lˈɜːnɪŋ", ipa.text("machine learning"))
    }

    @Test
    fun `the respelling keeps working without stress digits`() {
        // The Vietnamese respelling reads the same dictionary; stress digits must not leak into it.
        assertTrue(Pronunciations.cmudict.lookup("machine")!!.none { p -> p.any { it.isDigit() } })
    }
}
