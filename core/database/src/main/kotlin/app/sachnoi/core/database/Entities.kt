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
