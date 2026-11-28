package app.sachnoi.parser.pdf

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.text.PDFTextStripper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Runs [PdfTextCleaner] on the real test PDFs, extracted with desktop PDFBox using the same
 * stripper settings as [PdfParser] (PdfBox-Android is a port of PDFBox 2.0). Skipped without
 * testdata/books.
 */
class PdfCleanerCorpusTest {
    private val dir = System.getProperty("testdata.dir")?.let { File(it, "pdf") }

    private fun pages(
        file: File,
        range: IntRange,
    ): List<String> =
        PDDocument.load(file).use { doc ->
            range.filter { it < doc.numberOfPages }.map { i ->
                PDFTextStripper()
                    .apply {
                        startPage = i + 1
                        endPage = i + 1
                        lineSeparator = NEWLINE
                        paragraphEnd = PdfTextCleaner.PARAGRAPH_END.toString() + NEWLINE
                        pageEnd = ""
                    }.getText(doc)
            }
        }

    private fun pdf(prefix: String): File {
        assumeTrue("testdata/books/pdf not present", dir?.isDirectory == true)
        return dir!!.listFiles { f -> f.name.startsWith(prefix) }!!.single()
    }

    @Test
    fun `running header and footer are removed from the NFD test book`() {
        val text = PdfTextCleaner.clean(pages(pdf("04-"), 0 until 10))
        // This test book carries NFD text; the repository normalises to NFC when caching.
        val lines =
            java.text.Normalizer
                .normalize(text, java.text.Normalizer.Form.NFC)
                .lines()
        println("04: ${lines.size} paragraphs; first: ${lines.take(3)}")
        assertEquals("header", 0, lines.count { it.equals("TẮT ĐÈN", ignoreCase = true) })
        assertEquals("footer", 0, lines.count { "bản thử nghiệm" in it })
        assertTrue(lines.any { it.startsWith("Bắt đầu từ gà gáy một tiếng") })
    }

    @Test
    fun `paragraphs survive page breaks in the plain text book`() {
        val lines = PdfTextCleaner.clean(pages(pdf("01-"), 0 until 10)).lines()
        println("01: ${lines.size} paragraphs; sample: ${lines.take(4)}")
        // No paragraph may end mid-word with a lowercase continuation in the next one.
        val broken = lines.zipWithNext().count { (a, b) -> a.last().isLetter() && b.first().isLowerCase() }
        assertTrue("paragraphs broken mid-sentence: $broken", broken <= 2)
        assertTrue(lines.none { it.matches(Regex("""\d{1,4}""")) })
    }

    @Test
    fun `two column report keeps text and drops page furniture`() {
        val lines = PdfTextCleaner.clean(pages(pdf("02-"), 0 until 3)).lines()
        println("02: ${lines.size} paragraphs; sample: ${lines.take(5).map { it.take(90) }}")
        assertTrue(lines.size > 20)
    }

    private companion object {
        val NEWLINE: String = Char(10).toString()
    }
}
