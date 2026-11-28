package app.sachnoi.parser.pdf

import app.sachnoi.parser.pdf.PdfTextCleaner.PARAGRAPH_END
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfTextCleanerTest {
    private val p = PARAGRAPH_END

    private fun page(
        n: Int,
        vararg body: String,
    ) = listOf("TẮT ĐÈN", *body, "Tắt đèn — bản thử nghiệm", "$n").joinToString("\n")

    @Test
    fun `repeated header footer and page numbers are removed`() {
        val pages = (1..4).map { page(it, "Câu ở trang $it.$p") }
        assertEquals(
            (1..4).joinToString("\n") { "Câu ở trang $it." },
            PdfTextCleaner.clean(pages),
        )
    }

    @Test
    fun `header with changing page number is still recognised`() {
        val pages = (1..5).map { "Chương 3 — trang ${it + 40}\nNội dung $it.$p" }
        assertEquals((1..5).joinToString("\n") { "Nội dung $it." }, PdfTextCleaner.clean(pages))
    }

    @Test
    fun `body text that repeats only twice is kept`() {
        val pages = listOf("Xin chào.$p", "Xin chào.$p", "Khác.$p")
        assertEquals("Xin chào.\nXin chào.\nKhác.", PdfTextCleaner.clean(pages))
    }

    @Test
    fun `wrapped lines and hyphenated words are joined`() {
        val pages = listOf("This is a hyphen-\nated word and a wrapped\nline.$p\nNext paragraph.$p")
        assertEquals("This is a hyphenated word and a wrapped line.\nNext paragraph.", PdfTextCleaner.clean(pages))
    }

    @Test
    fun `hyphen before capital or digit is kept`() {
        val pages = listOf("Hà Nội-\nSài Gòn và Wi-\nFi.$p")
        assertEquals("Hà Nội- Sài Gòn và Wi- Fi.", PdfTextCleaner.clean(pages))
    }

    @Test
    fun `paragraph continues across page break mid sentence`() {
        val pages = listOf("Bắt đầu từ gà gáy một tiếng, trâu bò lục tục kéo", "thợ cày đến đoạn đường.$p\nCâu mới.$p")
        assertEquals(
            "Bắt đầu từ gà gáy một tiếng, trâu bò lục tục kéo thợ cày đến đoạn đường.\nCâu mới.",
            PdfTextCleaner.clean(pages),
        )
    }

    @Test
    fun `context pages help recognise headers in a short chapter`() {
        val chapter = listOf(page(10, "Một.$p"))
        val context = listOf(page(8, "x.$p"), page(9, "y.$p"), page(11, "z.$p"))
        assertEquals("Một.", PdfTextCleaner.clean(chapter, context))
    }

    @Test
    fun `page number formats`() {
        listOf("12", "- 12 -", "Trang 12", "Page 3 of 10", "12/141", "xiv", "[ 7 ]").forEach { n ->
            assertEquals(n, "Nội dung.", PdfTextCleaner.clean(listOf("Nội dung.$p\n$n")))
        }
    }
}
