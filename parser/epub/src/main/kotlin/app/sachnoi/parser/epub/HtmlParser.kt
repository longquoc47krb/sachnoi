package app.sachnoi.parser.epub

import app.sachnoi.core.model.BookFormat
import app.sachnoi.core.model.BookMetadata
import app.sachnoi.core.model.TocEntry
import app.sachnoi.parser.api.BookParser
import app.sachnoi.parser.api.ParsedBook
import app.sachnoi.parser.api.UnsupportedBookException
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.TextNode
import java.io.File

/**
 * A single HTML page saved as a book (.html, .htm, .xhtml). The encoding comes from the page's
 * own declaration (or is detected); chapters start at the page's main headings (`h1`, else `h2`)
 * when there are several, otherwise the text is cut into parts at paragraph boundaries. Menus,
 * scripts and styles are not read.
 */
class HtmlParser(
    private val maxFileBytes: Long = 30L * 1024 * 1024,
    private val chunkChars: Int = 20_000,
) : BookParser {
    override val supportedFormats = setOf(BookFormat.HTML)

    override suspend fun open(file: File): ParsedBook {
        if (file.length() >
            maxFileBytes
        ) {
            throw UnsupportedBookException("File HTML quá lớn (${file.length() / 1_048_576} MB)")
        }
        val doc = Jsoup.parse(file, null)
        val chapters = chapters(doc)
        if (chapters.isEmpty()) throw UnsupportedBookException("File HTML không có nội dung")
        val title =
            doc
                .title()
                .trim()
                .ifEmpty {
                    doc
                        .selectFirst("h1")
                        ?.text()
                        ?.trim()
                        .orEmpty()
                }.ifEmpty { file.nameWithoutExtension.replace('_', ' ') }
        val author = doc.selectFirst("meta[name=author]")?.attr("content")?.trim()
        return HtmlBook(
            BookMetadata(
                title,
                listOfNotNull(
                    author?.takeIf {
                        it.isNotEmpty()
                    },
                ),
                doc.selectFirst("html")?.attr("lang"),
            ),
            chapters,
        )
    }

    /** (title, text) of each chapter. */
    internal fun chapters(doc: Document): List<Pair<String, String>> {
        doc.select("nav, script, style, noscript, form, button, iframe").remove()
        val level = listOf("h1", "h2").firstOrNull { doc.select(it).size >= 2 }
        if (level != null) {
            // Mark each chapter heading, then cut the extracted text at the marks.
            doc.select(level).forEach { it.prependChild(TextNode(MARK.toString())) }
        }
        val lines = HtmlText.extract(doc).lines()
        val parts = mutableListOf<MutableList<String>>(mutableListOf())
        for (line in lines) {
            if (line.startsWith(MARK)) {
                parts += mutableListOf(line.removePrefix(MARK.toString()).trim())
            } else {
                parts.last() += line
            }
        }
        val chapters = mutableListOf<Pair<String, String>>()
        parts.forEachIndexed { i, ps ->
            val paragraphs = ps.filter { p -> p.any { it.isLetterOrDigit() } }
            if (paragraphs.isEmpty()) return@forEachIndexed
            if (level != null && (i > 0 || paragraphs.sumOf { it.length } >= MIN_FRONT_CHARS)) {
                chapters += (if (i == 0) "Mở đầu" else paragraphs.first()) to paragraphs.joinToString("\n")
            } else if (level == null) {
                chapters += chunks(paragraphs)
            }
        }
        return chapters
    }

    private fun chunks(paragraphs: List<String>): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        var bucket = mutableListOf<String>()
        var size = 0
        for (p in paragraphs) {
            bucket += p
            size += p.length
            if (size >= chunkChars) {
                out += "Phần ${out.size + 1}" to bucket.joinToString("\n")
                bucket = mutableListOf()
                size = 0
            }
        }
        if (bucket.isNotEmpty()) out += "Phần ${out.size + 1}" to bucket.joinToString("\n")
        return out
    }

    private companion object {
        const val MARK = '\u0001'
        const val MIN_FRONT_CHARS = 200
    }
}

private class HtmlBook(
    override val metadata: BookMetadata,
    private val chapters: List<Pair<String, String>>,
) : ParsedBook {
    override val toc: List<TocEntry> = chapters.mapIndexed { i, c -> TocEntry(c.first, i) }
    override val chapterCount: Int get() = chapters.size

    override suspend fun chapterText(chapterIndex: Int): String = chapters[chapterIndex].second

    override fun close() = Unit
}
