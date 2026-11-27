package app.sachnoi.feature.reader

import android.content.Context
import app.sachnoi.core.model.BookFormat
import app.sachnoi.parser.api.BookParser
import app.sachnoi.parser.epub.EpubParser
import app.sachnoi.parser.pdf.PdfParser
import app.sachnoi.text.normalizer.SentenceSplitter
import app.sachnoi.text.normalizer.UnicodeNormalizer
import java.io.File
import kotlin.system.measureTimeMillis

/** Shared by the PoC screen and the debug scan receiver: parsing + sentence splitting. */
class BookCorpusScanner(
    private val context: Context,
) {
    private val splitter = SentenceSplitter()

    /** adb push books here: /sdcard/Android/data/<app id>/files/books */
    val testDir: File? get() = context.getExternalFilesDir("books")

    fun testFiles(): List<File> =
        testDir
            ?.walkTopDown()
            ?.filter { it.isFile && BookFormat.fromFileName(it.name) in SUPPORTED }
            ?.sortedBy { it.name }
            ?.toList()
            .orEmpty()

    fun parserFor(file: File): BookParser =
        when (BookFormat.fromFileName(file.name)) {
            BookFormat.EPUB -> EpubParser()
            BookFormat.PDF -> PdfParser(context)
            else -> throw IllegalArgumentException("Chưa hỗ trợ định dạng: ${file.extension}")
        }

    fun sentencesOf(text: String): List<String> =
        text
            .lineSequence()
            .map { UnicodeNormalizer.normalize(it) }
            .flatMap { line -> splitter.split(line).map { it.text } }
            .toList()

    /**
     * Opens every file, reads every chapter and splits sentences. Returns a text table and,
     * per file, the first [sampleSentences] sentences of the first chapter that has text.
     */
    suspend fun scan(sampleSentences: Int = 0): String {
        val table = StringBuilder("%-40s %4s %9s %6s %6s %s\n".format("file", "chap", "chars", "sent", "ms", "notes"))
        val samples = StringBuilder()
        for (file in testFiles()) {
            var chapters = 0
            var chars = 0
            var sentences = 0
            var emptyChapters = 0
            var nfdChars = 0
            var sample: List<String> = emptyList()
            var error: String? = null
            val ms =
                measureTimeMillis {
                    try {
                        parserFor(file).open(file).use { book ->
                            chapters = book.chapterCount
                            repeat(book.chapterCount) { i ->
                                val text = book.chapterText(i)
                                chars += text.length
                                nfdChars += text.count { it in COMBINING_MARKS }
                                val s = sentencesOf(text)
                                sentences += s.size
                                if (s.isEmpty()) emptyChapters++
                                if (sample.isEmpty() && s.size >= sampleSentences) sample = s.take(sampleSentences)
                            }
                        }
                    } catch (e: Exception) {
                        error = "${e.javaClass.simpleName}: ${e.message}"
                    }
                }
            val notes =
                buildList {
                    error?.let { add("ERROR $it") }
                    if (emptyChapters > 0) add("$emptyChapters chương rỗng")
                    if (nfdChars > 0) add("$nfdChars dấu tổ hợp (NFD) trước khi chuẩn hoá")
                }.joinToString("; ")
            table.append("%-40s %4d %9d %6d %6d %s\n".format(file.name.take(40), chapters, chars, sentences, ms, notes))
            if (sample.isNotEmpty()) {
                samples.append("\n## ${file.name}\n")
                sample.forEach { samples.append("- ").append(it).append('\n') }
            }
        }
        return table.toString() + samples
    }

    private companion object {
        val SUPPORTED = setOf(BookFormat.EPUB, BookFormat.PDF)
        val COMBINING_MARKS = setOf('̀', '́', '̃', '̉', '̣', '̂', '̆', '̛')
    }
}
