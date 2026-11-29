package app.sachnoi.ocr

import org.junit.Assert.assertEquals
import org.junit.Test

class OcrPostCorrectTest {
    private fun fix(s: String) = OcrPostCorrect.correct(s)

    @Test
    fun `zero inside words becomes o`() {
        // Diacritics cannot be guessed back; the letter is what matters for the reader.
        assertEquals("khong con cho ong", fix("kh0ng c0n ch0 0ng"))
        assertEquals("CON ĐƯỜNG", fix("C0N ĐƯỜNG"))
        assertEquals("(cho),", fix("(ch0),"))
    }

    @Test
    fun `lone zero between words becomes o`() {
        assertEquals("che o đội nón", fix("che 0 đội nón"))
        assertEquals("có 0 đồng.", fix("có 0 đồng."))
    }

    @Test
    fun `numbers and codes are kept`() {
        assertEquals(
            "năm 1915, 10 người, F0, A0, COVID-19, 0,5 MB",
            fix("năm 1915, 10 người, F0, A0, COVID-19, 0,5 MB"),
        )
        assertEquals("Trang 10 và 2020", fix("Trang 10 và 2020"))
    }

    @Test
    fun `letter o between digits becomes zero`() {
        assertEquals("năm 2023 và 105", fix("năm 2o23 và 1O5"))
    }

    @Test
    fun `scanner specks are removed`() {
        val nl = Char(10).toString()
        assertEquals(
            "phải có khăn che đầu." + nl + "Đừng ở trần",
            fix(
                "phải *có khăn che đầu." + nl + "D" + nl + "Đừng ở trần",
            ),
        )
        assertEquals("“Ông nói”", fix("“Ông nói”"))
    }
}
