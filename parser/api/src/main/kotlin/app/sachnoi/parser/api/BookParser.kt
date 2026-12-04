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

    /** Images inside one chapter, in reading order, with where each sits among the paragraphs. */
    suspend fun chapterImages(chapterIndex: Int): List<ChapterImage> = emptyList()

    /** Encoded bytes of [ChapterImage.id], or null. */
    suspend fun imageBytes(id: String): ByteArray? = null
}

/**
 * An image of a chapter. It is anchored to the paragraphs of [ParsedBook.chapterText]: it comes after
 * the first [afterParagraph] of them. The text of the last of those paragraphs is kept in [afterText]
 * because the app later cleans and re-lays out the text, so a count alone can drift.
 */
class ChapterImage(
    /** Stable id inside the book (an entry name), for [ParsedBook.imageBytes]. */
    val id: String,
    /** File extension of the encoded image, lower case ("jpg", "png"…). */
    val extension: String,
    val afterParagraph: Int,
    /** Text of paragraph [afterParagraph] − 1, or null when the image opens the chapter. */
    val afterText: String?,
    val alt: String = "",
)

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
