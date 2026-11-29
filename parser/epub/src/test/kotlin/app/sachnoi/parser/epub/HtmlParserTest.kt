package app.sachnoi.parser.epub

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class HtmlParserTest {
    private fun html(
        text: String,
        charset: String = "UTF-8",
    ): File {
        val f = File.createTempFile("page", ".html")
        f.deleteOnExit()
        f.writeBytes(text.toByteArray(charset(charset)))
        return f
    }

    @Test
    fun `chapters start at h1, menus and scripts are not read`() =
        runBlocking {
            val page =
                """
                <html lang="vi"><head><meta charset="utf-8"><title>Truyện ngắn</title>
                <meta name="author" content="Nam Cao"><script>var x = 1;</script></head>
                <body><nav><a href="/">Trang chủ</a></nav>
                <h1>Chương 1</h1><p>Hắn vừa đi vừa chửi.</p><p>Bao giờ cũng thế.</p>
                <h1>Chương 2</h1><p>Hắn về làng.</p>
                </body></html>
                """.trimIndent()
            val book = HtmlParser().open(html(page))
            assertEquals("Truyện ngắn", book.metadata.title)
            assertEquals(listOf("Nam Cao"), book.metadata.authors)
            assertEquals(listOf("Chương 1", "Chương 2"), book.toc.map { it.title })
            val first = book.chapterText(0)
            assertEquals("Chương 1\nHắn vừa đi vừa chửi.\nBao giờ cũng thế.", first)
            assertFalse("Trang chủ" in first || "var x" in first)
        }

    @Test
    fun `the page's declared encoding is used`() =
        runBlocking {
            val page = """<html><head><meta charset="windows-1258"></head><body><p>Ông già.</p></body></html>"""
            assertEquals("Ông già.", HtmlParser().open(html(page, "windows-1258")).chapterText(0))
        }

    @Test
    fun `a page without headings is cut into parts`() =
        runBlocking {
            val paragraphs = (1..30).joinToString("") { "<p>Đoạn văn số $it khá dài để làm đầy một phần.</p>" }
            val book = HtmlParser(chunkChars = 300).open(html("<html><body>$paragraphs</body></html>"))
            assertEquals("Phần 1", book.toc.first().title)
            assertEquals(30, (0 until book.chapterCount).sumOf { runBlocking { book.chapterText(it) }.lines().size })
        }
}
