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
import app.sachnoi.core.database.ReadingDao
import app.sachnoi.core.database.ReadingPositionEntity
import app.sachnoi.core.database.TocEntryEntity
import app.sachnoi.core.model.BookFormat
import app.sachnoi.core.model.Bookmark
import app.sachnoi.core.model.LibraryBook
import app.sachnoi.core.model.ReadingPosition
import app.sachnoi.core.model.TocEntry
import app.sachnoi.parser.api.ParsedBook
import app.sachnoi.text.normalizer.UnicodeNormalizer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
        @param:Dispatcher(SachNoiDispatcher.IO) private val io: CoroutineDispatcher,
        @param:ApplicationScope private val appScope: CoroutineScope,
    ) {
        /** Open books shared by the reader and background preparation (at most [MAX_OPEN_BOOKS]). */
        private val sessions = LinkedHashMap<String, ParsedBook>()
        private val sessionMutex = Mutex()
        private val preparing = HashMap<String, Job>()

        private val _preparation = MutableStateFlow<Map<String, Float>>(emptyMap())

        /** Book id → fraction of chapters whose text is ready, while background preparation runs. */
        val preparation: StateFlow<Map<String, Float>> = _preparation.asStateFlow()

        private val booksDir get() = File(context.filesDir, "books").apply { mkdirs() }
        private val coversDir get() = File(context.filesDir, "covers").apply { mkdirs() }

        val pickerMimeTypes: Array<String> get() = parsers.mimeTypes

        fun observeBooks(): Flow<List<LibraryBook>> = bookDao.observeAll().map { rows -> rows.map { it.toModel() } }

        fun observeBook(id: String): Flow<LibraryBook?> = bookDao.observe(id).map { it?.toModel() }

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
         * Cleaned NFC text of one chapter, one paragraph per line. Served from the on-disk cache;
         * extracted (and cached) on a miss.
         */
        suspend fun chapterText(
            bookId: String,
            chapter: Int,
        ): String =
            withContext(io) {
                textStore.read(bookId, chapter) ?: run {
                    val raw = sessionMutex.withLock { session(bookId).chapterText(chapter) }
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
                File(booksDir, book.fileName).delete()
                book.coverFileName?.let { File(coversDir, it).delete() }
            }

        suspend fun savePosition(
            bookId: String,
            position: ReadingPosition,
        ) = readingDao.savePosition(
            ReadingPositionEntity(bookId, position.chapterIndex, position.sentenceIndex, System.currentTimeMillis()),
        )

        suspend fun position(bookId: String): ReadingPosition? =
            readingDao.position(bookId)?.let { ReadingPosition(it.chapterIndex, it.sentenceIndex) }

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
                "application/x-mobipocket-ebook",
                "application/vnd.amazon.ebook",
                "application/vnd.amazon.mobi8-ebook",
                -> BookFormat.MOBI
                else -> null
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
                coverPath = book.coverFileName?.let { File(coversDir, it).absolutePath },
                chapterCount = book.chapterCount,
                addedAtMillis = book.addedAtMillis,
                lastOpenedAtMillis = book.lastOpenedAtMillis,
                position = position?.let { ReadingPosition(it.chapterIndex, it.sentenceIndex) },
            )

        private companion object {
            const val MAX_EXCERPT = 200
            const val MAX_OPEN_BOOKS = 2
            val LINE_BREAK: String = Char(10).toString()
        }
    }
