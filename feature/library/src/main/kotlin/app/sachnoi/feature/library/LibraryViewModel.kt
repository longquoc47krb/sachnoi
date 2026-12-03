package app.sachnoi.feature.library

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sachnoi.core.data.BookMatch
import app.sachnoi.core.data.BookMetadataLookup
import app.sachnoi.core.data.FolderNames
import app.sachnoi.core.data.FolderRepository
import app.sachnoi.core.data.ImportResult
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.model.BookFolder
import app.sachnoi.core.model.BookFormat
import app.sachnoi.core.model.CoverChoice
import app.sachnoi.core.model.FolderSort
import app.sachnoi.core.model.LibraryBook
import app.sachnoi.core.model.LibrarySort
import app.sachnoi.core.model.ReadingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale
import javax.inject.Inject

/** Which books the library shows (the "Tất cả ▾" menu and the home shortcuts). */
enum class Shelf(
    val label: String,
) {
    ALL("Tất cả"),
    READING("Đang đọc"),
    UNREAD("Chưa đọc"),
    FINISHED("Hoàn thành"),
    FAVORITE("Yêu thích"),
    ;

    fun contains(book: LibraryBook): Boolean =
        when (this) {
            ALL -> true
            READING -> book.status == ReadingStatus.READING
            UNREAD -> book.status == ReadingStatus.UNREAD
            FINISHED -> book.status == ReadingStatus.FINISHED
            FAVORITE -> book.favorite
        }
}

/** The two views of Thư viện: every book, or the reader's folders. */
enum class LibraryTab(
    val label: String,
) {
    BOOKS("Sách"),
    FOLDERS("Thư mục"),
}

data class LibraryUiState(
    val loading: Boolean = true,
    val books: List<LibraryBook> = emptyList(),
    val totalBooks: Int = 0,
    val query: String = "",
    val sort: LibrarySort = LibrarySort.RECENT,
    val shelf: Shelf = Shelf.ALL,
    /** Only books of this format, or all. */
    val format: BookFormat? = null,
    /** Formats present in the library (the filter only offers these). */
    val formats: List<BookFormat> = emptyList(),
    /** Book whose actions sheet is open (long press). */
    val actionsFor: LibraryBook? = null,
    /** Book being edited (title, authors, cover). */
    val editing: LibraryBook? = null,
    val editMessage: String? = null,
    /** The online look-up in "Sửa thông tin sách". */
    val lookup: BookLookupState = BookLookupState(),
    val grid: Boolean = true,
    val importing: Boolean = false,
    /** One-shot summary of the last import, shown in a snackbar. */
    val importMessage: String? = null,
    /** Files of the import in progress: done and total. */
    val importDone: Int = 0,
    val importTotal: Int = 0,
    /** Outcome of each file of the last import (the import screen lists them). */
    val importResults: List<ImportResult> = emptyList(),
    val pendingDelete: LibraryBook? = null,
    /** Book id → fraction of text prepared, while a PDF is being extracted in the background. */
    val preparing: Map<String, Float> = emptyMap(),
    val tab: LibraryTab = LibraryTab.BOOKS,
    /** Folders in [folderSort] order. */
    val folders: List<BookFolder> = emptyList(),
    val folderSort: FolderSort = FolderSort.NAME,
    /** Every book by id (folder covers). */
    val byId: Map<String, LibraryBook> = emptyMap(),
    /** Naming a new folder. */
    val creatingFolder: Boolean = false,
    val renamingFolder: BookFolder? = null,
    val deletingFolder: BookFolder? = null,
    /** Folder whose actions sheet is open (long press). */
    val folderActionsFor: BookFolder? = null,
    /** Book whose folders are being ticked ("Thêm vào thư mục…"). */
    val foldersFor: LibraryBook? = null,
    /** Its ticks while a new folder is being named from the check list (the new one is added ticked). */
    val pendingFolders: Set<Long>? = null,
    val nameError: String? = null,
    val folderMessage: String? = null,
)

/** The online look-up of a book's details: running, the matches, or why it failed. */
data class BookLookupState(
    val busy: Boolean = false,
    val results: List<BookMatch>? = null,
    val error: String? = null,
)

@HiltViewModel
class LibraryViewModel
    @Inject
    constructor(
        private val repository: LibraryRepository,
        private val folderRepository: FolderRepository,
        private val metadata: BookMetadataLookup,
        private val savedState: SavedStateHandle,
    ) : ViewModel() {
        private val ui =
            MutableStateFlow(
                LibraryUiState(
                    query = savedState["query"] ?: "",
                    sort = savedState.get<String>("sort")?.let(LibrarySort::valueOf) ?: LibrarySort.RECENT,
                    grid = savedState["grid"] ?: true,
                    shelf =
                        savedState.get<String>("shelf")?.let { runCatching { Shelf.valueOf(it) }.getOrNull() }
                            ?: Shelf.ALL,
                    format =
                        savedState.get<String>("format")?.let { f ->
                            BookFormat.entries.firstOrNull { it.name == f }
                        },
                    tab =
                        savedState.get<String>("tab")?.let { t -> LibraryTab.entries.firstOrNull { it.name == t } }
                            ?: LibraryTab.BOOKS,
                    folderSort =
                        savedState.get<String>("folderSort")?.let { f ->
                            FolderSort.entries.firstOrNull { it.name == f }
                        }
                            ?: FolderSort.NAME,
                ),
            )
        private val collator = Collator.getInstance(Locale.forLanguageTag("vi")).apply { strength = Collator.PRIMARY }

        val state: StateFlow<LibraryUiState> =
            combine(
                ui,
                repository.observeBooks(),
                repository.preparation,
                folderRepository.observeFolders(),
            ) { s, all, preparing, folders ->
                val q = s.query.trim()
                val filtered =
                    all.filter { b ->
                        (
                            q.isEmpty() ||
                                b.title.contains(q, ignoreCase = true) ||
                                b.authors.any { it.contains(q, ignoreCase = true) }
                        ) &&
                            s.shelf.contains(b) &&
                            (s.format == null || b.format == s.format)
                    }
                s.copy(
                    loading = false,
                    books = sort(filtered, s.sort),
                    totalBooks = all.size,
                    preparing = preparing,
                    formats = all.map { it.format }.distinct().sortedBy { it.ordinal },
                    actionsFor = s.actionsFor?.let { open -> all.firstOrNull { it.id == open.id } },
                    editing = s.editing?.let { open -> all.firstOrNull { it.id == open.id } },
                    folders = FolderNames.sorted(folders, s.folderSort),
                    byId = all.associateBy { it.id },
                    folderActionsFor = s.folderActionsFor?.let { open -> folders.firstOrNull { it.id == open.id } },
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ui.value)

        init {
            viewModelScope.launch {
                repository.resumePreparation()
                // Label scanned PDFs (books added before the label existed are checked once).
                repository.detectScannedBooks()
            }
        }

        val pickerMimeTypes: Array<String> get() = repository.pickerMimeTypes

        fun setQuery(query: String) {
            savedState["query"] = query
            ui.update { it.copy(query = query) }
        }

        fun setSort(sort: LibrarySort) {
            savedState["sort"] = sort.name
            ui.update { it.copy(sort = sort) }
        }

        fun setShelf(shelf: Shelf) {
            savedState["shelf"] = shelf.name
            ui.update { it.copy(shelf = shelf) }
        }

        fun setFormat(format: BookFormat?) = ui.update { it.copy(format = format) }

        fun showActions(book: LibraryBook?) = ui.update { it.copy(actionsFor = book) }

        fun edit(book: LibraryBook?) =
            ui.update { it.copy(editing = book, actionsFor = null, editMessage = null, lookup = BookLookupState()) }

        /** Looks the book up on Open Library and Google Books (only now: the title goes to them). */
        fun lookUp(
            title: String,
            authors: String,
        ) {
            viewModelScope.launch {
                ui.update { it.copy(lookup = BookLookupState(busy = true)) }
                val state =
                    try {
                        val found = metadata.search(title, authors.split(',', ';').firstOrNull())
                        BookLookupState(results = found)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        BookLookupState(error = e.message ?: "Không tìm được thông tin sách.")
                    }
                ui.update { it.copy(lookup = state) }
            }
        }

        /**
         * Fills the book from [match]: the author, the cover, the title, each only if asked; what is not asked
         * stays as typed ([title], [authors]). The sheet closes when it is done.
         */
        fun applyMatch(
            book: LibraryBook,
            match: BookMatch,
            fillAuthors: Boolean,
            fillCover: Boolean,
            fillTitle: Boolean,
            title: String,
            authors: String,
        ) {
            viewModelScope.launch {
                ui.update { it.copy(lookup = it.lookup.copy(busy = true)) }
                val newTitle = if (fillTitle) match.title else title
                val newAuthors =
                    if (fillAuthors &&
                        match.authors.isNotEmpty()
                    ) {
                        match.authors
                    } else {
                        authors.split(',', ';', '\n')
                    }
                repository.updateBookInfo(book.id, newTitle, newAuthors)
                var message: String? = null
                if (fillCover) {
                    val bytes = match.coverUrl?.let { metadata.cover(it) }
                    if (bytes == null || !repository.setCustomCoverBytes(book.id, bytes)) {
                        message = "Đã điền thông tin nhưng không tải được ảnh bìa."
                    }
                }
                ui.update {
                    it.copy(
                        editing =
                            if (message ==
                                null
                            ) {
                                null
                            } else {
                                it.editing
                            },
                        editMessage = message,
                        lookup = BookLookupState(),
                    )
                }
            }
        }

        fun saveInfo(
            book: LibraryBook,
            title: String,
            authors: List<String>,
        ) = viewModelScope.launch {
            repository.updateBookInfo(book.id, title, authors)
            ui.update { it.copy(editing = null) }
        }

        fun setCover(
            book: LibraryBook,
            choice: CoverChoice,
        ) = viewModelScope.launch { repository.setCoverChoice(book.id, choice) }

        fun pickCover(
            book: LibraryBook,
            uri: Uri,
        ) = viewModelScope.launch {
            if (!repository.setCustomCover(book.id, uri)) ui.update { it.copy(editMessage = "Không đọc được ảnh này") }
        }

        fun toggleFavorite(book: LibraryBook) =
            viewModelScope.launch { repository.setFavorite(book.id, !book.favorite) }

        fun toggleLayout() {
            ui.update { it.copy(grid = !it.grid) }
            savedState["grid"] = ui.value.grid
        }

        fun import(uris: List<Uri>) {
            if (uris.isEmpty()) return
            viewModelScope.launch {
                ui.update {
                    it.copy(
                        importing = true,
                        importMessage = null,
                        importDone = 0,
                        importTotal = uris.size,
                        importResults = emptyList(),
                    )
                }
                val results = mutableListOf<ImportResult>()
                for (uri in uris) {
                    results += repository.importBook(uri)
                    ui.update { it.copy(importDone = results.size, importResults = results.toList()) }
                }
                ui.update { it.copy(importing = false, importMessage = summarize(results)) }
                repository.detectScannedBooks()
            }
        }

        fun importMessageShown() = ui.update { it.copy(importMessage = null) }

        fun askDelete(book: LibraryBook) = ui.update { it.copy(pendingDelete = book, actionsFor = null) }

        fun cancelDelete() = ui.update { it.copy(pendingDelete = null) }

        fun confirmDelete() {
            val book = ui.value.pendingDelete ?: return
            ui.update { it.copy(pendingDelete = null) }
            viewModelScope.launch { repository.deleteBook(book.id) }
        }

        // ------------------------------------------------------------------ folders

        fun setTab(tab: LibraryTab) {
            savedState["tab"] = tab.name
            ui.update { it.copy(tab = tab) }
        }

        fun setFolderSort(sort: FolderSort) {
            savedState["folderSort"] = sort.name
            ui.update { it.copy(folderSort = sort) }
        }

        /** [keep]: the check list's ticks, when the new folder is asked for from there. */
        fun showCreateFolder(
            show: Boolean,
            keep: Set<Long>? = null,
        ) = ui.update { it.copy(creatingFolder = show, nameError = null, pendingFolders = keep ?: it.pendingFolders) }

        /** Creates a folder (from the Thư mục tab, or from a book's folder list, where it starts ticked). */
        fun createFolder(name: String) {
            viewModelScope.launch {
                folderRepository
                    .create(name)
                    .onSuccess { id ->
                        ui.update {
                            it.copy(
                                creatingFolder = false,
                                nameError = null,
                                // Back in a book's check list: the new folder comes ticked.
                                pendingFolders = if (it.foldersFor != null) it.pendingFolders.orEmpty() + id else null,
                            )
                        }
                    }.onFailure { e -> ui.update { it.copy(nameError = e.message) } }
            }
        }

        fun showFolderActions(folder: BookFolder?) = ui.update { it.copy(folderActionsFor = folder) }

        fun askRenameFolder(folder: BookFolder?) =
            ui.update {
                it.copy(renamingFolder = folder, folderActionsFor = null, nameError = null)
            }

        fun renameFolder(name: String) {
            val folder = ui.value.renamingFolder ?: return
            viewModelScope.launch {
                val problem = folderRepository.rename(folder.id, name)
                ui.update {
                    if (problem ==
                        null
                    ) {
                        it.copy(renamingFolder = null, nameError = null)
                    } else {
                        it.copy(nameError = problem)
                    }
                }
            }
        }

        fun askDeleteFolder(folder: BookFolder?) =
            ui.update { it.copy(deletingFolder = folder, folderActionsFor = null) }

        fun deleteFolder() {
            val folder = ui.value.deletingFolder ?: return
            ui.update { it.copy(deletingFolder = null) }
            viewModelScope.launch {
                folderRepository.delete(folder.id)
                ui.update { it.copy(folderMessage = "Đã xoá thư mục “${folder.name}”; sách vẫn còn trong thư viện") }
            }
        }

        /** Opens the folder check list of [book] ("Thêm vào thư mục…"). */
        fun showFoldersOf(book: LibraryBook?) =
            ui.update { it.copy(foldersFor = book, actionsFor = null, pendingFolders = null) }

        fun saveFoldersOf(
            book: LibraryBook,
            folderIds: Set<Long>,
        ) {
            ui.update { it.copy(foldersFor = null, pendingFolders = null) }
            viewModelScope.launch {
                folderRepository.setFoldersOf(book.id, folderIds)
                ui.update {
                    it.copy(
                        folderMessage =
                            if (folderIds.isEmpty()) {
                                "“${book.title}” không còn trong thư mục nào"
                            } else {
                                "Đã lưu thư mục của “${book.title}”"
                            },
                    )
                }
            }
        }

        fun folderMessageShown() = ui.update { it.copy(folderMessage = null) }

        private fun sort(
            books: List<LibraryBook>,
            sort: LibrarySort,
        ): List<LibraryBook> =
            when (sort) {
                LibrarySort.RECENT -> books.sortedByDescending { it.lastOpenedAtMillis ?: it.addedAtMillis }
                LibrarySort.ADDED -> books.sortedByDescending { it.addedAtMillis }
                LibrarySort.TITLE -> books.sortedWith { a, b -> collator.compare(a.title, b.title) }
                LibrarySort.AUTHOR ->
                    books.sortedWith { a, b ->
                        collator
                            .compare(a.authors.firstOrNull().orEmpty(), b.authors.firstOrNull().orEmpty())
                            .takeIf { it != 0 } ?: collator.compare(a.title, b.title)
                    }
            }

        private fun summarize(results: List<ImportResult>): String {
            val added = results.count { it is ImportResult.Added }
            val existing = results.count { it is ImportResult.AlreadyInLibrary }
            val failed = results.filterIsInstance<ImportResult.Failed>()
            return buildList {
                if (added > 0) add("Đã thêm $added cuốn")
                if (existing > 0) add("$existing cuốn đã có sẵn")
                failed.firstOrNull()?.let { add("Không mở được ${it.displayName}: ${it.reason}") }
                if (failed.size > 1) add("và ${failed.size - 1} file khác lỗi")
            }.joinToString(" · ")
        }
    }
