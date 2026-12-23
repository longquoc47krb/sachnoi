package app.sachnoi.text.phonemizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Normalizer

class VietnamesePhonemizerTest {
    private val phonemizer = VietnamesePhonemizer.instance

    /** 498 sentences from three books, phonemized by espeak-ng (vi) — must match exactly. */
    @Test
    fun `matches espeak-ng on golden sentences`() {
        val cases =
            checkNotNull(javaClass.getResource("/phonemizer-golden.txt"))
                .readText()
                .lines()
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .map { it.split(" ⇒ ").let { p -> p[0] to p[1] } }
        // espeak switches to English for foreign names ("(en)…(vi)" markers): the Vietnamese
        // voice cannot say those phonemes anyway, so we spell such words instead and only
        // require exact output for sentences espeak kept in Vietnamese.
        val (foreign, vietnamese) = cases.partition { "(en)" in it.second }
        foreign.forEach { (sentence, _) -> assertTrue(phonemizer.phonemize(sentence).isNotEmpty()) }
        val failures =
            vietnamese.mapNotNull { (sentence, expected) ->
                val actual = phonemizer.phonemize(sentence)
                if (actual == expected) null else "  $sentence\n    expected: $expected\n    actual:   $actual"
            }
        println(
            "golden: ${vietnamese.size - failures.size}/${vietnamese.size} exact; ${foreign.size} with foreign names spelled",
        )
        assertTrue("${failures.size} mismatches:\n" + failures.take(15).joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun `output is NFD with clause punctuation attached`() {
        val p = phonemizer.phonemize("Hòa bình, tự do!")
        assertEquals(Normalizer.normalize(p, Normalizer.Form.NFD), p)
        assertTrue(p, p.contains(",") && p.endsWith("!"))
        assertEquals(phonemizer.phonemize("hòa"), phonemizer.phonemize("hoà"))
        assertEquals(phonemizer.phonemize("thủy"), phonemizer.phonemize("thuỷ"))
    }

    @Test
    fun `foreign words are read letter by letter and nothing crashes`() {
        assertTrue(phonemizer.phonemize("Alice").isNotEmpty())
        assertTrue(!phonemizer.isFullyKnown("Alice"))
        assertTrue(phonemizer.isFullyKnown("Bắt đầu từ gà gáy một tiếng"))
        assertEquals("", phonemizer.phonemize("… — “ ”"))
    }

    /** Every phoneme the table can produce must exist in the Piper token set, or sherpa-onnx drops it. */
    @Test
    fun `every table phoneme is a Piper token`() {
        val tokens =
            checkNotNull(javaClass.getResource("/piper-tokens.txt"))
                .readText()
                .lines()
                .filter { it.isNotEmpty() }
                .map { line -> line.substring(0, line.lastIndexOf(' ')) }
                .flatMap { t -> t.codePoints().toArray().toList() }
                .toSet()
        val table = checkNotNull(VietnamesePhonemizer::class.java.getResource("vi_syllables.tsv")).readText()
        val used =
            table
                .lines()
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .flatMap { line ->
                    Normalizer
                        .normalize(line.substringAfter('\t'), Normalizer.Form.NFD)
                        .codePoints()
                        .toArray()
                        .toList()
                }.toSet()
        val missing = (used - tokens).map { "U+%04X '%s'".format(it, String(Character.toChars(it))) }
        assertTrue("phonemes missing from tokens.txt: $missing", missing.isEmpty())
    }

    @Test
    fun `rhymes missing from the table are built from the open syllable and the final`() {
        assertEquals("hˈy2m", Normalizer.normalize(phonemizer.phonemize("hừm"), Normalizer.Form.NFC))
        assertTrue(phonemizer.isFullyKnown("Hừm, ừm, hửm"))
    }
}
