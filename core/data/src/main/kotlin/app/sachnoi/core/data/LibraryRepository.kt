package app.sachnoi.core.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.sachnoi.core.common.ApplicationScope
import app.sachnoi.core.common.Dispatcher
import app.sachnoi.core.common.SachNoiDispatcher
import app.sachnoi.core.database.BookDao
import app.sachnoi.core.database.BookEntity
import app.sachnoi.core.database.BookWithPosition
import app.sachnoi.core.database.BookmarkEntity
import app.sachnoi.core.database.ChapterEntity
import app.sachnoi.core.database.ReadingCheckpointEntity
import app.sachnoi.core.database.ReadingDao
import app.sachnoi.core.database.ReadingPositionEntity
import app.sachnoi.core.database.TocEntryEntity
import app.sachnoi.core.model.BookFormat
import app.sachnoi.core.model.Bookmark
import app.sachnoi.core.model.CheckpointReason
import app.sachnoi.core.model.CoverChoice
import app.sachnoi.core.model.HistoryEntry
import app.sachnoi.core.model.LibraryBook
import app.sachnoi.core.model.ReadingCheckpoint
import app.sachnoi.core.model.ReadingPosition
import app.sachnoi.core.model.TocEntry
import app.sachnoi.ocr.OcrRunningHeads
import app.sachnoi.parser.api.PagedBook
import app.sachnoi.parser.api.ParsedBook
import app.sachnoi.parser.pdf.PdfTextCleaner
import app.sachnoi.text.normalizer.CapsHeadings
import app.sachnoi.text.normalizer.ChapterLayout
import app.sachnoi.text.normalizer.ChapterTitles
import app.sachnoi.text.normalizer.HeadingConfidence
import app.sachnoi.text.normalizer.HeadingDecision
import app.sachnoi.text.normalizer.HeadingLayout
import app.sachnoi.text.normalizer.HeadingMatch
import app.sachnoi.text.normalizer.UnicodeNormalizer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

sealed interface ImportResult {
    val displayName: String

    data class Added(
        override val displayName: String,
        val bookId: String,
    ) : ImportResult

    data class AlreadyInLibrary(
        override val displayName: String,
        val bookId: String,
    ) : ImportResult

    data class Failed(
        override val displayName: String,
        val reason: String,
    ) : ImportResult
}

/**
 * The user's library. Imported books are COPIED into app storage, so they keep working
 * after the original file is moved or the picker's permission expires.
 */
@Singleton
class LibraryRepository
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val bookDao: BookDao,
        private val readingDao: ReadingDao,
        private val parsers: BookParsers,
        private val covers: CoverExtractor,
        private val textStore: ChapterTextStore,
        private val overrides: BookTextOverrides,
        @param:Dispatcher(SachNoiDispatcher.IO) private val io: CoroutineDispatcher,
        @param:ApplicationScope private val appScope: CoroutineScope,
        private val ui: UiSettings,
    ) {
        /** Open books shared by the reader and background preparation (at most [MAX_OPEN_BOOKS]). */
        private val sessions = LinkedHashMap<String, ParsedBook>()
        private val sessionMutex = Mutex()
        private val preparing = HashMap<String, Job>()

        private val _preparation = MutableStateFlow<Map<String, Float>>(emptyMap())

        /** Book id → fraction of chapters whose text is ready, while background preparation runs. */
        val preparation: StateFlow<Map<String, Float>> = _preparation.asStateFlow()

        private val _textChanged = MutableSharedFlow<String>(extraBufferCapacity = 16)

        /** Book ids whose chapter text changed (OCR finished, chapter edited): reload what is shown. */
        val textChanged: SharedFlow<String> = _textChanged.asSharedFlow()

        private val scanned = HashMap<String, Boolean>()

        private val imageStore = ChapterImageStore(context.filesDir)

        private val booksDir get() = File(context.filesDir, "books").apply { mkdirs() }
        private val coversDir get() = File(context.filesDir, "covers").apply { mkdirs() }

        val pickerMimeTypes: Array<String> get() = parsers.mimeTypes

        fun observeBooks(): Flow<List<LibraryBook>> =
            combine(bookDao.observeAll(), ui.appCovers) { rows, _ -> rows.map { it.toModel() } }

        fun observeBook(id: String): Flow<LibraryBook?> =
            combine(bookDao.observe(id), ui.appCovers) { row, _ -> row?.toModel() }

        suspend fun book(id: String): LibraryBook? = bookDao.get(id)?.toModel()

        suspend fun chapterTitles(bookId: String): List<String> = bookDao.chapters(bookId).map { it.title }

        suspend fun toc(bookId: String): List<TocEntry> =
            bookDao.toc(bookId).map { TocEntry(it.title, it.chapterIndex, it.depth) }

        /** Opens the stored copy for reading; the caller closes it. Marks the book as opened. */
        suspend fun open(bookId: String): ParsedBook =
            withContext(io) {
                val book = checkNotNull(bookDao.get(bookId)) { "Unknown book $bookId" }.book
                val file = File(booksDir, book.fileName)
                bookDao.markOpened(bookId, System.currentTimeMillis())
                parsers.parserFor(BookFormat.valueOf(book.format)).open(file)
            }

        suspend fun markOpened(bookId: String) = bookDao.markOpened(bookId, System.currentTimeMillis())

        /**
         * Cleaned NFC text of one chapter, one paragraph per line, topic headings on lines of their
         * own. Served from the on-disk cache; extracted (and cached) on a miss.
         */
        suspend fun chapterText(
            bookId: String,
            chapter: Int,
        ): String = chapterLayout(bookId, chapter).text

        /**
         * [chapterText] and which of its lines are topic headings: capital headings found with high
         * confidence, and the reader's own decisions (see [HeadingLayout]). Words are never changed.
         */
        suspend fun chapterLayout(
            bookId: String,
            chapter: Int,
        ): ChapterLayout =
            withContext(io) {
                val base = baseText(bookId, chapter)
                val decisions = overrides.headingDecisions(bookId)
                // A hand-edited chapter is laid out as the reader wrote it: headings recognised, nothing split.
                HeadingLayout.apply(base.text, autoSplit = !base.edited) { line -> decisions[chapter to line] }
            }

        /** Every line of [bookId] the reader may want to check: capital headings found, and their decisions. */
        suspend fun headingReview(bookId: String): List<HeadingReviewItem> =
            withContext(io) {
                val count = bookDao.get(bookId)?.book?.chapterCount ?: return@withContext emptyList()
                val decisions = overrides.headingDecisions(bookId)
                buildList {
                    for (chapter in 0 until count) {
                        val base = baseText(bookId, chapter)
                        for (line in base.text.split(LINE_BREAK)) {
                            if (line.isBlank()) continue
                            val decision = decisions[chapter to line]
                            val match = CapsHeadings.analyze(line)
                            // Sure headings on a line of their own need no check (they change no text).
                            val sure = match != null && !match.glued && match.confidence == HeadingConfidence.HIGH
                            if (decision != null || (match != null && !sure)) {
                                add(HeadingReviewItem(chapter, line, match, decision, base.edited))
                            }
                        }
                    }
                }
            }

        /** Saves the reader's decision for [line] of [chapter] (null: back to automatic). */
        suspend fun setHeadingDecision(
            bookId: String,
            chapter: Int,
            line: String,
            decision: HeadingDecision?,
        ) = withContext(io) {
            overrides.setHeadingDecision(bookId, chapter, line, decision)
            _textChanged.tryEmit(bookId)
        }

        private class BaseText(
            val text: String,
            val edited: Boolean,
        )

        /** A chapter's text before its topic headings are laid out. */
        private suspend fun baseText(
            bookId: String,
            chapter: Int,
        ): BaseText =
            withContext(io) {
                // A hand edit is the reader's own text: shown as written.
                overrides.edit(bookId, chapter)?.let { return@withContext BaseText(it, edited = true) }
                val title = bookDao.chapters(bookId).getOrNull(chapter)?.title
                val text =
                    textStore.read(bookId, chapter) ?: run {
                        val raw =
                            sessionMutex.withLock {
                                val book = session(bookId)
                                if (book is PagedBook && overrides.ocrPageCount(bookId) > 0) {
                                    // OCR replaces the pages it covers; the rest keep their text layer.
                                    book.chapterText(chapter) { page ->
                                        // Pages recognised before running heads were dropped still hold them.
                                        overrides.ocrPage(bookId, page)?.let(OcrRunningHeads::strip)
                                            ?: book.pageText(page)
                                    }
                                } else {
                                    book.chapterText(chapter)
                                }
                            }
                        val clean =
                            raw
                                .lineSequence()
                                .map(
                                    UnicodeNormalizer::normalize,
                                ).filter { it.isNotEmpty() }
                                .joinToString(LINE_BREAK)
                        textStore.write(bookId, chapter, clean)
                        clean
                    }
                // The title on a line of its own: shown as the heading, read with a pause after it.
                BaseText(ChapterTitles.separate(text, title), edited = false)
            }

        /**
         * Images of one chapter, extracted from the book the first time and kept on disk apart from
         * the text. Books without images (or formats that have none) give an empty list.
         */
        suspend fun chapterImages(
            bookId: String,
            chapter: Int,
        ): List<StoredImage> =
            withContext(io) {
                imageStore.read(bookId, chapter)?.let { return@withContext it }
                runCatching {
                    val extracted =
                        sessionMutex.withLock {
                            val book = session(bookId)
                            book.chapterImages(chapter).mapNotNull { image ->
                                book.imageBytes(image.id)?.let { bytes -> image to bytes }
                            }
                        }
                    imageStore.write(bookId, chapter, extracted)
                }.getOrElse {
                    android.util.Log.w("LibraryRepository", "images of $bookId/$chapter failed", it)
                    emptyList()
                }
            }

        /** Extracts every chapter in the background (slow formats such as PDF); progress in [preparation]. */
        fun prepare(bookId: String) {
            synchronized(preparing) {
                if (preparing[bookId]?.isActive == true) return
                preparing[bookId] =
                    appScope.launch(io) {
                        try {
                            val count = bookDao.get(bookId)?.book?.chapterCount ?: return@launch
                            for (chapter in 0 until count) {
                                chapterText(bookId, chapter)
                                _preparation.update { it + (bookId to (chapter + 1f) / count) }
                            }
                        } catch (e: Exception) {
                            android.util.Log.w("LibraryRepository", "prepare $bookId failed", e)
                        } finally {
                            _preparation.update { it - bookId }
                        }
                    }
            }
        }

        /** Restarts preparation for PDFs whose text cache is incomplete (e.g. after the app was killed). */
        suspend fun resumePreparation() {
            textStore.pruneOldVersions()
            for (row in bookDao.observeAll().first()) {
                val book = row.book
                if (book.format == BookFormat.PDF.name &&
                    textStore.cachedChapters(book.id) < book.chapterCount
                ) {
                    prepare(book.id)
                }
            }
        }

        // ------------------------------------------------------------------ PDF pages, OCR, edits

        /** The stored file of a book (for page rendering). */
        suspend fun bookFile(bookId: String): File? = bookDao.get(bookId)?.book?.let { File(booksDir, it.fileName) }

        /** Page count of a page-based book (PDF), or null. */
        suspend fun pageCount(bookId: String): Int? =
            withContext(io) { sessionMutex.withLock { (session(bookId) as? PagedBook)?.pageCount } }

        /**
         * The pages of a PDF chapter and the sentence each starts at, for the page view to follow the
         * narration. Null for other formats. Reads the pages' text (about 75 ms each), so call it apart
         * from showing the chapter.
         */
        suspend fun pdfChapterPages(
            bookId: String,
            chapter: Int,
            sentences: List<String>,
            paragraphStarts: List<Int>,
        ): PdfChapterPages? =
            withContext(io) {
                sessionMutex.withLock {
                    val book = session(bookId) as? PagedBook ?: return@withLock null
                    val range = book.pagesOf(chapter)
                    val firstLines =
                        range.map { page ->
                            val text = overrides.ocrPage(bookId, page)?.let(OcrRunningHeads::strip) ?: book.pageText(page)
                            text
                                .lineSequence()
                                .map { it.trim() }
                                .filter { it.isNotEmpty() }
                                .take(FIRST_LINES)
                                .toList()
                        }
                    PdfChapterPages(range.first, PdfPageMap.starts(firstLines, sentences, paragraphStarts))
                }
            }

        /** Letters in the text layer of one page (0 for a scanned page). */
        suspend fun layerLetters(
            bookId: String,
            page: Int,
        ): Int =
            withContext(io) {
                sessionMutex.withLock { (session(bookId) as? PagedBook)?.pageText(page)?.count { it.isLetter() } ?: 0 }
            }

        /**
         * True for a PDF that is mostly images of pages (a scan without a text layer), judged on up
         * to [SCAN_SAMPLE_PAGES] pages spread through the book.
         */
        suspend fun isScanned(bookId: String): Boolean {
            synchronized(scanned) { scanned[bookId] }?.let { return it }
            val book = bookDao.get(bookId)?.book ?: return false
            if (book.format != BookFormat.PDF.name) return false
            book.scanned?.let { stored ->
                synchronized(scanned) { scanned[bookId] = stored }
                return stored
            }
            val pages = pageCount(bookId) ?: return false
            if (pages == 0) return false
            val step = maxOf(1, pages / SCAN_SAMPLE_PAGES)
            val sample = (0 until pages step step).take(SCAN_SAMPLE_PAGES)
            val empty = sample.count { layerLetters(bookId, it) < MIN_LAYER_LETTERS }
            val result = empty * 2 >= sample.size
            synchronized(scanned) { scanned[bookId] = result }
            bookDao.setScanned(bookId, result)
            return result
        }

        /** Checks the PDFs not yet known to be scans or not, so the library can label them. */
        suspend fun detectScannedBooks() {
            for (id in bookDao.uncheckedPdfs()) {
                runCatching {
                    isScanned(
                        id,
                    )
                }.onFailure { android.util.Log.w("LibraryRepository", "scan check failed for $id", it) }
            }
        }

        fun ocrPageCount(bookId: String): Int = overrides.ocrPageCount(bookId)

        fun hasOcrPage(
            bookId: String,
            page: Int,
        ): Boolean = overrides.hasOcrPage(bookId, page)

        /** Saves OCR text (paragraphs separated by blank lines) for one page. */
        fun saveOcrPage(
            bookId: String,
            page: Int,
            text: String,
        ) {
            val nl = LINE_BREAK
            val formatted =
                text
                    .split(Regex("""\n\s*\n"""))
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString("") { para -> para + nl + PdfTextCleaner.PARAGRAPH_END + nl }
            overrides.writeOcrPage(bookId, page, formatted)
        }

        /** Drops OCR results so every page is recognised again. */
        fun clearOcr(bookId: String) = overrides.clearOcr(bookId)

        fun hasEdit(
            bookId: String,
            chapter: Int,
        ): Boolean = overrides.edit(bookId, chapter) != null

        /** Replaces a chapter's text with the user's correction (one paragraph per line). */
        suspend fun saveEdit(
            bookId: String,
            chapter: Int,
            text: String,
        ) = withContext(io) {
            val clean =
                text
                    .lineSequence()
                    .map(UnicodeNormalizer::normalize)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString(LINE_BREAK)
            overrides.writeEdit(bookId, chapter, clean)
            _textChanged.tryEmit(bookId)
        }

        /** Marks [chapter] as holding applied AI spelling fixes (see [spellCheckedChapters]). */
        suspend fun markSpellChecked(
            bookId: String,
            chapter: Int,
        ) = withContext(io) { overrides.markSpellChecked(bookId, chapter) }

        /** Chapters whose current text holds applied AI spelling fixes (dropped when the edit is reverted). */
        suspend fun spellCheckedChapters(bookId: String): Set<Int> =
            withContext(io) { overrides.spellCheckedChapters(bookId) }

        /** Goes back to the extracted (or OCR) text of a chapter. */
        suspend fun revertEdit(
            bookId: String,
            chapter: Int,
        ) = withContext(io) {
            overrides.deleteEdit(bookId, chapter)
            _textChanged.tryEmit(bookId)
        }

        /** Forgets cached chapter text (after OCR) and extracts it again in the background. */
        fun textSourcesChanged(bookId: String) {
            synchronized(preparing) { preparing.remove(bookId)?.cancel() }
            textStore.delete(bookId)
            _textChanged.tryEmit(bookId)
            prepare(bookId)
        }

        /** Caller must hold [sessionMutex]. */
        private suspend fun session(bookId: String): ParsedBook {
            sessions.remove(bookId)?.let { open ->
                sessions[bookId] = open // move to most-recent
                return open
            }
            val book = checkNotNull(bookDao.get(bookId)) { "Unknown book $bookId" }.book
            val parsed = parsers.parserFor(BookFormat.valueOf(book.format)).open(File(booksDir, book.fileName))
            sessions[bookId] = parsed
            while (sessions.size > MAX_OPEN_BOOKS) {
                val eldest = sessions.keys.first()
                sessions.remove(eldest)?.close()
            }
            return parsed
        }

        suspend fun importBooks(uris: List<Uri>): List<ImportResult> = uris.map { importBook(it) }

        suspend fun importBook(uri: Uri): ImportResult =
            withContext(io) {
                val name = displayName(uri) ?: uri.lastPathSegment ?: "sach"
                val format =
                    BookFormat.fromFileName(name)?.takeIf { it in parsers.supportedFormats }
                        ?: formatFromMime(context.contentResolver.getType(uri))
                        ?: return@withContext ImportResult.Failed(name, "Chưa hỗ trợ định dạng này")
                val id = UUID.randomUUID().toString()
                val fileName = "$id.${format.extensions.first()}"
                val target = File(booksDir, fileName)
                try {
                    val (size, sha256) = copyHashing(uri, target)
                    bookDao.findBySha256(sha256)?.let { existing ->
                        target.delete()
                        // Books imported before the title fix may show their internal id: re-importing repairs it.
                        if (BookTitle.isUnusable(existing.title)) {
                            bookDao.updateTitle(existing.id, BookTitle.choose(existing.title, existing.id, name))
                        }
                        return@withContext ImportResult.AlreadyInLibrary(name, existing.id)
                    }
                    parsers.parserFor(format).open(target).use { parsed ->
                        val coverFile = File(coversDir, "$id.jpg")
                        val hasCover = covers.extract(parsed, format, target, coverFile)
                        val chapterTitles = chapterTitles(parsed)
                        bookDao.insertBookWithContents(
                            book =
                                BookEntity(
                                    id = id,
                                    title = BookTitle.choose(parsed.metadata.title, id, name),
                                    authors = parsed.metadata.authors.joinToString("\n"),
                                    language = parsed.metadata.language,
                                    format = format.name,
                                    fileName = fileName,
                                    fileSizeBytes = size,
                                    contentSha256 = sha256,
                                    coverFileName = coverFile.name.takeIf { hasCover },
                                    chapterCount = parsed.chapterCount,
                                    addedAtMillis = System.currentTimeMillis(),
                                    lastOpenedAtMillis = null,
                                ),
                            chapters = chapterTitles.mapIndexed { i, t -> ChapterEntity(id, i, t) },
                            toc =
                                parsed.toc.mapIndexed {
                                    i,
                                    e,
                                    ->
                                    TocEntryEntity(id, i, e.title, e.chapterIndex, e.depth)
                                },
                        )
                    }
                    if (format == BookFormat.PDF) prepare(id)
                    ImportResult.Added(name, id)
                } catch (e: Exception) {
                    target.delete()
                    File(coversDir, "$id.jpg").delete()
                    ImportResult.Failed(name, e.message ?: e.javaClass.simpleName)
                }
            }

        suspend fun deleteBook(id: String) =
            withContext(io) {
                val book = bookDao.get(id)?.book ?: return@withContext
                synchronized(preparing) { preparing.remove(id)?.cancel() }
                sessionMutex.withLock { sessions.remove(id)?.close() }
                bookDao.delete(id)
                textStore.delete(id)
                imageStore.delete(id)
                overrides.delete(id)
                File(booksDir, book.fileName).delete()
                book.coverFileName?.let { File(coversDir, it).delete() }
                book.customCoverFileName?.let { File(coversDir, it).delete() }
                File(context.filesDir, "foreign/$id.tsv").delete()
                File(context.filesDir, "foreign/$id.asked").delete()
            }

        /** Renames a book and sets its authors (one per line or separated by commas). */
        suspend fun updateBookInfo(
            id: String,
            title: String,
            authors: List<String>,
        ) {
            val clean = title.trim()
            if (clean.isEmpty()) return
            bookDao.updateInfo(id, clean, authors.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n"))
        }

        /** Sets the genres of [id] (see [BookGenres]); none clears them. */
        suspend fun setGenres(
            id: String,
            genres: List<String>,
        ) = bookDao.setGenre(id, BookGenres.store(genres))

        /** Adds [genres] to the ones [id] has. */
        suspend fun addGenres(
            id: String,
            genres: List<String>,
        ) {
            val current = BookGenres.parse(bookDao.genreOf(id))
            bookDao.setGenre(id, BookGenres.store(BookGenres.union(current, genres)))
        }

        /** Shows the book's own cover, the app's default one, or the picked image (if there is one). */
        suspend fun setCoverChoice(
            id: String,
            choice: CoverChoice,
        ) {
            val book = bookDao.get(id)?.book ?: return
            when (choice) {
                CoverChoice.BOOK ->
                    bookDao
                        .setCover(
                            id,
                            null,
                            useAppCover = false,
                        ).also { deleteCustomCover(book.customCoverFileName) }
                CoverChoice.APP -> bookDao.setCover(id, book.customCoverFileName, useAppCover = true)
                CoverChoice.CUSTOM ->
                    if (book.customCoverFileName !=
                        null
                    ) {
                        bookDao.setCover(id, book.customCoverFileName, useAppCover = false)
                    }
            }
        }

        /** Uses the image at [uri] as the book's cover. False if it is not a readable image. */
        suspend fun setCustomCover(
            id: String,
            uri: Uri,
        ): Boolean =
            withContext(io) {
                val bytes =
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext false
                setCustomCoverBytes(id, bytes)
            }

        /** Uses the image in [bytes] (a downloaded cover) as the book's cover. False if it is not a readable image. */
        suspend fun setCustomCoverBytes(
            id: String,
            bytes: ByteArray,
        ): Boolean =
            withContext(io) {
                val book = bookDao.get(id)?.book ?: return@withContext false
                // A new name each time, so the cover shown refreshes (images are cached by path).
                val target = File(coversDir, "$id-custom-${System.currentTimeMillis()}.jpg")
                if (!covers.saveImage(bytes, target)) return@withContext false
                deleteCustomCover(book.customCoverFileName)
                bookDao.setCover(id, target.name, useAppCover = false)
                true
            }

        private fun deleteCustomCover(name: String?) {
            name?.let { File(coversDir, it).delete() }
        }

        /** [chapterFraction]: how far into the chapter [position] is (0..1), for the book's % read. */
        suspend fun savePosition(
            bookId: String,
            position: ReadingPosition,
            chapterFraction: Float? = null,
        ) = readingDao.savePosition(
            ReadingPositionEntity(
                bookId,
                position.chapterIndex,
                position.sentenceIndex,
                System.currentTimeMillis(),
                progressOf(bookId, position, chapterFraction),
            ),
        )

        /**
         * Share of the book before [position], weighted by each chapter's length in characters (a
         * short preface counts less than a long chapter); by chapter count until the text is extracted.
         */
        private suspend fun progressOf(
            bookId: String,
            position: ReadingPosition,
            chapterFraction: Float?,
        ): Float? {
            val count =
                bookDao
                    .get(bookId)
                    ?.book
                    ?.chapterCount
                    ?.takeIf { it > 0 } ?: return null
            val chapter = position.chapterIndex.coerceIn(0, count - 1)
            val f = (chapterFraction ?: 0f).coerceIn(0f, 1f)
            val sizes = withContext(io) { textStore.sizes(bookId, count) }
            val total = sizes?.sum() ?: 0L
            val progress =
                if (sizes == null || total == 0L) {
                    (chapter + f) / count
                } else {
                    (sizes.take(chapter).sum() + f * sizes[chapter]) / total
                }
            return progress.coerceIn(0f, 1f)
        }

        /**
         * Saves the position on the app scope: callers that are being torn down (the player when the
         * service stops, a screen being left) cannot cancel the write half way.
         */
        fun savePositionDetached(
            bookId: String,
            position: ReadingPosition,
            chapterFraction: Float? = null,
        ) {
            appScope.launch(io + NonCancellable) { savePosition(bookId, position, chapterFraction) }
        }

        suspend fun position(bookId: String): ReadingPosition? =
            readingDao.position(bookId)?.let { ReadingPosition(it.chapterIndex, it.sentenceIndex) }

        /**
         * Records a point of the reading history. The same spot twice in a row is recorded once;
         * only the newest [MAX_CHECKPOINTS] of a book are kept.
         */
        fun checkpoint(
            bookId: String,
            position: ReadingPosition,
            excerpt: String,
            reason: CheckpointReason,
        ) {
            appScope.launch(io + NonCancellable) {
                val last = readingDao.latestCheckpoint(bookId)
                if (last != null &&
                    last.chapterIndex == position.chapterIndex &&
                    last.sentenceIndex == position.sentenceIndex
                ) {
                    return@launch
                }
                readingDao.addCheckpoint(
                    ReadingCheckpointEntity(
                        bookId = bookId,
                        chapterIndex = position.chapterIndex,
                        sentenceIndex = position.sentenceIndex,
                        excerpt = excerpt.take(MAX_EXCERPT),
                        reason = reason.name,
                        createdAtMillis = System.currentTimeMillis(),
                    ),
                )
                readingDao.pruneCheckpoints(bookId, MAX_CHECKPOINTS)
            }
        }

        suspend fun setFavorite(
            bookId: String,
            favorite: Boolean,
        ) = bookDao.setFavorite(bookId, favorite)

        /** The newest history entries of all books, newest first. */
        fun observeHistory(limit: Int = HISTORY_LIMIT): Flow<List<HistoryEntry>> =
            readingDao.observeAllCheckpoints(limit).map { rows ->
                rows.map { r ->
                    val c = r.checkpoint
                    HistoryEntry(
                        bookId = c.bookId,
                        bookTitle = r.bookTitle,
                        checkpoint =
                            ReadingCheckpoint(
                                id = c.id,
                                position = ReadingPosition(c.chapterIndex, c.sentenceIndex),
                                excerpt = c.excerpt,
                                reason =
                                    runCatching {
                                        CheckpointReason.valueOf(
                                            c.reason,
                                        )
                                    }.getOrDefault(CheckpointReason.PAUSE),
                                createdAtMillis = c.createdAtMillis,
                            ),
                    )
                }
            }

        fun observeCheckpoints(bookId: String): Flow<List<ReadingCheckpoint>> =
            readingDao.observeCheckpoints(bookId).map { rows ->
                rows.map {
                    ReadingCheckpoint(
                        id = it.id,
                        position = ReadingPosition(it.chapterIndex, it.sentenceIndex),
                        excerpt = it.excerpt,
                        reason =
                            runCatching {
                                CheckpointReason.valueOf(
                                    it.reason,
                                )
                            }.getOrDefault(CheckpointReason.PAUSE),
                        createdAtMillis = it.createdAtMillis,
                    )
                }
            }

        fun observeBookmarks(bookId: String): Flow<List<Bookmark>> =
            readingDao.observeBookmarks(bookId).map { rows ->
                rows.map {
                    Bookmark(
                        it.id,
                        it.bookId,
                        ReadingPosition(it.chapterIndex, it.sentenceIndex),
                        it.excerpt,
                        it.createdAtMillis,
                    )
                }
            }

        suspend fun addBookmark(
            bookId: String,
            position: ReadingPosition,
            excerpt: String,
        ): Long =
            readingDao.addBookmark(
                BookmarkEntity(
                    bookId = bookId,
                    chapterIndex = position.chapterIndex,
                    sentenceIndex = position.sentenceIndex,
                    excerpt = excerpt.take(MAX_EXCERPT),
                    createdAtMillis = System.currentTimeMillis(),
                ),
            )

        suspend fun deleteBookmark(id: Long) = readingDao.deleteBookmark(id)

        /** Title per chapter: the first TOC entry pointing at it, else "Phần n". */
        private fun chapterTitles(parsed: ParsedBook): List<String> =
            List(parsed.chapterCount) { i ->
                parsed.toc.firstOrNull { it.chapterIndex == i && it.title.isNotBlank() }?.title ?: "Phần ${i + 1}"
            }

        private fun copyHashing(
            uri: Uri,
            target: File,
        ): Pair<Long, String> {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = checkNotNull(context.contentResolver.openInputStream(uri)) { "Không đọc được file" }
            val size =
                DigestInputStream(input, digest).use { stream ->
                    target.outputStream().use { stream.copyTo(it) }
                }
            return size to digest.digest().joinToString("") { "%02x".format(it) }
        }

        private fun displayName(uri: Uri): String? =
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()

        private fun formatFromMime(mime: String?): BookFormat? =
            when (mime) {
                "application/epub+zip" -> BookFormat.EPUB
                "application/pdf" -> BookFormat.PDF
                "text/plain" -> BookFormat.TXT
                BookParsers.DOCX_MIME -> BookFormat.DOCX
                "text/html", "application/xhtml+xml" -> BookFormat.HTML
                "application/x-mobipocket-ebook",
                "application/vnd.amazon.ebook",
                "application/vnd.amazon.mobi8-ebook",
                -> BookFormat.MOBI
                else -> null
            }

        /** The cover shown: the picked image, else the book's own unless the app's default is asked for. */
        private fun effectiveCover(book: BookEntity): String? {
            if (book.useAppCover) return null
            book.customCoverFileName?.let { return File(coversDir, it).absolutePath }
            if (ui.appCovers.value) return null
            return book.coverFileName?.let { File(coversDir, it).absolutePath }
        }

        private fun BookWithPosition.toModel(): LibraryBook =
            LibraryBook(
                id = book.id,
                title = book.title,
                authors = book.authors.split('\n').filter { it.isNotBlank() },
                language = book.language,
                format = BookFormat.valueOf(book.format),
                filePath = File(booksDir, book.fileName).absolutePath,
                fileSizeBytes = book.fileSizeBytes,
                coverPath = effectiveCover(book),
                coverChoice =
                    when {
                        book.useAppCover -> CoverChoice.APP
                        book.customCoverFileName != null -> CoverChoice.CUSTOM
                        else -> CoverChoice.BOOK
                    },
                ownCoverPath = book.coverFileName?.let { File(coversDir, it).absolutePath },
                customCoverPath = book.customCoverFileName?.let { File(coversDir, it).absolutePath },
                chapterCount = book.chapterCount,
                addedAtMillis = book.addedAtMillis,
                lastOpenedAtMillis = book.lastOpenedAtMillis,
                position = position?.let { ReadingPosition(it.chapterIndex, it.sentenceIndex) },
                progress =
                    position?.let { p ->
                        p.progress ?: (p.chapterIndex.toFloat() / book.chapterCount.coerceAtLeast(1)).coerceIn(0f, 1f)
                    },
                scanned = book.scanned == true,
                favorite = book.favorite,
                genres = BookGenres.parse(book.genre),
            )

        private companion object {
            const val MAX_EXCERPT = 200
            const val MAX_CHECKPOINTS = 60
            const val HISTORY_LIMIT = 200
            const val MAX_OPEN_BOOKS = 2
            const val FIRST_LINES = 3
            const val SCAN_SAMPLE_PAGES = 8
            const val MIN_LAYER_LETTERS = 20
            val LINE_BREAK: String = Char(10).toString()
        }
    }

/** A line to check in "Kiểm tra tiêu đề": what was found in it and what the reader decided. */
data class HeadingReviewItem(
    val chapter: Int,
    /** The line exactly as in the chapter's text (also the key of its decision). */
    val line: String,
    val match: HeadingMatch?,
    val decision: HeadingDecision?,
    /** The chapter was edited by hand: nothing is split automatically there. */
    val edited: Boolean,
) {
    /** Whether the line is laid out with a heading now. */
    val applied: Boolean
        get() =
            decision?.heading
                ?: (match != null && match.confidence == HeadingConfidence.HIGH && (!match.glued || !edited))
}
