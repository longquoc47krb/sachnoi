package app.sachnoi.parser.api

import app.sachnoi.core.model.BookFormat
import app.sachnoi.core.model.BookMetadata
import app.sachnoi.core.model.TocEntry
import java.io.Closeable
import java.io.File

interface BookParser {
    val supportedFormats: Set<BookFormat>

    /** Opens the book. Must not load the whole book into memory. */
    suspend fun open(file: File): ParsedBook
}

interface ParsedBook : Closeable {
    val metadata: BookMetadata
    val toc: List<TocEntry>
    val chapterCount: Int

    /** Plain text of one chapter, loaded lazily. */
    suspend fun chapterText(chapterIndex: Int): String

    /** Encoded cover image (JPEG/PNG/…) declared by the book itself, or null. */
    suspend fun coverImage(): ByteArray? = null
}

/**
 * A book made of pages (PDF). Lets the app replace the text of single pages, e.g. with OCR
 * for scanned pages, and still get chapters cleaned the same way.
 */
interface PagedBook {
    val pageCount: Int

    fun pagesOf(chapterIndex: Int): IntRange

    /** The page's own text layer in reading order; blank for a scanned page. */
    suspend fun pageText(pageIndex: Int): String

    /**
     * Chapter text built from [pageText] (which may substitute some pages): running headers
     * and footers removed, paragraphs joined across lines and pages.
     */
    suspend fun chapterText(
        chapterIndex: Int,
        pageText: suspend (pageIndex: Int) -> String,
    ): String
}

class UnsupportedBookException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
