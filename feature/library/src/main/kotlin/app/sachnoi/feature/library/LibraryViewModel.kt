package app.sachnoi.feature.library

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sachnoi.core.data.ImportResult
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.model.BookFormat
import app.sachnoi.core.model.CoverChoice
import app.sachnoi.core.model.LibraryBook
import app.sachnoi.core.model.LibrarySort
import app.sachnoi.core.model.ReadingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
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
)

@HiltViewModel
class LibraryViewModel
    @Inject
    constructor(
        private val repository: LibraryRepository,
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
                ),
            )
        private val collator = Collator.getInstance(Locale.forLanguageTag("vi")).apply { strength = Collator.PRIMARY }

        val state: StateFlow<LibraryUiState> =
            combine(ui, repository.observeBooks(), repository.preparation) { s, all, preparing ->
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

        fun edit(book: LibraryBook?) = ui.update { it.copy(editing = book, actionsFor = null, editMessage = null) }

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
