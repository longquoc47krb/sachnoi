package app.sachnoi.parser.pdf

import app.sachnoi.parser.pdf.PdfTextCleaner.PARAGRAPH_END
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun `a quoted caps heading is not split at its opening quote`() {
        assertEquals(
            "RA MẮT TAY TỔ \"SĂN ĐẦU NGƯỜI\"",
            PdfTextCleaner.clean(listOf("RA MẮT TAY TỔ \"SĂN ĐẦU NGƯỜI\"$p")),
        )
        assertEquals("\"MÀY CHẾT ĐI THẰNG KHỐN!\"", PdfTextCleaner.clean(listOf("\"MÀY CHẾT ĐI THẰNG KHỐN!\"$p")))
    }

    @Test
    fun `a site trailer at the end of a chapter is dropped`() {
        val trailer = "www.dtv-ebook.com\nĐào Tiểu Vũ eBook\nKhông có tiêu đề$p"
        val chapter = listOf("Thân bài.$p", "Kết thúc chương.$p\n$trailer", "Tác giả: Ibrahimovic$p")
        assertEquals("Thân bài.\nKết thúc chương.", PdfTextCleaner.clean(chapter))
        // Without the web address: dropped only when it also shows at another chapter's end.
        val noUrl = listOf("Thân bài.$p", "Kết thúc chương.$p\nTự truyện Ibrahimovic$p")
        assertEquals(
            "Thân bài.\nKết thúc chương.",
            PdfTextCleaner.clean(noUrl, listOf("Hết.$p\nTự truyện Ibrahimovic$p")),
        )
        assertEquals("Thân bài.\nKết thúc chương.\nTự truyện Ibrahimovic", PdfTextCleaner.clean(noUrl))
    }

    @Test
    fun `an e-book stamp repeated between chapters is dropped`() {
        val pages = (1..3).map { "Nội dung trang $it.$p\nĐào Tiểu Vũ eBook$p\nTiếp theo trang $it.$p" }
        assertFalse("Đào Tiểu Vũ" in PdfTextCleaner.clean(pages))
    }

    @Test
    fun `OCR'd running headers are dropped although each page reads them differently`() {
        val heads = listOf("TẮT ĐÈN 23", "TAT ĐÉN 25", "TẮT ĐẺN 27", "TẤT ĐÈN 29")
        val feet = listOf("Ngô Tất Tố", "Ngo Tât Tố", "Ngô Tất Tô", "Ngô Tắt Tố")
        val pages =
            heads.indices.map { n ->
                "${heads[n]}$p\nCâu thân bài số $n của trang.$p\n${feet[n]}$p"
            }
        assertEquals(
            (0..3).joinToString("\n") { "Câu thân bài số $it của trang." },
            PdfTextCleaner.clean(pages),
        )
    }

    @Test
    fun `different first lines of pages are kept`() {
        val firsts = listOf("Chương 1", "Chương 12", "Mùa thu năm ấy", "Lời bạt")
        val pages = firsts.map { "$it$p\nNội dung.$p" }
        assertEquals(firsts.joinToString("\n") { "$it\nNội dung." }, PdfTextCleaner.clean(pages))
    }
}
