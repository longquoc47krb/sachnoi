package app.sachnoi.text.phonemizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MissingSyllablesTest {
    private val p = VietnamesePhonemizer.instance

    @Test
    fun `the Latin eth written for capital D-stroke is read as D-stroke`() {
        val eth = "\u00D0"
        assertEquals(p.phonemize("Vũ Đại"), p.phonemize("Vũ ${eth}ại"))
        assertEquals(p.phonemize("ĐÀ NẴNG"), p.phonemize("${eth}À NẴNG"))
        assertTrue(p.isFullyKnown("Vũ ${eth}ại"))
        assertTrue(p.phonemize("Vũ ${eth}ại").contains('ɗ'))
    }

    @Test
    fun `a syllable the table lacks is said like its close relative with the glide`() {
        for (word in listOf("hoạch", "khoách", "loạch", "xoạch")) {
            assertTrue(word, p.isFullyKnown(word))
            val plain = p.phonemize(word.replace("oa", "a").replace("oá", "á").replace("oạ", "ạ"))
            val said = p.phonemize(word)
            assertTrue("$word $said", said.contains('w'))
            assertEquals(word, plain.replaceFirst("ˈ", "wˈ"), said)
        }
        assertTrue(p.isFullyKnown("kế hoạch"))
    }

    @Test
    fun `a doubled o of loanwords is said as one o`() {
        assertEquals(p.phonemize("sóc"), p.phonemize("soóc"))
        assertEquals(p.phonemize("bong"), p.phonemize("boong"))
        assertTrue(p.isFullyKnown("soóc"))
    }

    @Test
    fun `a real foreign word is still spelled`() {
        assertTrue(!p.isFullyKnown("xyz"))
    }
}
