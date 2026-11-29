package app.sachnoi.text.normalizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The fixed reading benchmark (src/test/resources/benchmark): prose, dialogue, proper names,
 * numbers and symbols, tricky punctuation, many line breaks, and a long text. The text side of the
 * pipeline (sentences, paragraphs, pause kinds, inner clauses, repeated headings, what the engine
 * is given) is written to `golden.txt` so every upgrade can be compared before/after: a change in
 * output fails the test and shows the difference.
 *
 * After a deliberate change, regenerate the golden file and review its git diff:
 *     UPDATE_BENCHMARK=1 ./gradlew :text:normalizer-vi:test --tests '*ReadingBenchmarkTest*'
 */
class ReadingBenchmarkTest {
    private val dir = File("text/normalizer-vi/src/test/resources/benchmark")
    private val splitter = SentenceSplitter()

    /** A small dictionary exercising whole-word replacement ("An" must not touch "Anh"). */
    private val dictionary =
        PronunciationDictionary(mapOf("An" to "Ân", "Stanford" to "Xten-pho", "COVID-19" to "cô vít mười chín"))

    @Test
    fun `benchmark output matches the golden file`() {
        val report =
            FILES.joinToString("\n") { name ->
                buildString {
                    append("## ").append(name).append('\n')
                    append(describe(File(dir, name).readText()))
                }
            }
        val golden = File(dir, "golden.txt")
        if (System.getenv("UPDATE_BENCHMARK") == "1" || !golden.isFile) {
            golden.writeText(report)
            println("benchmark: wrote ${golden.path}")
            return
        }
        assertEquals(
            "Kết quả bộ văn bản kiểm thử đã đổi; xem diff, rồi UPDATE_BENCHMARK=1 nếu đúng ý",
            golden.readText(),
            report,
        )
    }

    @Test
    fun `long text keeps every word once and in order`() {
        val chapter = FILES.joinToString("\n") { File(dir, it).readText() }
        val book = List(LONG_REPEAT) { chapter }.joinToString("\n")
        val started = System.nanoTime()
        val sentences = book.lines().flatMap { line -> splitter.split(line).map { it.text } }
        val ms = (System.nanoTime() - started) / 1_000_000
        // No word lost, none repeated: the words read are exactly the words of the book.
        assertEquals(words(book), sentences.flatMap(::words))
        assertTrue("câu dài quá giới hạn", sentences.all { it.length <= MAX_SENTENCE })
        assertTrue("tách câu quá chậm: $ms ms cho ${sentences.size} câu", ms < MAX_SPLIT_MS)
    }

    @Test
    fun `inner clauses keep every word`() {
        for (name in FILES) {
            File(dir, name).readText().lines().flatMap { splitter.split(it) }.forEach { s ->
                assertEquals(words(s.text), Clauses.split(s.text).flatMap { words(it.text) })
            }
        }
    }

    private fun describe(text: String): String =
        buildString {
            val paragraphs =
                text
                    .lines()
                    .map { line ->
                        splitter.split(line).map { it.text }
                    }.filter { it.isNotEmpty() }
            val sentences = paragraphs.flatten()
            val skipped = RepeatedHeadings.skipped(sentences, bookTitle = null, firstChapter = true)
            var index = 0
            for (paragraph in paragraphs) {
                paragraph.forEachIndexed { i, sentence ->
                    val mark = if (i == 0) "¶" else " "
                    val skip = if (index in skipped) " [bỏ qua: tiêu đề lặp]" else ""
                    append("$mark ${PauseRules.kindOf(sentence)}$skip | $sentence\n")
                    val clauses = Clauses.split(sentence)
                    if (clauses.size > 1) {
                        append("    vế: ")
                            .append(
                                clauses.joinToString(" / ") { c ->
                                    c.text +
                                        (c.pause?.let { " <$it>" } ?: "")
                                },
                            ).append('\n')
                    }
                    append("    đọc: ").append(VietnameseNormalizer.normalize(dictionary.apply(sentence))).append('\n')
                    index++
                }
            }
        }

    private fun words(text: String): List<String> = WORD.findAll(text).map { it.value }.toList()

    private companion object {
        val FILES =
            listOf("van-xuoi.txt", "hoi-thoai.txt", "ten-rieng.txt", "so-ky-hieu.txt", "dau-cau.txt", "xuong-dong.txt")
        val WORD = Regex("""[\p{L}\p{N}]+""")
        const val LONG_REPEAT = 300
        const val MAX_SENTENCE = 300
        const val MAX_SPLIT_MS = 5_000L
    }
}
