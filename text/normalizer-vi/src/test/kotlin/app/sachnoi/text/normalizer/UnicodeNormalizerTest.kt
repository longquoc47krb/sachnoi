package app.sachnoi.text.normalizer

import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.Normalizer

class UnicodeNormalizerTest {
    @Test
    fun `decomposed Vietnamese is composed to NFC`() {
        val nfd = Normalizer.normalize("Tiếng Việt hoà nhập", Normalizer.Form.NFD)
        val result = UnicodeNormalizer.normalize(nfd)
        assertEquals("Tiếng Việt hoà nhập", result)
        assertEquals(Normalizer.normalize(result, Normalizer.Form.NFC), result)
    }

    @Test
    fun `whitespace including nbsp and zero-width space is collapsed`() {
        assertEquals("một hai ba", UnicodeNormalizer.normalize("  một  hai​\n\tba "))
    }
}
