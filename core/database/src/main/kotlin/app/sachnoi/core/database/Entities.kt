package app.sachnoi.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "books",
    indices = [Index("contentSha256", unique = true)],
)
data class BookEntity(
    @PrimaryKey val id: String,
    val title: String,
    /** Authors joined with '\n'. */
    val authors: String,
    val language: String?,
    /** [app.sachnoi.core.model.BookFormat] name. */
    val format: String,
    /** File name inside the app's books directory. */
    val fileName: String,
    val fileSizeBytes: Long,
    /** SHA-256 of the file: importing the same book twice is a no-op. */
    val contentSha256: String,
    /** File name inside the app's covers directory. */
    val coverFileName: String?,
    val chapterCount: Int,
    val addedAtMillis: Long,
    val lastOpenedAtMillis: Long?,
    /** A PDF made of page images (needs OCR); null until checked. */
    val scanned: Boolean? = null,
    @androidx.room.ColumnInfo(defaultValue = "0") val favorite: Boolean = false,
    /** Cover image the reader picked (file in the covers directory), shown instead of the book's own. */
    val customCoverFileName: String? = null,
    /** Show the app's default cover for this book even if it has its own. */
    @androidx.room.ColumnInfo(defaultValue = "0") val useAppCover: Boolean = false,
    /** The book's genres ("Văn học", "Tài chính"…), one per line, set by the reader or by the AI; null when not classified. */
    val genre: String? = null,
)

@Entity(
    tableName = "chapters",
    primaryKeys = ["bookId", "chapterIndex"],
    foreignKeys = [ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE)],
)
data class ChapterEntity(
    val bookId: String,
    val chapterIndex: Int,
    val title: String,
)

/** Table of contents as the book declares it (may have more entries than chapters, nested). */
@Entity(
    tableName = "toc_entries",
    primaryKeys = ["bookId", "ordinal"],
    foreignKeys = [ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE)],
)
data class TocEntryEntity(
    val bookId: String,
    val ordinal: Int,
    val title: String,
    val chapterIndex: Int,
    val depth: Int,
)

/** One row per book: where listening stopped, by sentence (never by audio time). */
@Entity(
    tableName = "reading_positions",
    foreignKeys = [ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE)],
)
data class ReadingPositionEntity(
    @PrimaryKey val bookId: String,
    val chapterIndex: Int,
    val sentenceIndex: Int,
    val updatedAtMillis: Long,
    /** Share of the whole book read, 0..1, by characters; null for positions saved before it existed. */
    val progress: Float? = null,
)

@Entity(
    tableName = "bookmarks",
    indices = [Index("bookId")],
    foreignKeys = [ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE)],
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val chapterIndex: Int,
    val sentenceIndex: Int,
    val excerpt: String,
    val createdAtMillis: Long,
)

/** Automatic reading history (see [app.sachnoi.core.model.ReadingCheckpoint]); a few dozen per book. */
@Entity(
    tableName = "reading_checkpoints",
    foreignKeys = [ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("bookId", "createdAtMillis")],
)
data class ReadingCheckpointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val chapterIndex: Int,
    val sentenceIndex: Int,
    val excerpt: String,
    /** [app.sachnoi.core.model.CheckpointReason] name. */
    val reason: String,
    val createdAtMillis: Long,
)

/** A history entry with the title of its book, for the history of every book. */
data class CheckpointWithTitle(
    @androidx.room.Embedded val checkpoint: ReadingCheckpointEntity,
    val bookTitle: String,
)

/** A pronunciation for one book only (names, foreign words of that book); wins over the global one. */
@Entity(
    tableName = "book_pronunciations",
    primaryKeys = ["bookId", "termKey"],
    foreignKeys = [ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE)],
)
data class BookPronunciationEntity(
    val bookId: String,
    /** Normalized lookup key (NFC, lower case). */
    val termKey: String,
    val term: String,
    val spoken: String,
    val addedAtMillis: Long,
)

/** A user pronunciation: [term] as written in books is read as [spoken]. */
@Entity(
    tableName = "pronunciations",
    indices = [Index("termKey", unique = true)],
)
data class PronunciationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Normalized lookup key (NFC, lower case): one entry per term. */
    val termKey: String,
    /** The term as the user typed it, for display. */
    val term: String,
    val spoken: String,
    val addedAtMillis: Long,
    /** [app.sachnoi.core.model.PronunciationCategory] name. */
    @androidx.room.ColumnInfo(defaultValue = "OTHER") val category: String = "OTHER",
)

/** A folder the reader made to organise the library (Thư mục sách). */
@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAtMillis: Long,
)

/**
 * A book in a folder. A book may be in several folders; removing the link (or the folder) never
 * deletes the book, and deleting the book removes its links.
 */
@Entity(
    tableName = "folder_books",
    primaryKeys = ["folderId", "bookId"],
    foreignKeys = [
        ForeignKey(FolderEntity::class, ["id"], ["folderId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("bookId")],
)
data class FolderBookEntity(
    val folderId: Long,
    val bookId: String,
    val addedAtMillis: Long,
)

/** A saved quote card. No foreign key: the quote stays when its book is removed. */
@Entity(tableName = "quotes", indices = [Index("bookId"), Index("createdAtMillis")])
data class QuoteEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val bookTitle: String,
    val author: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val sentenceIndex: Int,
    val content: String,
    val templateId: String,
    /** [app.sachnoi.core.model.QuoteStyle] as JSON. */
    val style: String,
    val collection: String,
    val favorite: Boolean,
    val createdAtMillis: Long,
)
