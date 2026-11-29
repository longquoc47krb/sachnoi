package app.sachnoi.feature.library

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sachnoi.core.data.ImportResult
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.model.LibraryBook
import app.sachnoi.core.model.LibrarySort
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

data class LibraryUiState(
    val loading: Boolean = true,
    val books: List<LibraryBook> = emptyList(),
    val totalBooks: Int = 0,
    val query: String = "",
    val sort: LibrarySort = LibrarySort.RECENT,
    val grid: Boolean = true,
    val importing: Boolean = false,
    /** One-shot summary of the last import, shown in a snackbar. */
    val importMessage: String? = null,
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
                ),
            )
        private val collator = Collator.getInstance(Locale.forLanguageTag("vi")).apply { strength = Collator.PRIMARY }

        val state: StateFlow<LibraryUiState> =
            combine(ui, repository.observeBooks(), repository.preparation) { s, all, preparing ->
                val q = s.query.trim()
                val filtered =
                    all.filter { b ->
                        q.isEmpty() ||
                            b.title.contains(q, ignoreCase = true) ||
                            b.authors.any { it.contains(q, ignoreCase = true) }
                    }
                s.copy(loading = false, books = sort(filtered, s.sort), totalBooks = all.size, preparing = preparing)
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

        fun toggleLayout() {
            ui.update { it.copy(grid = !it.grid) }
            savedState["grid"] = ui.value.grid
        }

        fun import(uris: List<Uri>) {
            if (uris.isEmpty()) return
            viewModelScope.launch {
                ui.update { it.copy(importing = true, importMessage = null) }
                val results = repository.importBooks(uris)
                ui.update { it.copy(importing = false, importMessage = summarize(results)) }
                repository.detectScannedBooks()
            }
        }

        fun importMessageShown() = ui.update { it.copy(importMessage = null) }

        fun askDelete(book: LibraryBook) = ui.update { it.copy(pendingDelete = book) }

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
