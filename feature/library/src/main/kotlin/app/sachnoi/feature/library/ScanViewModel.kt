package app.sachnoi.feature.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sachnoi.core.data.FoundBook
import app.sachnoi.core.data.ImportResult
import app.sachnoi.core.data.LibraryScanner
import app.sachnoi.core.data.ScanSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The scan section of "Nhập sách". */
data class ScanUiState(
    val hasAccess: Boolean = false,
    val scanning: Boolean = false,
    val foundSoFar: Int = 0,
    /** Null until a scan finished. */
    val books: List<FoundBook>? = null,
    /** Keys of the books ticked to be added. */
    val selected: Set<String> = emptySet(),
    val adding: Boolean = false,
    val results: List<ImportResult> = emptyList(),
    val error: String? = null,
)

@HiltViewModel
class ScanViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val scanner: LibraryScanner,
    ) : ViewModel() {
        val settings: StateFlow<ScanSettings> = scanner.settings

        private val _state = MutableStateFlow(ScanUiState(hasAccess = scanner.hasAccess()))
        val state: StateFlow<ScanUiState> = _state.asStateFlow()
        private var job: Job? = null

        /** Called when the screen comes back (the reader may have just granted access in Settings). */
        fun refreshAccess() = _state.update { it.copy(hasAccess = scanner.hasAccess()) }

        fun scan() {
            if (_state.value.scanning) return
            job =
                viewModelScope.launch {
                    _state.update { it.copy(scanning = true, foundSoFar = 0, error = null, results = emptyList()) }
                    try {
                        val books = scanner.scan { n -> _state.update { it.copy(foundSoFar = n) } }
                        _state.update {
                            it.copy(
                                scanning = false,
                                books = books,
                                // New files are ticked; files seen before stay unticked (maybe deleted on purpose).
                                selected = books.filter { b -> b.isNew }.map { b -> b.key }.toSet(),
                            )
                        }
                    } catch (e: CancellationException) {
                        _state.update { it.copy(scanning = false) }
                        throw e
                    } catch (e: Exception) {
                        _state.update { it.copy(scanning = false, error = e.message ?: e.javaClass.simpleName) }
                    }
                }
        }

        fun stop() {
            job?.cancel()
        }

        fun toggle(key: String) =
            _state.update { it.copy(selected = if (key in it.selected) it.selected - key else it.selected + key) }

        fun selectAll(all: Boolean) =
            _state.update { s ->
                s.copy(
                    selected =
                        if (all) {
                            s.books
                                .orEmpty()
                                .map { it.key }
                                .toSet()
                        } else {
                            emptySet()
                        },
                )
            }

        /** Adds the ticked books to the library. */
        fun addSelected() {
            val s = _state.value
            val chosen = s.books.orEmpty().filter { it.key in s.selected }
            if (chosen.isEmpty() || s.adding) return
            viewModelScope.launch {
                _state.update { it.copy(adding = true, results = emptyList()) }
                val results = scanner.add(chosen)
                val added = results.count { it is ImportResult.Added }
                scanner.note("Đã thêm $added sách từ lần quét thủ công")
                _state.update { st ->
                    st.copy(
                        adding = false,
                        results = results,
                        books = st.books?.map { b -> if (b.key in st.selected) b.copy(isNew = false) else b },
                        selected = emptySet(),
                    )
                }
            }
        }

        fun setAuto(on: Boolean) = scanner.setAuto(on)

        /** A folder picked with the system folder chooser (the grant is kept across restarts). */
        fun useFolder(tree: Uri) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val name = DocumentsContract.getTreeDocumentId(tree).substringAfterLast(':').ifBlank { "Bộ nhớ trong" }
            scanner.setFolder(tree, name)
            _state.update { it.copy(books = null, selected = emptySet(), results = emptyList(), hasAccess = true) }
        }

        fun useDownloads() {
            scanner.setFolder(null, null)
            _state.update {
                it.copy(
                    books = null,
                    selected = emptySet(),
                    results = emptyList(),
                    hasAccess = scanner.hasAccess(),
                )
            }
        }
    }
