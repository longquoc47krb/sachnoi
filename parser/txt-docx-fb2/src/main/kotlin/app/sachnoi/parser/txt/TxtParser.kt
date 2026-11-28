package app.sachnoi.parser.txt

import app.sachnoi.core.model.BookFormat
import app.sachnoi.core.model.BookMetadata
import app.sachnoi.core.model.TocEntry
import app.sachnoi.parser.api.BookParser
import app.sachnoi.parser.api.ParsedBook
import app.sachnoi.parser.api.UnsupportedBookException
import java.io.File

/**
 * Plain-text books: detects the encoding, rebuilds paragraphs from hard-wrapped lines and
 * splits chapters at headings such as "Chương 1", "CHƯƠNG XIV", "Hồi 3", "Phần hai".
 */
class TxtParser(
    private val maxFileBytes: Long = 50L * 1024 * 1024,
    private val fallbackChunkChars: Int = 20_000,
) : BookParser {
    override val supportedFormats = setOf(BookFormat.TXT)

    override suspend fun open(file: File): ParsedBook {
        if (file.length() >
            maxFileBytes
        ) {
            throw UnsupportedBookException("File TXT quá lớn (${file.length() / 1_048_576} MB)")
        }
        val (text, _) = TextDecoding.decode(file.readBytes())
        val paragraphs = TxtStructure.paragraphs(text)
        if (paragraphs.isEmpty()) throw UnsupportedBookException("File TXT không có nội dung")
        val chapters = TxtStructure.chapters(paragraphs, fallbackChunkChars)
        val title = file.nameWithoutExtension.replace('_', ' ').trim()
        return TxtBook(BookMetadata(title = title), chapters)
    }
}

internal data class TxtChapter(
    val title: String,
    val paragraphs: List<String>,
)

private class TxtBook(
    override val metadata: BookMetadata,
    private val chapters: List<TxtChapter>,
) : ParsedBook {
    override val toc: List<TocEntry> = chapters.mapIndexed { i, c -> TocEntry(c.title, i) }
    override val chapterCount: Int get() = chapters.size

    override suspend fun chapterText(chapterIndex: Int): String = chapters[chapterIndex].paragraphs.joinToString("\n")

    override fun close() = Unit
}

internal object TxtStructure {
    private val HEADING =
        Regex(
            """^\s*(chương|hồi|phần|quyển|tập|chapter|part)\s+([0-9]+|[ivxlcdm]+|[\p{L}]+(?:\s+[\p{L}]+)?)\s*[.:\-–—]?.{0,60}$""",
            RegexOption.IGNORE_CASE,
        )
    private val SENTENCE_END = Regex("""[.!?…:;"”»)\]]\s*$""")
    private const val MAX_HEADING_CHARS = 80

    fun isHeading(line: String): Boolean = line.length <= MAX_HEADING_CHARS && HEADING.matches(line)

    /**
     * Two layouts exist: one paragraph per line, or hard-wrapped lines with blank lines between
     * paragraphs. With many blank lines, join each block; otherwise only join a line that does
     * not end a sentence with a following line that starts in lower case.
     */
    fun paragraphs(text: String): List<String> {
        val lines =
            text
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .split('\n')
                .map { it.replace('\t', ' ').trim() }
        val blankRatio = lines.count { it.isEmpty() }.toDouble() / lines.size.coerceAtLeast(1)
        val out = mutableListOf<String>()
        val current = StringBuilder()

        fun flush() {
            if (current.isNotEmpty()) out += current.toString().replace(Regex(" {2,}"), " ")
            current.clear()
        }
        if (blankRatio >= BLOCK_LAYOUT_BLANK_RATIO) {
            for (line in lines) {
                when {
                    line.isEmpty() -> flush()
                    isHeading(line) -> {
                        flush()
                        out += line
                    }
                    else -> current.append(if (current.isEmpty()) "" else " ").append(line)
                }
            }
        } else {
            for (line in lines) {
                if (line.isEmpty()) {
                    flush()
                    continue
                }
                val continues =
                    current.isNotEmpty() &&
                        !SENTENCE_END.containsMatchIn(current) &&
                        line.first().isLowerCase() &&
                        !isHeading(line)
                if (!continues) flush()
                current.append(if (current.isEmpty()) "" else " ").append(line)
            }
        }
        flush()
        return out.filter { p -> p.any { it.isLetterOrDigit() } }
    }

    fun chapters(
        paragraphs: List<String>,
        chunkChars: Int,
    ): List<TxtChapter> {
        val headingIdx = paragraphs.indices.filter { isHeading(paragraphs[it]) }
        if (headingIdx.size >= 2) {
            val out = mutableListOf<TxtChapter>()
            val front = paragraphs.subList(0, headingIdx.first())
            if (front.sumOf { it.length } >= MIN_FRONT_MATTER_CHARS) out += TxtChapter("Mở đầu", front)
            headingIdx.forEachIndexed { k, start ->
                val end = headingIdx.getOrNull(k + 1) ?: paragraphs.size
                out += TxtChapter(paragraphs[start], paragraphs.subList(start, end))
            }
            return out
        }
        // No headings: cut into ~chunkChars parts at paragraph boundaries.
        val out = mutableListOf<TxtChapter>()
        var bucket = mutableListOf<String>()
        var size = 0
        for (p in paragraphs) {
            bucket += p
            size += p.length
            if (size >= chunkChars) {
                out += TxtChapter("Phần ${out.size + 1}", bucket)
                bucket = mutableListOf()
                size = 0
            }
        }
        if (bucket.isNotEmpty()) out += TxtChapter("Phần ${out.size + 1}", bucket)
        return out
    }

    private const val BLOCK_LAYOUT_BLANK_RATIO = 0.2
    private const val MIN_FRONT_MATTER_CHARS = 200
}
