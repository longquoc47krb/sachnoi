package app.sachnoi.parser.epub

import app.sachnoi.text.normalizer.SentenceSplitter
import app.sachnoi.text.normalizer.UnicodeNormalizer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.system.measureTimeMillis

/** Runs over testdata/books/epub when present (see testdata/README.md). Prints a summary table. */
class EpubCorpusTest {
    @Test
    fun `all test epubs open and yield text`() {
        val dir = System.getProperty("testdata.dir")?.let { File(it, "epub") }
        assumeTrue("testdata/books/epub not present", dir != null && dir.isDirectory)
        val files = dir!!.listFiles { f -> f.extension == "epub" }!!.sortedBy { it.name }
        assumeTrue(files.isNotEmpty())

        val splitter = SentenceSplitter()
        println("%-42s %5s %4s %9s %8s %6s".format("file", "chap", "toc", "chars", "sent", "ms"))
        for (file in files) {
            var chapters = 0
            var toc = 0
            var chars = 0
            var sentences = 0
            val ms =
                measureTimeMillis {
                    runBlocking {
                        EpubParser().open(file).use { book ->
                            chapters = book.chapterCount
                            toc = book.toc.size
                            repeat(book.chapterCount) { i ->
                                val text = book.chapterText(i)
                                chars += text.length
                                sentences +=
                                    text.lineSequence().sumOf { line ->
                                        splitter.split(UnicodeNormalizer.normalize(line)).size
                                    }
                            }
                        }
                    }
                }
            println("%-42s %5d %4d %9d %8d %6d".format(file.name, chapters, toc, chars, sentences, ms))
            assertTrue("${file.name}: no chapters", chapters > 0)
            assertTrue("${file.name}: no text", chars > 0)
        }
    }
}
