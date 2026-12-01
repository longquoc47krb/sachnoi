package app.sachnoi.feature.reader.export

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class BookWritersTest {
    private val cover = ExportImage(byteArrayOf(-1, -40, -1, -32, 1, 2, 3), "image/jpeg", 600, 900)

    private fun meta(withCover: Boolean = true) =
        ExportMeta(
            id = "abc",
            title = "Tôi là Zlatan <Ibrahimović> & \"bạn\"",
            authors = listOf("Zlatan Ibrahimović", "David Lagercrantz"),
            cover = if (withCover) cover else null,
            processingNote = "Nội dung văn bản đã được nhận dạng chữ (OCR) và soát chính tả bằng AI.",
        )

    private val chapters =
        listOf(
            ExportChapter(
                "Phần 1: Thỏa hiệp",
                "Phần 1: Thỏa hiệp",
                listOf(ExportBlock("BARCA LÀ NƠI BUỒN TẺ", heading = true), ExportBlock("Đoạn một có dấu: ở, ữ, ỹ.")),
            ),
            null, // a chapter without text
            ExportChapter("Phần 3", null, listOf(ExportBlock("Đoạn ba\u0007 có ký tự điều khiển."))),
        )

    private fun write(
        writer: BookWriter,
        meta: ExportMeta = meta(),
    ): Map<String, ByteArray> {
        val out = ByteArrayOutputStream()
        val progress = mutableListOf<Int>()
        runBlocking { writer.write(out, meta, chapters.size, { chapters[it] }, { progress += it }) }
        assertEquals(listOf(1, 2, 3), progress)
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                entries[e.name] = zip.readBytes()
            }
        }
        return entries
    }

    private fun parse(bytes: ByteArray) =
        DocumentBuilderFactory
            .newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(ByteArrayInputStream(bytes))

    @Test
    fun `epub has the mimetype first and stored, and well-formed parts`() {
        val out = ByteArrayOutputStream()
        runBlocking { EpubWriter().write(out, meta(), chapters.size, { chapters[it] }) }
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            val first = zip.nextEntry!!
            assertEquals("mimetype", first.name)
            assertEquals(ZipEntry.STORED, first.method)
            assertEquals("application/epub+zip", zip.readBytes().toString(Charsets.US_ASCII))
        }
        val files = write(EpubWriter())
        files
            .filterKeys { it.endsWith(".xhtml") || it.endsWith(".opf") || it.endsWith(".ncx") || it.endsWith(".xml") }
            .forEach { (name, bytes) ->
                runCatching { parse(bytes) }.onFailure { throw AssertionError("$name: ${it.message}", it) }
            }
        assertTrue("OEBPS/images/cover.jpeg" in files)
    }

    @Test
    fun `epub keeps chapter order, skips empty chapters, carries metadata and note`() {
        val files = write(EpubWriter())
        val opf = files.getValue("OEBPS/content.opf").toString(Charsets.UTF_8)
        assertTrue(opf.contains("<dc:language>vi</dc:language>"))
        assertTrue(opf.contains("<dc:creator>Zlatan Ibrahimović</dc:creator>"))
        assertTrue(opf.contains("Tôi là Zlatan &lt;Ibrahimović&gt; &amp; &quot;bạn&quot;"))
        assertTrue(opf.contains("properties=\"cover-image\""))
        assertTrue(opf.contains("dcterms:modified"))
        val spine = Regex("""idref="(c\d+)"""").findAll(opf).map { it.groupValues[1] }.toList()
        assertEquals(listOf("c1", "c2"), spine)
        assertTrue("OEBPS/chapter-0001.xhtml" in files && "OEBPS/chapter-0003.xhtml" in files)
        assertFalse("OEBPS/chapter-0002.xhtml" in files)

        val nav = files.getValue("OEBPS/nav.xhtml").toString(Charsets.UTF_8)
        assertTrue(nav.indexOf("Phần 1: Thỏa hiệp") < nav.indexOf("Phần 3"))
        val c1 = files.getValue("OEBPS/chapter-0001.xhtml").toString(Charsets.UTF_8)
        assertTrue(c1.contains("<h1>Phần 1: Thỏa hiệp</h1>"))
        assertTrue(c1.contains("<h2>BARCA LÀ NƠI BUỒN TẺ</h2>"))
        assertTrue(c1.contains("<p>Đoạn một có dấu: ở, ữ, ỹ.</p>"))
        val c3 = files.getValue("OEBPS/chapter-0003.xhtml").toString(Charsets.UTF_8)
        assertFalse("A chapter without a heading gets none", c3.contains("<h1>"))
        assertFalse(c3.contains('\u0007'))
        val title = files.getValue("OEBPS/title.xhtml").toString(Charsets.UTF_8)
        assertTrue(title.contains("soát chính tả bằng AI"))
        // The note is not inside the chapters.
        assertFalse(c1.contains("soát chính tả"))
    }

    @Test
    fun `docx is a well-formed package with headings, page breaks and the note on the first page`() {
        val files = write(DocxWriter())
        for (part in listOf(
            "[Content_Types].xml",
            "_rels/.rels",
            "word/document.xml",
            "word/styles.xml",
            "word/settings.xml",
            "word/footer1.xml",
            "word/_rels/document.xml.rels",
            "docProps/core.xml",
            "docProps/app.xml",
        )) {
            assertTrue(part, part in files)
            runCatching { parse(files.getValue(part)) }.onFailure { throw AssertionError("$part: ${it.message}", it) }
        }
        assertTrue("word/media/cover.jpeg" in files)
        val doc = files.getValue("word/document.xml").toString(Charsets.UTF_8)
        val note = doc.indexOf("soát chính tả bằng AI")
        val firstChapter = doc.indexOf("Phần 1: Thỏa hiệp")
        assertTrue(note in 0 until firstChapter)
        assertTrue(doc.contains("<w:pStyle w:val=\"Heading1\"/><w:pageBreakBefore/>"))
        assertTrue(
            doc.contains("<w:pStyle w:val=\"Heading2\"/></w:pPr><w:r><w:t xml:space=\"preserve\">BARCA LÀ NƠI BUỒN TẺ"),
        )
        // A chapter without a heading still starts on a new page.
        assertTrue(
            doc.contains(
                "<w:pStyle w:val=\"BodyText\"/><w:pageBreakBefore/></w:pPr><w:r><w:t xml:space=\"preserve\">Đoạn ba",
            ),
        )
        assertTrue(firstChapter < doc.indexOf("Đoạn ba"))
        val styles = files.getValue("word/styles.xml").toString(Charsets.UTF_8)
        assertTrue(styles.contains("Times New Roman") && styles.contains("<w:jc w:val=\"both\"/>"))
        assertTrue(files.getValue("[Content_Types].xml").toString(Charsets.UTF_8).contains("Extension=\"jpeg\""))
    }

    @Test
    fun `docx without a cover has no image part`() {
        val files = write(DocxWriter(), meta(withCover = false))
        assertFalse(files.keys.any { it.startsWith("word/media/") })
        assertFalse(files.getValue("word/_rels/document.xml.rels").toString(Charsets.UTF_8).contains("rIdCover"))
    }

    @Test
    fun `processing note names only what was done`() {
        assertNull(ProcessingStatus(0, null, 0, 10).note)
        assertEquals("Nội dung văn bản đã được nhận dạng chữ (OCR).", ProcessingStatus(85, 85, 0, 22).note)
        assertEquals("Nội dung văn bản đã được soát chính tả bằng AI.", ProcessingStatus(0, null, 22, 22).note)
        assertEquals(
            "Nội dung văn bản đã được nhận dạng chữ (OCR) và soát chính tả bằng AI.",
            ProcessingStatus(85, 85, 22, 22).note,
        )
        assertEquals(
            "Nội dung văn bản: toàn bộ đã được nhận dạng chữ (OCR); 3/22 chương đã được soát chính tả bằng AI.",
            ProcessingStatus(85, 85, 3, 22).note,
        )
        assertEquals("Nội dung văn bản: 10/85 trang đã được nhận dạng chữ (OCR).", ProcessingStatus(10, 85, 0, 22).note)
    }

    @Test
    fun `file names drop characters file systems refuse`() {
        assertEquals(
            "Tôi là Zlatan Ibrahimović.epub",
            ExportFileName.of("Tôi là Zlatan: Ibrahimović?", ExportFormat.EPUB).replace("  ", " "),
        )
        assertEquals("A B.docx", ExportFileName.of("A/B", ExportFormat.DOCX))
        assertEquals("Sach.docx", ExportFileName.of(" <>|  ", ExportFormat.DOCX))
    }
}
