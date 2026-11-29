package app.sachnoi.text.normalizer

import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.Normalizer

class PronunciationDictionaryTest {
    private val dict =
        PronunciationDictionary(
            mapOf(
                "COVID" to "cô vít",
                "Đắk Lắk" to "Đắc Lắc",
                "Lắk" to "lắc",
                "TP" to "thành phố",
                "  " to "bỏ qua",
                "rỗng" to " ",
            ),
        )

    @Test
    fun `replaces whole words ignoring case`() {
        assertEquals("Dịch cô vít lan rộng", dict.apply("Dịch COVID lan rộng"))
        assertEquals("cô vít-19", dict.apply("covid-19"))
    }

    @Test
    fun `never matches inside a longer word`() {
        assertEquals("COVIDS và TPHCM", dict.apply("COVIDS và TPHCM"))
    }

    @Test
    fun `longest term wins`() {
        assertEquals("Tỉnh Đắc Lắc, xã lắc", dict.apply("Tỉnh Đắk Lắk, xã Lắk"))
    }

    @Test
    fun `vietnamese case folding works`() {
        assertEquals("Đắc Lắc", dict.apply("ĐẮK LẮK"))
    }

    @Test
    fun `decomposed input matches composed terms`() {
        val nfd = Normalizer.normalize("Đắk Lắk", Normalizer.Form.NFD)
        assertEquals("Đắc Lắc", dict.apply(nfd))
    }

    @Test
    fun `blank entries are ignored`() {
        assertEquals(4, dict.size)
        assertEquals("rỗng", dict.apply("rỗng"))
        assertEquals("abc", PronunciationDictionary.EMPTY.apply("abc"))
    }
}
