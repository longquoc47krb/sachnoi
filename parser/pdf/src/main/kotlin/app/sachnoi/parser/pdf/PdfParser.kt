package app.sachnoi.parser.pdf

import android.content.Context
import app.sachnoi.core.model.BookFormat
import app.sachnoi.core.model.BookMetadata
import app.sachnoi.core.model.TocEntry
import app.sachnoi.parser.api.BookParser
import app.sachnoi.parser.api.ChapterImage
import app.sachnoi.parser.api.PagedBook
import app.sachnoi.parser.api.ParsedBook
import app.sachnoi.parser.api.UnsupportedBookException
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import java.io.ByteArrayOutputStream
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

    /**
     * Pictures embedded in the chapter's pages. A picture is anchored to the last text line before it
     * on its page, or after the page's text when its place on the page is unknown (the picture goes
     * after the page's text, never before it). Skipped: pictures repeated on many pages (logos,
     * backgrounds) and full-page pictures (a scanned page is the text itself, OCR reads it).
     */
    override suspend fun chapterImages(chapterIndex: Int): List<ChapterImage> {
        val range = ranges[chapterIndex]
        val perPage = range.associateWith { embedded(it) }
        if (perPage.values.all { it.isEmpty() }) return emptyList()
        val seen = perPage.values.flatMap { it.values }.groupingBy { keyOf(it) }.eachCount()
        val decoration = seen.filterValues { it > maxOf(2, range.count() / 2) }.keys
        val result = mutableListOf<ChapterImage>()
        var lines = 0
        var lastLine: String? = null
        for (page in range) {
            val text = pageText(page).lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            lines += text.size
            text.lastOrNull()?.let { lastLine = it }
            val box = synchronized(document) { document.getPage(page).mediaBox }
            for ((path, image) in perPage.getValue(page)) {
                if (keyOf(image) in decoration) continue
                if (image.width < MIN_PICTURE_PX || image.height < MIN_PICTURE_PX) continue
                if (image.width.toLong() * image.height > MAX_PICTURE_PIXELS) continue
                if (isFullPage(image, box.width, box.height)) continue
                result += ChapterImage("$page:$path", if (isJpeg(image)) "jpg" else "png", lines, lastLine)
            }
        }
        return result
    }

    override suspend fun imageBytes(id: String): ByteArray? {
        val page = id.substringBefore(':').toIntOrNull() ?: return null
        val image = embedded(page)[id.substringAfter(':')] ?: return null
        return synchronized(document) {
            if (isJpeg(image)) {
                // Already a JPEG: copy the bytes, no decoding.
                image.createInputStream(listOf("DCTDecode")).use { it.readBytes() }
            } else {
                val bitmap = image.image
                val scale = minOf(1f, MAX_EXPORT_WIDTH.toFloat() / bitmap.width)
                val out = ByteArrayOutputStream()
                val sized =
                    if (scale < 1f) {
                        android.graphics.Bitmap.createScaledBitmap(bitmap, MAX_EXPORT_WIDTH, (bitmap.height * scale).toInt(), true)
                    } else {
                        bitmap
                    }
                sized.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                out.toByteArray()
            }
        }
    }

    /** Raster pictures of a page by path ("Im1", or "Fm1/Im2" inside a form), in drawing order. */
    private fun embedded(pageIndex: Int): Map<String, PDImageXObject> =
        synchronized(document) {
            val out = LinkedHashMap<String, PDImageXObject>()

            fun walk(
                resources: PDResources?,
                prefix: String,
                depth: Int,
            ) {
                if (resources == null) return
                for (name in resources.xObjectNames) {
                    when (val x = runCatching { resources.getXObject(name) }.getOrNull()) {
                        is PDImageXObject -> out[prefix + name.name] = x
                        is PDFormXObject -> if (depth < MAX_FORM_DEPTH) walk(x.resources, prefix + name.name + "/", depth + 1)
                        else -> Unit
                    }
                }
            }
            runCatching { walk(document.getPage(pageIndex).resources, "", 0) }
            out
        }

    private fun keyOf(image: PDImageXObject) = "${image.width}x${image.height}:${image.stream.length}"

    private fun isJpeg(image: PDImageXObject) = image.suffix == "jpg"

    /** A picture the size and shape of the page: a scan of it. */
    private fun isFullPage(
        image: PDImageXObject,
        pageWidth: Float,
        pageHeight: Float,
    ): Boolean {
        if (image.width < SCAN_MIN_PX) return false
        val picture = image.width.toFloat() / image.height
        val page = pageWidth / pageHeight
        return kotlin.math.abs(picture - page) / page < SCAN_ASPECT_TOLERANCE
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
        const val MAX_FORM_DEPTH = 2
        const val MIN_PICTURE_PX = 120
        const val MAX_PICTURE_PIXELS = 16_000_000L
        const val MAX_EXPORT_WIDTH = 1600
        const val SCAN_MIN_PX = 1000
        const val SCAN_ASPECT_TOLERANCE = 0.04f
    }
}
