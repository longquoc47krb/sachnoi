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
}
