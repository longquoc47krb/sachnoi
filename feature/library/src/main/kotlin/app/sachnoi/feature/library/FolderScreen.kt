package app.sachnoi.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.sachnoi.core.data.FolderNames
import app.sachnoi.core.data.FolderRepository
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.model.BookFolder
import app.sachnoi.core.model.FolderSort
import app.sachnoi.core.model.LibraryBook
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Where a book of a folder goes: into another folder instead of this one, or into it as well. */
enum class FolderTransfer(
    val title: String,
) {
    MOVE("Chuyển sang thư mục"),
    COPY("Sao chép vào thư mục"),
}

data class FolderUiState(
    val loading: Boolean = true,
    /** Null once the folder is gone (deleted). */
    val folder: BookFolder? = null,
    /** The folder's books, newest added first. */
    val books: List<LibraryBook> = emptyList(),
    val library: List<LibraryBook> = emptyList(),
    val byId: Map<String, LibraryBook> = emptyMap(),
    /** All folders, A–Z (for move and copy). */
    val folders: List<BookFolder> = emptyList(),
    val adding: Boolean = false,
    val renaming: Boolean = false,
    val deleting: Boolean = false,
    val actionsFor: LibraryBook? = null,
    /** Choosing the folder a book goes to. */
    val transfer: Pair<FolderTransfer, LibraryBook>? = null,
    /** Naming a new folder (from the move / copy chooser). */
    val creating: Boolean = false,
    val nameError: String? = null,
    val message: String? = null,
)

@HiltViewModel
class FolderViewModel
    @Inject
    constructor(
        private val folders: FolderRepository,
        library: LibraryRepository,
        savedState: SavedStateHandle,
    ) : ViewModel() {
        val folderId: Long = checkNotNull(savedState.get<Long>("folderId")) { "folderId missing" }
        private val ui = MutableStateFlow(FolderUiState())

        val state: StateFlow<FolderUiState> =
            combine(ui, folders.observeFolders(), library.observeBooks()) { s, all, books ->
                val byId = books.associateBy { it.id }
                val folder = all.firstOrNull { it.id == folderId }
                s.copy(
                    loading = false,
                    folder = folder,
                    books = folder?.bookIds?.mapNotNull { byId[it] }.orEmpty(),
                    library = books.sortedByDescending { it.lastOpenedAtMillis ?: it.addedAtMillis },
                    byId = byId,
                    folders = FolderNames.sorted(all, FolderSort.NAME),
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ui.value)

        fun showAdd(show: Boolean) = ui.update { it.copy(adding = show) }

        fun add(bookIds: List<String>) {
            ui.update { it.copy(adding = false) }
            if (bookIds.isEmpty()) return
            viewModelScope.launch {
                folders.add(folderId, bookIds)
                say("Đã thêm ${bookIds.size} sách")
            }
        }

        fun showRename(show: Boolean) = ui.update { it.copy(renaming = show, nameError = null) }

        fun rename(name: String) {
            viewModelScope.launch {
                val problem = folders.rename(folderId, name)
                ui.update {
                    if (problem ==
                        null
                    ) {
                        it.copy(renaming = false, nameError = null)
                    } else {
                        it.copy(nameError = problem)
                    }
                }
            }
        }

        fun showDelete(show: Boolean) = ui.update { it.copy(deleting = show) }

        fun delete() {
            ui.update { it.copy(deleting = false) }
            viewModelScope.launch { folders.delete(folderId) }
        }

        fun showActions(book: LibraryBook?) = ui.update { it.copy(actionsFor = book) }

        fun startTransfer(
            mode: FolderTransfer,
            book: LibraryBook,
        ) = ui.update { it.copy(actionsFor = null, transfer = mode to book) }

        fun cancelTransfer() = ui.update { it.copy(transfer = null, creating = false, nameError = null) }

        fun transferTo(target: BookFolder) {
            val (mode, book) = ui.value.transfer ?: return
            ui.update { it.copy(transfer = null) }
            viewModelScope.launch {
                when (mode) {
                    FolderTransfer.MOVE -> {
                        folders.move(folderId, target.id, listOf(book.id))
                        say("Đã chuyển sang “${target.name}”")
                    }
                    FolderTransfer.COPY -> {
                        folders.add(target.id, listOf(book.id))
                        say("Đã sao chép vào “${target.name}”")
                    }
                }
            }
        }

        fun showCreate(show: Boolean) = ui.update { it.copy(creating = show, nameError = null) }

        /** Creates a folder from the chooser and sends the book there at once. */
        fun createAndTransfer(name: String) {
            viewModelScope.launch {
                folders
                    .create(name)
                    .onSuccess { id ->
                        ui.update { it.copy(creating = false, nameError = null) }
                        transferTo(BookFolder(id, FolderNames.clean(name), System.currentTimeMillis(), emptyList()))
                    }.onFailure { e -> ui.update { it.copy(nameError = e.message) } }
            }
        }

        fun removeFromFolder(book: LibraryBook) {
            ui.update { it.copy(actionsFor = null) }
            viewModelScope.launch {
                folders.remove(folderId, listOf(book.id))
                say("Đã gỡ “${book.title}” khỏi thư mục (sách vẫn còn trong thư viện)")
            }
        }

        fun messageShown() = ui.update { it.copy(message = null) }

        private fun say(text: String) = ui.update { it.copy(message = text) }
    }

/** One folder: its books, adding books, renaming or deleting the folder. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderScreen(
    onBack: () -> Unit,
    onOpenBook: (bookId: String) -> Unit,
    onListen: (bookId: String) -> Unit,
    viewModel: FolderViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    val folder = s.folder
    // Deleted (here or elsewhere): nothing left to show.
    LaunchedEffect(s.loading, folder) { if (!s.loading && folder == null) onBack() }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(s.message) {
        s.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }
    var menu by rememberSaveable { mutableStateOf(false) }
    // A Box so the folder name panels (drawn in this window, see FolderNameDialog) can cover the screen.
    Box(Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(folder?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${folder?.size ?: 0} sách",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onBack,
                        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") }
                    },
                    actions = {
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Thêm") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("Đổi tên thư mục") }, onClick = {
                                    menu = false
                                    viewModel.showRename(true)
                                })
                                DropdownMenuItem(text = { Text("Xoá thư mục") }, onClick = {
                                    menu = false
                                    viewModel.showDelete(true)
                                })
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
            floatingActionButton = {
                ExtendedFloatingActionButton(
                    onClick = { viewModel.showAdd(true) },
                    icon = { Icon(Icons.Filled.Add, null) },
                    text = { Text("Thêm sách") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                when {
                    s.loading || folder == null -> Unit
                    s.books.isEmpty() ->
                        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center) {
                            CenteredText("Thư mục trống. Bấm “Thêm sách” để chọn sách từ thư viện.")
                        }
                    else ->
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 100.dp),
                            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(s.books, key = { it.id }) { book ->
                                BookTile(book, { onOpenBook(book.id) }, onLongClick = { viewModel.showActions(book) })
                            }
                        }
                }
            }
        }

        if (s.adding && folder != null) {
            // Fully open: the action button at the bottom must not start off screen.
            ModalBottomSheet(
                sheetState =
                    rememberModalBottomSheetState(
                        skipPartiallyExpanded = true,
                    ),
                onDismissRequest = {
                    viewModel.showAdd(false)
                },
            ) {
                BookPicker("Thêm sách vào “${folder.name}”", s.library, folder.bookIds.toSet(), viewModel::add)
            }
        }
        s.actionsFor?.let { book ->
            ModalBottomSheet(onDismissRequest = { viewModel.showActions(null) }) {
                FolderBookActions(
                    book,
                    onRead = {
                        viewModel.showActions(null)
                        onOpenBook(book.id)
                    },
                    onListen = {
                        viewModel.showActions(null)
                        onListen(book.id)
                    },
                    onMove = { viewModel.startTransfer(FolderTransfer.MOVE, book) },
                    onCopy = { viewModel.startTransfer(FolderTransfer.COPY, book) },
                    onRemove = { viewModel.removeFromFolder(book) },
                )
            }
        }
        s.transfer?.let { (mode, book) ->
            if (!s.creating) {
                // Fully open: the action button at the bottom must not start off screen.
                ModalBottomSheet(
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                    onDismissRequest = viewModel::cancelTransfer,
                ) {
                    FolderChooser(
                        "${mode.title}: “${book.title}”",
                        s.folders,
                        s.byId,
                        except = viewModel.folderId,
                        onPick = viewModel::transferTo,
                        onNewFolder = { viewModel.showCreate(true) },
                    )
                }
            }
        }
        if (s.deleting && folder != null) {
            DeleteFolderDialog(folder, onConfirm = viewModel::delete) { viewModel.showDelete(false) }
        }
        // Last, over everything in this window.
        if (s.creating) {
            FolderNameDialog(
                "Thư mục mới",
                "",
                "Tạo",
                s.nameError,
                viewModel::createAndTransfer,
            ) { viewModel.cancelTransfer() }
        }
        if (s.renaming && folder != null) {
            FolderNameDialog(
                "Đổi tên thư mục",
                folder.name,
                "Lưu",
                s.nameError,
                viewModel::rename,
            ) { viewModel.showRename(false) }
        }
    }
}

@Composable
private fun FolderBookActions(
    book: LibraryBook,
    onRead: () -> Unit,
    onListen: () -> Unit,
    onMove: () -> Unit,
    onCopy: () -> Unit,
    onRemove: () -> Unit,
) {
    val itemColors = ListItemDefaults.colors(containerColor = Color.Transparent)
    Column(Modifier.padding(bottom = 24.dp)) {
        Text(
            book.title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        listOf(
            Triple("Nghe tiếp", Icons.Filled.Headphones, onListen),
            Triple("Mở để đọc", Icons.AutoMirrored.Outlined.MenuBook, onRead),
            Triple("Chuyển sang thư mục khác", Icons.AutoMirrored.Outlined.DriveFileMove, onMove),
            Triple("Sao chép vào thư mục khác", Icons.Outlined.ContentCopy, onCopy),
            Triple("Gỡ khỏi thư mục này", Icons.Outlined.RemoveCircleOutline, onRemove),
        ).forEach { (label, icon, action) ->
            ListItem(
                headlineContent = { Text(label) },
                leadingContent = { Icon(icon, null) },
                colors = itemColors,
                modifier = Modifier.clickable(onClick = action),
            )
        }
        Text(
            "Gỡ khỏi thư mục không xoá sách khỏi thư viện.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
    }
}
