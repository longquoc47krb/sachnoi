package app.sachnoi.parser.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeaderKeyTest {
    @Test
    fun `shape ignores case, diacritics, numbers and punctuation`() {
        assertEquals("tat den #", HeaderKey.of("TẮT ĐÈN — 123"))
        assertEquals(HeaderKey.of("Ngô Tất Tố"), HeaderKey.of("NGO TAT TO"))
    }

    @Test
    fun `a few misread letters still match, other lines do not`() {
        assertTrue(HeaderKey.similar(HeaderKey.of("Tự truyện Ibrahimovic"), HeaderKey.of("Tư truyên lbrahimovic")))
        assertFalse(HeaderKey.similar(HeaderKey.of("Tự truyện Ibrahimovic"), HeaderKey.of("Mùa thu năm ấy ở Barca")))
        // Short shapes must be equal: one letter is a different word.
        assertFalse(HeaderKey.similar("ba", "bo"))
    }
}
