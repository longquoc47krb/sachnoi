package app.sachnoi.core.data

import app.sachnoi.core.database.FolderBookEntity
import app.sachnoi.core.database.FolderDao
import app.sachnoi.core.database.FolderEntity
import app.sachnoi.core.model.BookFolder
import app.sachnoi.core.model.FolderSort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.text.Collator
import java.text.Normalizer
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thư mục sách: folders the reader makes to organise the library, like folders on a computer,
 * except that a book can be in several of them. Folders hold links only: removing a book from a
 * folder, moving it, or deleting the folder never deletes the book.
 */
@Singleton
class FolderRepository
    @Inject
    constructor(
        private val dao: FolderDao,
    ) {
        /** Every folder with its books (newest added first), unsorted. */
        fun observeFolders(): Flow<List<BookFolder>> =
            combine(dao.observeFolders(), dao.observeLinks()) { folders, links ->
                val byFolder = links.groupBy({ it.folderId }, { it.bookId })
                folders.map { BookFolder(it.id, it.name, it.createdAtMillis, byFolder[it.id].orEmpty()) }
            }

        /** Creates a folder; returns its id, or the problem with [name] (see [FolderNames.problem]). */
        suspend fun create(name: String): Result<Long> {
            val clean = FolderNames.clean(name)
            FolderNames.problem(clean, dao.folders().map { it.id to it.name })?.let {
                return Result.failure(IllegalArgumentException(it))
            }
            return Result.success(dao.insert(FolderEntity(name = clean, createdAtMillis = System.currentTimeMillis())))
        }

        /** Renames [id]; returns the problem with [name], or null when done. */
        suspend fun rename(
            id: Long,
            name: String,
        ): String? {
            val clean = FolderNames.clean(name)
            FolderNames.problem(clean, dao.folders().map { it.id to it.name }, exceptId = id)?.let { return it }
            dao.rename(id, clean)
            return null
        }

        /** Deletes the folder; its books stay in the library. */
        suspend fun delete(id: Long) = dao.delete(id)

        suspend fun add(
            folderId: Long,
            bookIds: Collection<String>,
        ) {
            val now = System.currentTimeMillis()
            // Later in the list = added later: the first book picked ends up first on the cover.
            dao.addLinks(bookIds.reversed().mapIndexed { i, id -> FolderBookEntity(folderId, id, now + i) })
        }

        /**
         * Adds [bookIds] to the folder [existingId] if it is still there, else to the one called [name], made
         * when there is none (what accepting an AI suggestion does). False when no folder could be made.
         */
        suspend fun addToNamed(
            name: String,
            existingId: Long?,
            bookIds: Collection<String>,
        ): Boolean {
            val clean = FolderNames.clean(name)
            val folders = dao.folders()
            val id =
                folders.firstOrNull { it.id == existingId }?.id
                    ?: folders.firstOrNull { it.name.equals(clean, ignoreCase = true) }?.id
                    ?: create(clean).getOrNull()
                    ?: return false
            add(id, bookIds)
            return true
        }

        /** Takes the books out of the folder only. */
        suspend fun remove(
            folderId: Long,
            bookIds: Collection<String>,
        ) = dao.removeLinks(folderId, bookIds.toList())

        /** Moves books from one folder to another (a book already there stays once). */
        suspend fun move(
            from: Long,
            to: Long,
            bookIds: Collection<String>,
        ) {
            if (from != to) dao.move(from, to, bookIds.toList(), System.currentTimeMillis())
        }

        /** Puts [bookId] in exactly [folderIds]. */
        suspend fun setFoldersOf(
            bookId: String,
            folderIds: Set<Long>,
        ) = dao.setFoldersOf(bookId, folderIds, System.currentTimeMillis())
    }

/** Folder names and order; pure, for tests. */
object FolderNames {
    const val MAX_CHARS = 60
    private val SPACES = Regex("""\s+""")
    private val collator = Collator.getInstance(Locale.forLanguageTag("vi")).apply { strength = Collator.SECONDARY }

    /** NFC, single spaces, trimmed. */
    fun clean(name: String): String = Normalizer.normalize(name, Normalizer.Form.NFC).replace(SPACES, " ").trim()

    /** Why [name] cannot be used (empty, too long, taken), or null. Names are compared ignoring case. */
    fun problem(
        name: String,
        existing: List<Pair<Long, String>>,
        exceptId: Long? = null,
    ): String? =
        when {
            name.isEmpty() -> "Hãy đặt tên cho thư mục"
            name.length > MAX_CHARS -> "Tên thư mục tối đa $MAX_CHARS ký tự"
            existing.any { (id, other) -> id != exceptId && collator.equals(other.lowercase(), name.lowercase()) } ->
                "Đã có thư mục tên “$name”"
            else -> null
        }

    /** [folders] in [sort] order: name A–Z (Vietnamese), newest first, or most books first. */
    fun sorted(
        folders: List<BookFolder>,
        sort: FolderSort,
    ): List<BookFolder> =
        when (sort) {
            FolderSort.NAME -> folders.sortedWith { a, b -> collator.compare(a.name, b.name) }
            FolderSort.CREATED -> folders.sortedByDescending { it.createdAtMillis }
            FolderSort.COUNT ->
                folders.sortedWith(
                    compareByDescending<BookFolder> { it.size }.thenComparator {
                        a,
                        b,
                        ->
                        collator.compare(a.name, b.name)
                    },
                )
        }
}
