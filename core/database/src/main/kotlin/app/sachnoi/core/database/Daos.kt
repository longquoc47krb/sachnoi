package app.sachnoi.core.database

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class BookWithPosition(
    @Embedded val book: BookEntity,
    @Relation(parentColumn = "id", entityColumn = "bookId")
    val position: ReadingPositionEntity?,
)

@Dao
interface BookDao {
    @Transaction
    @Query("SELECT * FROM books")
    fun observeAll(): Flow<List<BookWithPosition>>

    @Transaction
    @Query("SELECT * FROM books WHERE id = :id")
    fun observe(id: String): Flow<BookWithPosition?>

    @Transaction
    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun get(id: String): BookWithPosition?

    @Query("SELECT * FROM books WHERE contentSha256 = :sha256")
    suspend fun findBySha256(sha256: String): BookEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertBook(book: BookEntity)

    @Insert
    suspend fun insertChapters(chapters: List<ChapterEntity>)

    @Insert
    suspend fun insertToc(entries: List<TocEntryEntity>)

    /** Book, chapters and TOC in one transaction: a half-imported book never shows up. */
    @Transaction
    suspend fun insertBookWithContents(
        book: BookEntity,
        chapters: List<ChapterEntity>,
        toc: List<TocEntryEntity>,
    ) {
        insertBook(book)
        insertChapters(chapters)
        if (toc.isNotEmpty()) insertToc(toc)
    }

    @Query("UPDATE books SET title = :title WHERE id = :id")
    suspend fun updateTitle(
        id: String,
        title: String,
    )

    @Query("UPDATE books SET title = :title, authors = :authors WHERE id = :id")
    suspend fun updateInfo(
        id: String,
        title: String,
        authors: String,
    )

    @Query("UPDATE books SET customCoverFileName = :customCover, useAppCover = :useAppCover WHERE id = :id")
    suspend fun setCover(
        id: String,
        customCover: String?,
        useAppCover: Boolean,
    )

    @Query("SELECT genre FROM books WHERE id = :id")
    suspend fun genreOf(id: String): String?

    @Query("UPDATE books SET genre = :genre WHERE id = :id")
    suspend fun setGenre(
        id: String,
        genre: String?,
    )

    @Query("UPDATE books SET favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(
        id: String,
        favorite: Boolean,
    )

    @Query("UPDATE books SET scanned = :scanned WHERE id = :id")
    suspend fun setScanned(
        id: String,
        scanned: Boolean,
    )

    /** PDFs not yet checked for being scans. */
    @Query("SELECT id FROM books WHERE format = 'PDF' AND scanned IS NULL")
    suspend fun uncheckedPdfs(): List<String>

    @Query("UPDATE books SET lastOpenedAtMillis = :at WHERE id = :id")
    suspend fun markOpened(
        id: String,
        at: Long,
    )

    @Query("DELETE FROM books WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM chapters WHERE bookId = :bookId ORDER BY chapterIndex")
    suspend fun chapters(bookId: String): List<ChapterEntity>

    @Query("SELECT * FROM toc_entries WHERE bookId = :bookId ORDER BY ordinal")
    suspend fun toc(bookId: String): List<TocEntryEntity>
}

@Dao
interface ReadingDao {
    @Upsert
    suspend fun savePosition(position: ReadingPositionEntity)

    @Query("SELECT * FROM reading_positions WHERE bookId = :bookId")
    suspend fun position(bookId: String): ReadingPositionEntity?

    @Insert
    suspend fun addBookmark(bookmark: BookmarkEntity): Long

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteBookmark(id: Long)

    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY chapterIndex, sentenceIndex")
    fun observeBookmarks(bookId: String): Flow<List<BookmarkEntity>>

    @Insert
    suspend fun addCheckpoint(checkpoint: ReadingCheckpointEntity): Long

    /** The newest history entries of every book. */
    @Query(
        "SELECT c.*, b.title AS bookTitle FROM reading_checkpoints c JOIN books b ON b.id = c.bookId " +
            "ORDER BY c.createdAtMillis DESC LIMIT :limit",
    )
    fun observeAllCheckpoints(limit: Int): Flow<List<CheckpointWithTitle>>

    @Query("SELECT * FROM reading_checkpoints WHERE bookId = :bookId ORDER BY createdAtMillis DESC, id DESC LIMIT 1")
    suspend fun latestCheckpoint(bookId: String): ReadingCheckpointEntity?

    @Query("SELECT * FROM reading_checkpoints WHERE bookId = :bookId ORDER BY createdAtMillis DESC, id DESC")
    fun observeCheckpoints(bookId: String): Flow<List<ReadingCheckpointEntity>>

    /** Keeps the newest [keep] checkpoints of a book. */
    @Query(
        "DELETE FROM reading_checkpoints WHERE bookId = :bookId AND id NOT IN " +
            "(SELECT id FROM reading_checkpoints WHERE bookId = :bookId ORDER BY createdAtMillis DESC, id DESC LIMIT :keep)",
    )
    suspend fun pruneCheckpoints(
        bookId: String,
        keep: Int,
    )
}

@Dao
interface PronunciationDao {
    @Query("SELECT * FROM pronunciations ORDER BY term COLLATE NOCASE")
    fun observeAll(): Flow<List<PronunciationEntity>>

    @Query("SELECT * FROM pronunciations WHERE termKey = :termKey")
    suspend fun byKey(termKey: String): PronunciationEntity?

    @Upsert
    suspend fun upsert(entry: PronunciationEntity)

    @Query("DELETE FROM pronunciations WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM book_pronunciations WHERE bookId = :bookId ORDER BY term COLLATE NOCASE")
    fun observeBook(bookId: String): Flow<List<BookPronunciationEntity>>

    /** Every book's own pronunciations (a few dozen per book at most). */
    @Query("SELECT * FROM book_pronunciations")
    fun observeAllBooks(): Flow<List<BookPronunciationEntity>>

    @Upsert
    suspend fun upsertBook(entry: BookPronunciationEntity)

    @Query("DELETE FROM book_pronunciations WHERE bookId = :bookId AND termKey = :termKey")
    suspend fun deleteBook(
        bookId: String,
        termKey: String,
    )
}

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders")
    fun observeFolders(): Flow<List<FolderEntity>>

    /** Every book–folder link, newest first (a folder's cover shows its latest books). */
    @Query("SELECT * FROM folder_books ORDER BY addedAtMillis DESC")
    fun observeLinks(): Flow<List<FolderBookEntity>>

    @Query("SELECT * FROM folders")
    suspend fun folders(): List<FolderEntity>

    @Insert
    suspend fun insert(folder: FolderEntity): Long

    @Query("UPDATE folders SET name = :name WHERE id = :id")
    suspend fun rename(
        id: Long,
        name: String,
    )

    /** Deletes the folder and its links; the books stay in the library. */
    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun delete(id: Long)

    /** Adds links; a book already in the folder keeps its place. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addLinks(links: List<FolderBookEntity>)

    @Query("DELETE FROM folder_books WHERE folderId = :folderId AND bookId IN (:bookIds)")
    suspend fun removeLinks(
        folderId: Long,
        bookIds: List<String>,
    )

    @Query("SELECT folderId FROM folder_books WHERE bookId = :bookId")
    suspend fun foldersOf(bookId: String): List<Long>

    @Query("DELETE FROM folder_books WHERE bookId = :bookId AND folderId IN (:folderIds)")
    suspend fun removeBookFrom(
        bookId: String,
        folderIds: List<Long>,
    )

    @Transaction
    suspend fun move(
        from: Long,
        to: Long,
        bookIds: List<String>,
        at: Long,
    ) {
        addLinks(bookIds.map { FolderBookEntity(to, it, at) })
        removeLinks(from, bookIds)
    }

    /** Puts [bookId] in exactly [folderIds] (the "Thêm vào thư mục…" check list). */
    @Transaction
    suspend fun setFoldersOf(
        bookId: String,
        folderIds: Set<Long>,
        at: Long,
    ) {
        val current = foldersOf(bookId).toSet()
        (current - folderIds).takeIf { it.isNotEmpty() }?.let { removeBookFrom(bookId, it.toList()) }
        addLinks((folderIds - current).map { FolderBookEntity(it, bookId, at) })
    }
}

@Dao
interface QuoteDao {
    @Query("SELECT * FROM quotes ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<QuoteEntity>>

    @Upsert
    suspend fun save(quote: QuoteEntity)

    @Query("DELETE FROM quotes WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE quotes SET favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(
        id: String,
        favorite: Boolean,
    )

    @Query("UPDATE quotes SET collection = :collection WHERE id = :id")
    suspend fun setCollection(
        id: String,
        collection: String,
    )
}
