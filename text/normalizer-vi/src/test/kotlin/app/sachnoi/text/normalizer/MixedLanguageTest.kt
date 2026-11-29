package app.sachnoi.text.normalizer

import app.sachnoi.text.normalizer.MixedLanguage.Segment
import org.junit.Assert.assertEquals
import org.junit.Test

class MixedLanguageTest {
    /** A tiny stand-in for the phonemizer's syllable table. */
    private val syllables =
        setOf(
            "toi",
            "tôi",
            "học",
            "bằng",
            "và",
            "cô",
            "bé",
            "gặp",
            "in",
            "an",
            "to",
            "me",
            "tom",
            "ha",
            "noi",
            "a",
            "on",
            "là",
        )

    private fun split(s: String) = MixedLanguage.split(s) { it in syllables }

    @Test
    fun `english terms become their own segments`() {
        assertEquals(
            listOf(
                Segment("Tôi học ", false),
                Segment("machine learning", true),
                Segment(" bằng ", false),
                Segment("Python.", true),
            ),
            split("Tôi học machine learning bằng Python."),
        )
    }

    @Test
    fun `function words join english runs`() {
        assertEquals(
            listOf(Segment("Cô bé gặp ", false), Segment("Alice in Wonderland.", true)),
            split("Cô bé gặp Alice in Wonderland."),
        )
    }

    @Test
    fun `vietnamese stays whole`() {
        assertEquals(listOf(Segment("Tôi học và là cô bé.", false)), split("Tôi học và là cô bé."))
        // Unaccented Vietnamese names are syllables; loanwords and acronyms are read the Vietnamese way.
        assertEquals(listOf(Segment("Tom gặp Ha Noi, email, USB.", false)), split("Tom gặp Ha Noi, email, USB."))
    }

    @Test
    fun `segments cover the whole sentence`() {
        val s = "“Python”, tôi học — and Java!"
        assertEquals(s, split(s).joinToString("") { it.text })
    }
}
