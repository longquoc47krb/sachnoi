package app.sachnoi.text.english

import app.sachnoi.text.phonemizer.VietnamesePhonemizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishToVietnameseTest {
    private val phonemizer = VietnamesePhonemizer.instance
    private val vi = EnglishToVietnamese({ phonemizer.isFullyKnown(it) })

    @Test
    fun `common words read the Vietnamese way`() {
        val samples =
            listOf(
                "machine",
                "learning",
                "internet",
                "python",
                "alice",
                "wonderland",
                "string",
                "street",
                "hello",
                "facebook",
                "check",
                "queen",
                "computer",
                "world",
                "the",
                "rabbit",
                "wizard",
            )
        for (w in samples) println("$w → ${vi.word(w)}")
        assertEquals("in tơ nét", vi.word("internet"))
        assertEquals("lơ ninh", vi.word("learning"))
        assertEquals("mơ sin", vi.word("machine"))
    }

    @Test
    fun `every produced syllable is one the voice knows`() {
        val words =
            listOf(
                "machine",
                "learning",
                "Python",
                "Alice",
                "Wonderland",
                "strength",
                "rhythm",
                "queue",
                "Xavier",
                "Zuckerberg",
                "Kubernetes",
                "Hermione",
                "Dumbledore",
                "throughout",
                "squirrel",
                "yacht",
            )
        for (w in words) {
            val out = vi.word(w)
            println("$w → $out")
            assertTrue("$w → $out", out.split(' ').all { phonemizer.isFullyKnown(it) })
        }
    }

    @Test
    fun `words missing from the dictionary use spelling rules`() {
        val out = vi.word("Zorblax")
        println("Zorblax → $out")
        assertTrue(out.isNotBlank() && out.split(' ').all { phonemizer.isFullyKnown(it) })
    }

    @Test
    fun `text keeps punctuation and spacing`() {
        assertEquals("in tơ nét, mơ sin!", vi.text("internet, machine!"))
    }
}
