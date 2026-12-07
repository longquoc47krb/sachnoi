package app.sachnoi.feature.library

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sachnoi.core.data.FolderNames
import app.sachnoi.core.data.FolderRepository
import app.sachnoi.core.data.ImportResult
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.data.ai.AiErrorKind
import app.sachnoi.core.data.ai.AiException
import app.sachnoi.core.data.ai.FolderSuggester
import app.sachnoi.core.data.ai.FolderSuggestions
import app.sachnoi.core.model.BookFolder
import app.sachnoi.core.model.BookFormat
import app.sachnoi.core.model.CoverChoice
import app.sachnoi.core.model.FolderSort
import app.sachnoi.core.model.LibraryBook
import app.sachnoi.core.model.LibrarySort
import app.sachnoi.core.model.ReadingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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

/** One collection the AI proposed, as the reader edits it before accepting. */
data class AiCollection(
    val name: String,
    val bookIds: List<String>,
    val existingId: Long?,
    val checked: Boolean = true,
)

/** The "Phân loại bằng AI" panel of the Thư mục tab. */
sealed interface AiFolders {
    /** Waiting for the AI; [books] were sent. */
    data class Asking(
        val books: Int,
    ) : AiFolders

    data class Failed(
        val message: String,
        /** The key is missing or wrong: offer the AI settings. */
        val needsKey: Boolean,
    ) : AiFolders

    data class Proposal(
        val collections: List<AiCollection>,
        val remaining: Int,
    ) : AiFolders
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
    /** Only books of this genre, or all. */
    val genre: String? = null,
    /** Genres present in the library (the filter only offers these). */
    val genres: List<String> = emptyList(),
    /** Book whose actions sheet is open (long press). */
    val actionsFor: LibraryBook? = null,
    /** Book being edited (title, authors, cover). */
    val editing: LibraryBook? = null,
    val editMessage: String? = null,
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
    val aiFolders: AiFolders? = null,
)

@HiltViewModel
class LibraryViewModel
    @Inject
    constructor(
        private val repository: LibraryRepository,
        private val folderRepository: FolderRepository,
        private val folderSuggester: FolderSuggester,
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
                    genre = savedState["genre"],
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
                            (s.format == null || b.format == s.format) &&
                            (s.genre == null || s.genre in b.genres)
                    }
                s.copy(
                    loading = false,
                    books = sort(filtered, s.sort),
                    totalBooks = all.size,
                    preparing = preparing,
                    formats = all.map { it.format }.distinct().sortedBy { it.ordinal },
                    genres = all.flatMap { it.genres }.distinct().sortedWith(collator),
                    // A genre no book has any more (the last one was changed) must not filter everything out.
                    genre = s.genre?.takeIf { g -> all.any { g in it.genres } },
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

        fun setGenre(genre: String?) {
            savedState["genre"] = genre
            ui.update { it.copy(genre = genre) }
        }

        fun showActions(book: LibraryBook?) = ui.update { it.copy(actionsFor = book) }

        fun edit(book: LibraryBook?) =
            ui.update { it.copy(editing = book, actionsFor = null, editMessage = null) }

        fun saveInfo(
            book: LibraryBook,
            title: String,
            authors: List<String>,
            genres: List<String>,
        ) = viewModelScope.launch {
            repository.updateBookInfo(book.id, title, authors)
            repository.setGenres(book.id, genres)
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

        private var aiJob: Job? = null

        /** Asks the AI to group the books that are in no folder yet into folders (a proposal, nothing is made yet). */
        fun suggestFolders() {
            val s = state.value
            val inFolder = s.folders.flatMapTo(HashSet()) { it.bookIds }
            val unfiled = s.byId.values.filter { it.id !in inFolder }.sortedByDescending { it.addedAtMillis }
            when {
                s.byId.isEmpty() -> return ui.update { it.copy(folderMessage = "Thư viện chưa có sách nào.") }
                unfiled.size < 2 ->
                    return ui.update { it.copy(folderMessage = "Mọi sách đã nằm trong thư mục, không còn gì để phân loại.") }
                !folderSuggester.configured ->
                    return ui.update {
                        it.copy(aiFolders = AiFolders.Failed("Chưa nhập khoá API OpenRouter cho AI.", needsKey = true))
                    }
            }
            ui.update { it.copy(aiFolders = AiFolders.Asking(minOf(unfiled.size, FolderSuggestions.MAX_BOOKS))) }
            aiJob?.cancel()
            aiJob =
                viewModelScope.launch {
                    try {
                        val result = folderSuggester.suggest(unfiled, s.folders)
                        val proposal =
                            AiFolders.Proposal(
                                result.folders.map { AiCollection(it.name, it.bookIds, it.existingId) },
                                result.remaining,
                            )
                        ui.update { it.copy(aiFolders = proposal) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: AiException) {
                        ui.update {
                            it.copy(aiFolders = AiFolders.Failed(e.message.orEmpty(), e.kind == AiErrorKind.BAD_KEY))
                        }
                    } catch (e: Exception) {
                        ui.update { it.copy(aiFolders = AiFolders.Failed("Không hỏi được AI: ${e.message.orEmpty()}", false)) }
                    }
                }
        }

        fun dismissAiFolders() {
            aiJob?.cancel()
            ui.update { it.copy(aiFolders = null) }
        }

        private fun editProposal(change: (List<AiCollection>) -> List<AiCollection>) =
            ui.update {
                val p = it.aiFolders as? AiFolders.Proposal ?: return@update it
                it.copy(aiFolders = p.copy(collections = change(p.collections)))
            }

        fun toggleAiCollection(index: Int) =
            editProposal { list -> list.mapIndexed { i, c -> if (i == index) c.copy(checked = !c.checked) else c } }

        fun renameAiCollection(
            index: Int,
            name: String,
        ) = editProposal { list -> list.mapIndexed { i, c -> if (i == index) c.copy(name = name.take(FolderNames.MAX_CHARS)) else c } }

        fun dropAiBook(
            index: Int,
            bookId: String,
        ) = editProposal { list -> list.mapIndexed { i, c -> if (i == index) c.copy(bookIds = c.bookIds - bookId) else c } }

        /** Makes the ticked collections (folders by those names) and puts their books in. */
        fun applyAiFolders() {
            val p = ui.value.aiFolders as? AiFolders.Proposal ?: return
            val chosen = p.collections.filter { it.checked && it.name.isNotBlank() && it.bookIds.isNotEmpty() }
            ui.update { it.copy(aiFolders = null) }
            if (chosen.isEmpty()) return
            viewModelScope.launch {
                var done = 0
                for (c in chosen) {
                    if (folderRepository.addToNamed(c.name, c.existingId, c.bookIds)) done++
                    // A collection that is one of the genres adds that genre to its books (a book in two keeps both).
                    FolderSuggestions.genreOf(c.name)?.let { g -> c.bookIds.forEach { id -> repository.addGenres(id, listOf(g)) } }
                }
                ui.update {
                    it.copy(
                        folderMessage =
                            if (done == chosen.size) "Đã tạo $done thư mục từ gợi ý của AI." else "Chỉ tạo được $done/${chosen.size} thư mục.",
                    )
                }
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
