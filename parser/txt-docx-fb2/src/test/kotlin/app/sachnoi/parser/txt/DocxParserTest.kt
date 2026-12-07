package app.sachnoi.parser.txt

import app.sachnoi.parser.api.UnsupportedBookException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocxParserTest {
    private val ns = """xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main""""

    private fun p(
        text: String,
        style: String? = null,
    ) = "<w:p>" + (style?.let { "<w:pPr><w:pStyle w:val=\"$it\"/></w:pPr>" } ?: "") +
        "<w:r><w:t xml:space=\"preserve\">$text</w:t></w:r></w:p>"

    private fun docx(
        body: String,
        styles: String? = null,
        core: String? = null,
    ): File {
        val f = File.createTempFile("test", ".docx")
        f.deleteOnExit()
        ZipOutputStream(f.outputStream()).use { z ->
            fun put(
                name: String,
                text: String,
            ) {
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray())
                z.closeEntry()
            }
            put("word/document.xml", "<w:document $ns><w:body>$body</w:body></w:document>")
            styles?.let { put("word/styles.xml", "<w:styles $ns>$it</w:styles>") }
            core?.let { put("docProps/core.xml", it) }
        }
        return f
    }

    @Test
    fun `chapters start at Word headings, found by style name in a Vietnamese Word`() =
        runBlocking {
            // Vietnamese Word names the style id "u1"; its name stays "heading 1".
            val styles = """<w:style w:styleId="u1"><w:name w:val="heading 1"/></w:style>"""
            val body =
                p("Lời nói đầu ngắn.") +
                    p("Chương một", "u1") + p("Ngày xưa có một ông vua.") +
                    p("Chương hai", "u1") + p("Ông có ba người con.")
            val core =
                """<cp:coreProperties xmlns:cp="x" xmlns:dc="http://purl.org/dc/elements/1.1/">""" +
                    """<dc:title>Truyện cổ</dc:title><dc:creator>Khuyết danh</dc:creator></cp:coreProperties>"""
            val book = DocxParser().open(docx(body, styles, core))
            assertEquals("Truyện cổ", book.metadata.title)
            assertEquals(listOf("Khuyết danh"), book.metadata.authors)
            assertEquals(listOf("Chương một", "Chương hai"), book.toc.map { it.title })
            assertEquals("Chương một\nNgày xưa có một ông vua.", book.chapterText(0))
        }

    @Test
    fun `runs are joined, deleted text and empty paragraphs are skipped, tables read cell by cell`() =
        runBlocking {
            val body =
                "<w:p><w:r><w:t>Xin </w:t></w:r><w:r><w:t>chào</w:t><w:tab/><w:t>bạn.</w:t></w:r>" +
                    "<w:del><w:r><w:delText>chữ đã xoá</w:delText></w:r></w:del></w:p>" +
                    "<w:p></w:p>" +
                    "<w:tbl><w:tr><w:tc>${p("Ô một.")}</w:tc><w:tc>${p("Ô hai.")}</w:tc></w:tr></w:tbl>"
            val text = DocxParser().open(docx(body)).chapterText(0)
            assertEquals("Xin chào bạn.\nÔ một.\nÔ hai.", text)
            assertFalse("xoá" in text)
        }

    @Test
    fun `without headings, chapter lines like a TXT book split it`() =
        runBlocking {
            val body = p("Chương 1") + p("Mở đầu câu chuyện.") + p("Chương 2") + p("Kết thúc câu chuyện.")
            assertEquals(listOf("Chương 1", "Chương 2"), DocxParser().open(docx(body)).toc.map { it.title })
        }

    @Test
    fun `a file that is not a docx is refused with a clear message`() {
        val f = File.createTempFile("old", ".docx").apply { writeText("not a zip") }
        val e = runCatching { runBlocking { DocxParser().open(f) } }.exceptionOrNull()
        assertTrue(e is UnsupportedBookException)
    }

    @Test
    fun `a scanned book's running heads are cut and a paragraph split by a page break is joined`() =
        runBlocking {
            val head = listOf("12 ! CHẾT VÌ CHỨNG KHOÁN", "14 ¡ CHẾT VÌ CHỦNG KHOÁN", "16 l CHẾT VÌ CHỨNG KHOÁN")
            val body =
                (0 until 10).joinToString("") { i ->
                    p("Đoạn $i kết thúc dở dang và") + p("${head[i % 3]} tiếp tục sang trang sau.") + p("Câu mới của đoạn $i.")
                }
            val text = DocxParser().open(docx(body)).chapterText(0)
            assertFalse("CHẾT VÌ" in text)
            assertTrue("Đoạn 0 kết thúc dở dang và tiếp tục sang trang sau." in text.lines())
            assertTrue("Câu mới của đoạn 9." in text.lines())
        }

    @Test
    fun `a running head with the page number after the title is cut too`() =
        runBlocking {
            val body =
                (0 until 10).joinToString("") { i ->
                    p("Đoạn $i kết thúc dở dang và") +
                        p("HOÀN THIỆN LÝ THUYẾT THỊ TRƯỜNG I ${300 + i}") +
                        p("tiếp tục sang trang sau.") +
                        p("Câu mới của đoạn $i.")
                }
            val text = DocxParser().open(docx(body)).chapterText(0)
            assertFalse("HOÀN THIỆN" in text)
            assertTrue("Đoạn 0 kết thúc dở dang và tiếp tục sang trang sau." in text.lines())
        }

    @Test
    fun `a running head that OCR misread on some pages is cut too`() =
        runBlocking {
            val head = listOf("12 ! CHẾT VÌ CHỨNG KHOÁN", "14 ! CHẾT VĨÌ CHỨNG KHOÁN", "16 ! CHẾT VÌ CHỨNG KHOÁN")
            val body =
                (0 until 14).joinToString("") { i ->
                    p("Đoạn $i kết thúc dở dang và") + p("${head[i % 3]} tiếp tục sang trang sau.") + p("Câu mới của đoạn $i.")
                }
            val text = DocxParser().open(docx(body)).chapterText(0)
            assertFalse("CHẾT" in text)
            assertTrue("Đoạn 1 kết thúc dở dang và tiếp tục sang trang sau." in text.lines())
        }

    @Test
    fun `a scanned book under one heading is split at its OCR chapter titles`() =
        runBlocking {
            val styles =
                """<w:style w:styleId="Title"><w:name w:val="Title"/></w:style>""" +
                    """<w:style w:styleId="Heading1"><w:name w:val="heading 1"/></w:style>"""
            fun page(
                head: String,
                n: Int,
            ) = (0 until 9).joinToString("") { k -> p("$head ! ${100 + n * 10 + k} Lời kể thứ $n.$k của chương này khá dài dòng.") }
            val body =
                p("Tên sách", "Title") + p("LỜI NÓI ĐẦU", "Heading1") + p("Lời mở đầu ngắn.") +
                    p("* Chương 1 #") + p("Con gấu vĩ đại của Phố Wall") + page("CON GẤU VĨ ĐẠI CỦA PHỐ WALL", 1) +
                    p("Vụ sập sàn năm 1929") + page("VỤ SẬP SÀN NĂM 1929", 2) +
                    p("* Cbương 3 * Ông Vua Bông") + page("ÔNG VUA BÔNG", 3)
            val book = DocxParser(chunkChars = 300, maxChapterChars = 600).open(docx(body, styles))
            val titles = book.toc.map { it.title }
            assertTrue(titles.toString(), "Con gấu vĩ đại của Phố Wall" in titles)
            assertTrue(titles.toString(), "Vụ sập sàn năm 1929" in titles)
            assertTrue(titles.toString(), "Ông Vua Bông" in titles)
            assertFalse(titles.toString(), titles.any { it.startsWith("LỜI NÓI ĐẦU · phần") && titles.indexOf(it) > 2 })
        }

    @Test
    fun `an all-capitals line that occurs a few times is not taken for a running head`() =
        runBlocking {
            val body = (0 until 3).joinToString("") { p("5 ! GIÁ CỔ PHIẾU TĂNG VỌT. Chuyện kể $it.") }
            assertEquals(3, DocxParser().open(docx(body)).chapterText(0).lines().size)
        }

    @Test
    fun `a book whose only headings are a title and a first heading is not one huge chapter`() =
        runBlocking {
            val styles =
                """<w:style w:styleId="Title"><w:name w:val="Title"/></w:style>""" +
                    """<w:style w:styleId="Heading1"><w:name w:val="heading 1"/></w:style>"""
            val long = (0 until 40).joinToString("") { p("Đoạn văn số $it của cuốn sách rất dài, nói về chứng khoán.") }
            val body = p("Tên sách", "Title") + p("Lời nói đầu", "Heading1") + long
            val book = DocxParser(chunkChars = 300, maxChapterChars = 1_000).open(docx(body, styles))
            assertTrue("expected several chapters, got ${book.chapterCount}", book.chapterCount > 3)
            assertTrue(book.toc.any { it.title.startsWith("Lời nói đầu · phần") })
            // Nothing lost, nothing repeated.
            val all = buildString { for (i in 0 until book.chapterCount) appendLine(book.chapterText(i)) }
            assertEquals(40, Regex("Đoạn văn số").findAll(all).count())
        }
}
