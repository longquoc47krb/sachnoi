package app.sachnoi.feature.reader.export

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.data.SentenceRepository
import app.sachnoi.core.data.ocr.Ocr
import app.sachnoi.core.data.ocr.OcrStatus
import app.sachnoi.feature.reader.ChapterHeadings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * How a book's text was produced, for the note in an exported file.
 *
 * OCR here is the app's own on-device recognition (Tesseract), not AI; the spelling check is the
 * AI one ("Soát chính tả (AI)"). Only what was actually done is named.
 */
data class ProcessingStatus(
    val ocrPages: Int,
    /** Pages of the PDF, or null for other formats. */
    val pageCount: Int?,
    val spellCheckedChapters: Int,
    val chapterCount: Int,
) {
    /** The note for the exported file, or null when the text is the book's own. */
    val note: String?
        get() {
            val steps =
                buildList {
                    if (ocrPages > 0) {
                        val all = pageCount == null || ocrPages >= pageCount
                        add(Step("nhận dạng chữ (OCR)", if (all) null else "$ocrPages/$pageCount trang"))
                    }
                    if (spellCheckedChapters > 0) {
                        val all = spellCheckedChapters >= chapterCount
                        add(
                            Step(
                                "soát chính tả bằng AI",
                                if (all) null else "$spellCheckedChapters/$chapterCount chương",
                            ),
                        )
                    }
                }
            if (steps.isEmpty()) return null
            if (steps.all { it.part == null }) {
                return "Nội dung văn bản đã được " + steps.joinToString(" và ") { it.what } + "."
            }
            return "Nội dung văn bản: " +
                steps.joinToString("; ") { s ->
                    if (s.part == null) "toàn bộ đã được ${s.what}" else "${s.part} đã được ${s.what}"
                } + "."
        }

    private data class Step(
        val what: String,
        val part: String?,
    )
}

/** What an export produced. */
data class ExportResult(
    val chapters: Int,
    /** Chapters left out because they have no text yet (e.g. scanned pages not recognised). */
    val skipped: Int,
)

/** An export that could not be done, with a message for the reader. */
class ExportException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * Exports a library book to EPUB or Word with the text the reader screen shows: each chapter comes
 * from [SentenceRepository] (the hand-corrected chapter if there is one, otherwise the extracted
 * or OCR text, laid out with the same topic headings) and its heading from [ChapterHeadings], as on
 * screen. Nothing is recognised, checked or saved again: the export only reads.
 */
@Singleton
class BookExporter
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val library: LibraryRepository,
        private val sentences: SentenceRepository,
    ) {
        suspend fun status(bookId: String): ProcessingStatus {
            val book = checkNotNull(library.book(bookId)) { "Sách không còn trong thư viện" }
            val ocrPages = library.ocrPageCount(bookId)
            return ProcessingStatus(
                ocrPages = ocrPages,
                pageCount = if (ocrPages > 0) runCatching { library.pageCount(bookId) }.getOrNull() else null,
                spellCheckedChapters = library.spellCheckedChapters(bookId).count { it < book.chapterCount },
                chapterCount = book.chapterCount,
            )
        }

        /** True while OCR is still writing this book's text: an export now would be incomplete. */
        suspend fun ocrRunning(bookId: String): Boolean {
            val status = withTimeoutOrNull(OCR_STATUS_TIMEOUT_MS) { Ocr.observe(context, bookId).first() }
            return status?.state == OcrStatus.State.RUNNING || status?.state == OcrStatus.State.QUEUED
        }

        /**
         * Writes [bookId] as [format] to [target] (a document the user picked). On failure the
         * partly written document is deleted and an [ExportException] says why.
         */
        suspend fun export(
            bookId: String,
            format: ExportFormat,
            target: Uri,
            onProgress: (done: Int, total: Int) -> Unit,
        ): ExportResult =
            withContext(Dispatchers.IO) {
                if (ocrRunning(bookId)) {
                    throw ExportException("Sách đang được nhận dạng chữ (OCR). Hãy đợi xong rồi xuất.")
                }
                val book = library.book(bookId) ?: throw ExportException("Sách không còn trong thư viện.")
                val count = book.chapterCount
                val toc = library.toc(bookId)
                val titles = library.chapterTitles(bookId)
                val meta =
                    ExportMeta(
                        id = book.id,
                        title = book.title,
                        authors = book.authors,
                        language = "vi",
                        cover = book.coverPath?.let(::coverImage),
                        processingNote = status(bookId).note,
                    )
                var written = 0
                var skipped = 0
                val writer =
                    when (format) {
                        ExportFormat.EPUB -> EpubWriter()
                        ExportFormat.DOCX -> DocxWriter()
                    }
                try {
                    val stream =
                        context.contentResolver.openOutputStream(target, "wt")
                            ?: throw ExportException("Không mở được nơi lưu file.")
                    stream.buffered(BUFFER).use { out ->
                        writer.write(out, meta, count, { i ->
                            val c =
                                chapter(bookId, i, toc.firstOrNull { it.chapterIndex == i }?.title, titles.getOrNull(i))
                            if (c == null) skipped++ else written++
                            c
                        }, { done -> onProgress(done, count) })
                    }
                    if (written ==
                        0
                    ) {
                        throw ExportException("Sách chưa có chữ để xuất (sách scan cần nhận dạng chữ trước).")
                    }
                    ExportResult(written, skipped)
                } catch (e: Throwable) {
                    deletePartial(target)
                    throw when (e) {
                        is CancellationException, is ExportException -> e
                        is OutOfMemoryError -> ExportException("Không đủ bộ nhớ để xuất sách này.", e)
                        is SecurityException -> ExportException("Không có quyền ghi vào nơi đã chọn.", e)
                        is IOException ->
                            if (e.message.orEmpty().contains("ENOSPC") ||
                                e.message.orEmpty().contains("No space", ignoreCase = true)
                            ) {
                                ExportException("Bộ nhớ máy đã đầy, không lưu được file.", e)
                            } else {
                                ExportException("Lỗi ghi file: ${e.message ?: e.javaClass.simpleName}", e)
                            }
                        else -> ExportException("Xuất sách lỗi: ${e.message ?: e.javaClass.simpleName}", e)
                    }
                }
            }

        /** One chapter as the reader shows it, or null when it has no text. */
        private suspend fun chapter(
            bookId: String,
            index: Int,
            tocTitle: String?,
            chapterTitle: String?,
        ): ExportChapter? {
            val c = sentences.chapter(bookId, index)
            val paragraphs =
                (0 until c.paragraphCount).map { p ->
                    val range = c.paragraphRange(p)
                    ExportBlock(
                        text = c.sentences.subList(range.first, range.last + 1).joinToString(" "),
                        heading = range.first in c.headings,
                    )
                }
            if (paragraphs.isEmpty()) return null
            val heading = ChapterHeadings.detect(tocTitle, paragraphs.first().text)
            // A heading taken from the text is shown once, as the chapter heading.
            val blocks = if (heading?.fromContent == true) paragraphs.drop(1) else paragraphs
            return ExportChapter(
                tocTitle =
                    tocTitle?.takeIf { it.isNotBlank() } ?: heading?.text ?: chapterTitle ?: "Chương ${index + 1}",
                heading = heading?.text,
                blocks = blocks,
            )
        }

        private fun coverImage(path: String): ExportImage? =
            runCatching {
                val file = File(path)
                if (!file.isFile) return null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
                val mime = if (bounds.outMimeType == "image/png") "image/png" else "image/jpeg"
                ExportImage(file.readBytes(), mime, bounds.outWidth, bounds.outHeight)
            }.getOrNull()

        private fun deletePartial(target: Uri) {
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) }
        }

        private companion object {
            const val BUFFER = 64 * 1024
            const val OCR_STATUS_TIMEOUT_MS = 2_000L
        }
    }
