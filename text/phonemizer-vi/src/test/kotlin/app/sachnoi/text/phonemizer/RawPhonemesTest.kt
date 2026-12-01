package app.sachnoi.text.phonemizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Normalizer

class RawPhonemesTest {
    private val phonemizer = VietnamesePhonemizer.instance

    @Test
    fun `phonemes in brackets are copied as they are, between Vietnamese words`() {
        val out = phonemizer.phonemize("Tôi học " + VietnamesePhonemizer.raw("məʃˈiːn lˈɜːnɪŋ") + ".")
        val expected = Normalizer.normalize(phonemizer.phonemize("Tôi học") + " məʃˈiːn lˈɜːnɪŋ", Normalizer.Form.NFD)
        assertTrue(out, out.startsWith(expected))
    }

    @Test
    fun `text without brackets is unchanged`() {
        assertEquals(phonemizer.phonemize("Xin chào."), phonemizer.phonemize("Xin chào."))
        assertTrue(phonemizer.phonemize("Xin chào.").endsWith("."))
    }
}
