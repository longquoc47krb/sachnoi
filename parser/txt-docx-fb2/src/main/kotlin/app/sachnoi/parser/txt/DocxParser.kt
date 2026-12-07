package app.sachnoi.parser.txt

import app.sachnoi.core.model.BookFormat
import app.sachnoi.core.model.BookMetadata
import app.sachnoi.core.model.TocEntry
import app.sachnoi.parser.api.BookParser
import app.sachnoi.parser.api.ParsedBook
import app.sachnoi.parser.api.UnsupportedBookException
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.File
import java.util.zip.ZipException
import java.util.zip.ZipFile

/**
 * Word documents (.docx): the text of `word/document.xml`, one paragraph per `w:p`, in order
 * (tables cell by cell). Chapters start at Word's headings ("Heading 1"…, found through
 * `styles.xml` because style ids are translated in a Vietnamese Word: "u1", "Tieu1"…); without
 * headings, at lines such as "Chương 1" like a TXT book, or in parts of similar length.
 * Deleted text of tracked changes, footnotes, headers and footers are not read.
 */
class DocxParser(
    private val maxXmlBytes: Long = 60L * 1024 * 1024,
    private val chunkChars: Int = 20_000,
    /** A chapter longer than this is cut again: a whole book in one chapter is slow and cannot be navigated. */
    private val maxChapterChars: Int = 100_000,
) : BookParser {
    override val supportedFormats = setOf(BookFormat.DOCX)

    override suspend fun open(file: File): ParsedBook {
        val zip =
            try {
                ZipFile(file)
            } catch (e: ZipException) {
                throw UnsupportedBookException("File DOCX bị hỏng hoặc là file .doc cũ (chỉ hỗ trợ .docx)", e)
            }
        return zip.use { z ->
            val entry = z.getEntry("word/document.xml") ?: throw UnsupportedBookException("Không phải file Word .docx")
            if (entry.size > maxXmlBytes) throw UnsupportedBookException("File DOCX quá lớn")
            val headingStyles = headingStyles(z.text("word/styles.xml"))
            val document = xml(z.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) })
            val raw = paragraphs(document, headingStyles)
            val titleKeys = RunningHeads.chapterHeadKeys(raw)
            val paragraphs = RunningHeads.strip(raw)
            if (paragraphs.none { it.text.isNotBlank() }) throw UnsupportedBookException("File DOCX không có chữ")
            val core = z.text("docProps/core.xml")?.let(::xml)
            val title =
                core
                    ?.selectFirst("dc|title")
                    ?.text()
                    ?.trim()
                    .orEmpty()
                    .ifEmpty { file.nameWithoutExtension.replace('_', ' ').trim() }
            val author =
                core
                    ?.selectFirst("dc|creator")
                    ?.text()
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
            DocxBook(
                BookMetadata(title, listOfNotNull(author), core?.selectFirst("dc|language")?.text()),
                chapters(paragraphs, titleKeys),
            )
        }
    }

    internal data class Paragraph(
        val text: String,
        /** Heading level (1 = top), or 0 for body text. */
        val level: Int,
    )

    /** Style id → heading level, from the style names ("heading 1", "Title"), which Word never translates. */
    internal fun headingStyles(stylesXml: String?): Map<String, Int> {
        val doc = stylesXml?.let(::xml) ?: return emptyMap()
        return doc
            .select("w|style")
            .mapNotNull { s ->
                val id = s.attr("w:styleId").ifEmpty { return@mapNotNull null }
                val name =
                    s
                        .selectFirst("w|name")
                        ?.attr("w:val")
                        ?.lowercase()
                        .orEmpty()
                val outline = s.selectFirst("w|pPr > w|outlineLvl")?.attr("w:val")?.toIntOrNull()
                val level =
                    when {
                        name == "title" -> 1
                        HEADING_NAME.matches(name) -> name.filter { it.isDigit() }.toInt()
                        outline != null && outline < MAX_OUTLINE -> outline + 1
                        else -> null
                    }
                level?.let { id to it }
            }.toMap()
    }

    internal fun paragraphs(
        document: org.jsoup.nodes.Document,
        headingStyles: Map<String, Int>,
    ): List<Paragraph> {
        val body = document.selectFirst("w|body") ?: return emptyList()
        return body
            .select("w|p")
            // A paragraph inside a text box sits inside another paragraph: read it once, at its own place.
            .filter { p -> p.parents().none { it.normalName() == "w:p" } }
            .map { p ->
                val style = p.selectFirst("w|pPr > w|pStyle")?.attr("w:val")
                val outline = p.selectFirst("w|pPr > w|outlineLvl")?.attr("w:val")?.toIntOrNull()
                val level = style?.let { headingStyles[it] } ?: outline?.takeIf { it < MAX_OUTLINE }?.plus(1) ?: 0
                Paragraph(text(p), level)
            }.filter { it.text.isNotBlank() }
    }

    /** The visible text of one paragraph: runs, tabs and line breaks; not deleted text. */
    private fun text(p: Element): String {
        val sb = StringBuilder()
        for (e in p.select("w|t, w|tab, w|br, w|cr, w|noBreakHyphen")) {
            if (e.parents().any { it.normalName() == "w:del" }) continue
            when (e.normalName()) {
                "w:t" -> sb.append(e.wholeText())
                "w:nobreakhyphen" -> sb.append('-') // normalName() is lower case
                else -> sb.append(' ')
            }
        }
        return sb.toString().replace(SPACES, " ").trim()
    }

    internal fun chapters(
        paragraphs: List<Paragraph>,
        titleKeys: Set<String> = emptySet(),
    ): List<TxtChapter> = structure(paragraphs).flatMap { splitLong(it, titleKeys) }

    /**
     * A chapter that is too long (a scanned book whose chapters were not marked as headings) in parts:
     * first at the chapter titles found in its text, else evenly.
     */
    private fun splitLong(
        chapter: TxtChapter,
        titleKeys: Set<String>,
    ): List<TxtChapter> {
        if (chapter.paragraphs.sumOf { it.length } <= maxChapterChars) return listOf(chapter)
        val titled = splitAtTitles(chapter, titleKeys)
        return titled.flatMap { evenly(it) }
    }

    private fun evenly(chapter: TxtChapter): List<TxtChapter> {
        if (chapter.paragraphs.sumOf { it.length } <= maxChapterChars) return listOf(chapter)
        val parts = TxtStructure.chapters(chapter.paragraphs, chunkChars)
        if (parts.size < 2) return listOf(chapter)
        // "Phần 3" alone says nothing in a list of several chapters: keep the chapter's own title with it.
        return parts.map { part ->
            if (part.title.startsWith("Phần ")) TxtChapter("${chapter.title} · ${part.title.lowercase()}", part.paragraphs) else part
        }
    }

    /**
     * Chapter titles inside a long chapter, from what OCR leaves of them: a line like "* Chương 4 *" (its
     * letters are often misread, hence only the marks around the number are trusted), followed by the title or
     * not; or a short line whose words are the head printed on the chapter's pages. Fewer than two found: the
     * chapter is left as it is.
     */
    private fun splitAtTitles(
        chapter: TxtChapter,
        titleKeys: Set<String>,
    ): List<TxtChapter> {
        val lines = chapter.paragraphs
        val starts = mutableListOf<Pair<Int, String>>() // line index, title
        val usedKeys = mutableSetOf<String>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val marker = MARKER.matchEntire(line)
            if (marker != null) {
                val number = marker.groupValues[1]
                val rest = marker.groupValues[2].trim()
                val next = lines.getOrNull(i + 1)
                val title =
                    when {
                        rest.isNotEmpty() && rest.length <= MAX_TITLE -> rest
                        rest.isEmpty() && next != null && isTitleLike(next) -> next
                        else -> "Chương $number"
                    }
                starts += i to title
                titleKeys.firstOrNull { RunningHeads.sameHead(it, RunningHeads.keyOf(title)) }?.let { usedKeys += it }
                i += if (rest.isEmpty() && next != null && isTitleLike(next)) 2 else 1
                continue
            }
            if (isTitleLike(line)) {
                val head = titleKeys.firstOrNull { RunningHeads.sameHead(it, RunningHeads.keyOf(line)) }
                if (head != null && usedKeys.add(head)) starts += i to line
            }
            i++
        }
        if (starts.size < 2) return listOf(chapter)
        val out = mutableListOf<TxtChapter>()
        if (starts.first().first > 0) out += TxtChapter(chapter.title, lines.subList(0, starts.first().first))
        for ((k, start) in starts.withIndex()) {
            val end = starts.getOrNull(k + 1)?.first ?: lines.size
            out += TxtChapter(start.second, lines.subList(start.first, end))
        }
        return out
    }

    private fun isTitleLike(line: String) = line.length in 3..MAX_TITLE && !line.last().let { it == '.' || it == ',' || it == ';' || it == ':' }

    private fun structure(paragraphs: List<Paragraph>): List<TxtChapter> {
        // The top heading level that occurs at least twice starts the chapters.
        val level = (1 until MAX_OUTLINE).firstOrNull { l -> paragraphs.count { it.level == l } >= 2 }
        if (level == null) return TxtStructure.chapters(paragraphs.map { it.text }, chunkChars)
        val out = mutableListOf<TxtChapter>()
        val front = paragraphs.takeWhile { it.level != level }
        if (front.sumOf { it.text.length } >= MIN_FRONT_CHARS) out += TxtChapter("Mở đầu", front.map { it.text })
        var current: MutableList<String>? = null
        var title = ""
        for (p in paragraphs.drop(front.size)) {
            if (p.level == level) {
                current?.let { out += TxtChapter(title, it) }
                current = mutableListOf()
                title = p.text
            }
            current?.add(p.text)
        }
        current?.let { out += TxtChapter(title, it) }
        return out
    }

    private fun ZipFile.text(path: String): String? =
        getEntry(path)?.let { e -> getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) } }

    private fun xml(text: String) = Jsoup.parse(text, "", Parser.xmlParser())

    private companion object {
        val HEADING_NAME = Regex("""heading [1-9]""")
        val SPACES = Regex("""[ \t ]+""")
        const val MAX_OUTLINE = 9
        const val MAX_TITLE = 80

        /** "* Chương 4 *", "# Cbhiương 4 *", "* Cbrơng 7 * Hoàn thiện lý thuyết": marks, a word, a number, marks, maybe the title. */
        val MARKER = Regex("""^[*#+]{1,2}\s*\p{L}{3,8}\s+(\d{1,2})\s*[*#+]{1,2}\s*(.*)$""")
        const val MIN_FRONT_CHARS = 200
    }
}

private class DocxBook(
    override val metadata: BookMetadata,
    private val chapters: List<TxtChapter>,
) : ParsedBook {
    override val toc: List<TocEntry> = chapters.mapIndexed { i, c -> TocEntry(c.title, i) }
    override val chapterCount: Int get() = chapters.size

    override suspend fun chapterText(chapterIndex: Int): String = chapters[chapterIndex].paragraphs.joinToString("\n")

    override fun close() = Unit
}
