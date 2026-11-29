package app.sachnoi.parser.pdf

import android.content.Context
import app.sachnoi.core.model.BookFormat
import app.sachnoi.core.model.BookMetadata
import app.sachnoi.core.model.TocEntry
import app.sachnoi.parser.api.BookParser
import app.sachnoi.parser.api.PagedBook
import app.sachnoi.parser.api.ParsedBook
import app.sachnoi.parser.api.UnsupportedBookException
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import java.io.File
import java.io.IOException

/**
 * Extracts the text layer of a PDF with PdfBox-Android.
 *
 * Chapters come from the PDF outline (bookmarks). Without an outline the book is cut
 * into [pagesPerChunk]-page chunks. Lines inside a paragraph are joined so sentences
 * are not split at visual line breaks. Page layout (columns, footnotes, tables, figure labels)
 * is handled by [PdfLayout]. Scanned pages yield no text here; the app OCRs them through
 * [PagedBook].
 */
class PdfParser(
    context: Context,
    private val pagesPerChunk: Int = 10,
) : BookParser {
    init {
        PDFBoxResourceLoader.init(context.applicationContext)
    }

    override val supportedFormats = setOf(BookFormat.PDF)

    override suspend fun open(file: File): ParsedBook {
        val document =
            try {
                PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())
            } catch (e: InvalidPasswordException) {
                throw UnsupportedBookException("PDF is password-protected", e)
            } catch (e: IOException) {
                throw UnsupportedBookException("Invalid PDF: ${file.name}", e)
            }
        return try {
            PdfBook(document, file.nameWithoutExtension, pagesPerChunk)
        } catch (e: Exception) {
            document.close()
            throw UnsupportedBookException("Invalid PDF: ${file.name}", e)
        }
    }
}

private class PdfBook(
    private val document: PDDocument,
    fallbackTitle: String,
    pagesPerChunk: Int,
) : ParsedBook,
    PagedBook {
    /** 0-based [first, last] page range of each chapter. */
    private val ranges: List<IntRange>

    override val metadata: BookMetadata
    override val toc: List<TocEntry>
    override val chapterCount: Int get() = ranges.size

    init {
        val info = document.documentInformation
        metadata =
            BookMetadata(
                title =
                    info
                        ?.title
                        ?.trim()
                        .orEmpty()
                        .ifEmpty { fallbackTitle },
                authors = listOfNotNull(info?.author?.trim()?.takeIf { it.isNotEmpty() }),
            )
        val pageCount = document.numberOfPages
        val outline = readOutline()
        val topLevel = outline.filter { it.depth == 0 }.distinctBy { it.page }.sortedBy { it.page }
        if (topLevel.size >= 2) {
            // Pages before the first bookmark become a "front matter" chapter.
            val starts = (if (topLevel.first().page > 0) listOf(0) else emptyList()) + topLevel.map { it.page }
            ranges = starts.mapIndexed { i, s -> s until (starts.getOrNull(i + 1) ?: pageCount) }
            val chapterOfPage = { page: Int -> ranges.indexOfLast { page >= it.first }.coerceAtLeast(0) }
            toc = outline.map { TocEntry(it.title, chapterOfPage(it.page), it.depth) }
        } else {
            ranges = (0 until pageCount step pagesPerChunk).map { it until minOf(it + pagesPerChunk, pageCount) }
            toc = ranges.mapIndexed { i, r -> TocEntry("Trang ${r.first + 1}–${r.last + 1}", i) }
        }
    }

    override val pageCount: Int get() = document.numberOfPages

    override fun pagesOf(chapterIndex: Int): IntRange = ranges[chapterIndex]

    override suspend fun chapterText(chapterIndex: Int): String = chapterText(chapterIndex) { pageText(it) }

    override suspend fun chapterText(
        chapterIndex: Int,
        pageText: suspend (pageIndex: Int) -> String,
    ): String {
        val range = ranges[chapterIndex]
        val pages = range.map { pageText(it) }
        // Too few pages to see a running header repeat: borrow neighbours for the statistics only.
        val context =
            if (range.count() >= MIN_PAGES_FOR_HEADERS) {
                emptyList()
            } else {
                val before = (range.first - CONTEXT_PAGES).coerceAtLeast(0) until range.first
                val after = (range.last + 1)..minOf(range.last + CONTEXT_PAGES, document.numberOfPages - 1)
                (before + after).map { pageText(it) }
            }
        return PdfTextCleaner.clean(pages, context)
    }

    /**
     * Size of the body text, sampled over up to [BODY_SAMPLE_PAGES] pages spread through the
     * book: a page that is mostly table or notes would mislead [PdfLayout] on its own.
     */
    private val bodySize: Float by lazy {
        val step = maxOf(1, pageCount / BODY_SAMPLE_PAGES)
        val sample = (0 until pageCount step step).take(BODY_SAMPLE_PAGES)
        PdfLayout.bodySize(sample.flatMap { layout(it).lines })
    }

    private fun layout(pageIndex: Int): LayoutPage =
        synchronized(document) { LayoutStripper().page(document, pageIndex) }

    /** One page in reading order (see [PdfLayout]), in the line format [PdfTextCleaner] reads. */
    override suspend fun pageText(pageIndex: Int): String {
        val page = layout(pageIndex)
        return PdfLayout.text(page, bodySize.takeIf { it > 0 } ?: PdfLayout.bodySize(page.lines))
    }

    override fun close() = document.close()

    private data class OutlineEntry(
        val title: String,
        val page: Int,
        val depth: Int,
    )

    private fun readOutline(): List<OutlineEntry> {
        val root = document.documentCatalog.documentOutline ?: return emptyList()
        val out = mutableListOf<OutlineEntry>()

        fun walk(
            node: PDOutlineNode,
            depth: Int,
        ) {
            for (item: PDOutlineItem in node.children()) {
                val page = runCatching { item.findDestinationPage(document) }.getOrNull()
                val index = page?.let { document.pages.indexOf(it) } ?: -1
                if (index >= 0) out += OutlineEntry(item.title?.trim().orEmpty(), index, depth)
                if (depth < MAX_TOC_DEPTH) walk(item, depth + 1)
            }
        }
        walk(root, 0)
        return out
    }

    private companion object {
        const val MAX_TOC_DEPTH = 3
        const val MIN_PAGES_FOR_HEADERS = 6
        const val CONTEXT_PAGES = 3
        const val BODY_SAMPLE_PAGES = 12
    }
}
