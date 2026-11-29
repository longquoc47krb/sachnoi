package app.sachnoi.feature.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sachnoi.core.designsystem.BookCover
import app.sachnoi.core.designsystem.ProgressLine
import app.sachnoi.core.model.LibraryBook
import app.sachnoi.core.model.LibrarySort

/** Thư viện sách: search, shelf and format filters, grid or list, reading status of every book. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpenBook: (bookId: String) -> Unit,
    onListen: (bookId: String) -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Thư viện sách") },
                actions = { SortMenu(state.sort, viewModel::setSort) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onImport,
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("Thêm sách") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SearchField(state.query, viewModel::setQuery, Modifier.padding(horizontal = 16.dp))
            Filters(state, viewModel)
            when {
                state.loading -> Unit
                state.totalBooks == 0 -> EmptyLibrary(onImport)
                state.books.isEmpty() -> CenteredText("Không có sách nào khớp bộ lọc.")
                state.grid -> BookGrid(state, onOpenBook, viewModel::showActions)
                else -> BookList(state, onOpenBook, viewModel::showActions)
            }
        }
    }

    state.actionsFor?.let { book ->
        ModalBottomSheet(onDismissRequest = { viewModel.showActions(null) }) {
            BookActions(
                book,
                onRead = {
                    viewModel.showActions(null)
                    onOpenBook(book.id)
                },
                onListen = {
                    viewModel.showActions(null)
                    onListen(book.id)
                },
                onFavorite = { viewModel.toggleFavorite(book) },
                onEdit = { viewModel.edit(book) },
                onDelete = { viewModel.askDelete(book) },
            )
        }
    }

    state.editing?.let { book ->
        ModalBottomSheet(onDismissRequest = { viewModel.edit(null) }) {
            EditBookSheet(
                book,
                onSave = { title, authors -> viewModel.saveInfo(book, title, authors) },
                onCover = { viewModel.setCover(book, it) },
                onPickCover = { viewModel.pickCover(book, it) },
                onClose = { viewModel.edit(null) },
            )
            state.editMessage?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }

    state.pendingDelete?.let { book ->
        AlertDialog(
            onDismissRequest = viewModel::cancelDelete,
            title = { Text("Xoá “${book.title}”?") },
            text = {
                Text(
                    "Sách, vị trí đang nghe và bookmark của cuốn này sẽ bị xoá khỏi máy. File gốc của bạn không bị ảnh hưởng.",
                )
            },
            confirmButton = { TextButton(onClick = viewModel::confirmDelete) { Text("Xoá") } },
            dismissButton = { TextButton(onClick = viewModel::cancelDelete) { Text("Huỷ") } },
        )
    }
}

/** A rounded search field on a soft background. */
@Composable
fun SearchField(
    query: String,
    onQuery: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    TextField(
        value = query,
        onValueChange = onQuery,
        placeholder = { Text("Tìm kiếm sách, tác giả…") },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        singleLine = true,
        shape = RoundedCornerShape(24.dp),
        colors =
            TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun Filters(
    state: LibraryUiState,
    viewModel: LibraryViewModel,
) {
    var shelfMenu by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box {
                FilterChip(
                    selected = true,
                    onClick = { shelfMenu = true },
                    label = { Text(state.shelf.label) },
                    trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null) },
                )
                DropdownMenu(expanded = shelfMenu, onDismissRequest = { shelfMenu = false }) {
                    Shelf.entries.forEach { shelf ->
                        DropdownMenuItem(text = { Text(shelf.label) }, onClick = {
                            viewModel.setShelf(shelf)
                            shelfMenu = false
                        })
                    }
                }
            }
            if (state.formats.size > 1) {
                state.formats.forEach { format ->
                    FilterChip(
                        selected = state.format == format,
                        onClick = { viewModel.setFormat(if (state.format == format) null else format) },
                        label = { Text(format.name) },
                    )
                }
            }
        }
        IconButton(onClick = { if (!state.grid) viewModel.toggleLayout() }) {
            Icon(Icons.Filled.GridView, "Dạng lưới", tint = tintIf(state.grid))
        }
        IconButton(onClick = { if (state.grid) viewModel.toggleLayout() }) {
            Icon(Icons.AutoMirrored.Filled.ViewList, "Dạng danh sách", tint = tintIf(!state.grid))
        }
    }
}

@Composable
private fun tintIf(selected: Boolean) =
    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant

@Composable
private fun SortMenu(
    sort: LibrarySort,
    onSort: (LibrarySort) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "Sắp xếp") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            LibrarySort.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text(sortLabel(s), fontWeight = if (s == sort) FontWeight.SemiBold else null) },
                    onClick = {
                        onSort(s)
                        open = false
                    },
                )
            }
        }
    }
}

private fun sortLabel(sort: LibrarySort) =
    when (sort) {
        LibrarySort.RECENT -> "Đọc gần nhất"
        LibrarySort.TITLE -> "Tên A–Z"
        LibrarySort.AUTHOR -> "Tác giả"
        LibrarySort.ADDED -> "Ngày thêm"
    }

@Composable
private fun BookGrid(
    state: LibraryUiState,
    onOpen: (String) -> Unit,
    onLongPress: (LibraryBook) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 100.dp),
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(state.books, key = { it.id }) { book ->
            BookTile(
                book,
                { onOpen(book.id) },
                onLongClick = { onLongPress(book) },
                preparing = state.preparing[book.id],
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookList(
    state: LibraryUiState,
    onOpen: (String) -> Unit,
    onLongPress: (LibraryBook) -> Unit,
) {
    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp), modifier = Modifier.fillMaxSize()) {
        items(state.books, key = { it.id }) { book ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .combinedClickable(onClick = { onOpen(book.id) }, onLongClick = { onLongPress(book) })
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BookCover(
                    book.coverPath,
                    book.title,
                    Modifier.width(54.dp).aspectRatio(2f / 3f),
                    author = book.authors.firstOrNull(),
                    corner = 6.dp,
                    maxPx = 240,
                ) { CoverBadges(book) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        book.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        (book.authors.firstOrNull() ?: "Chưa rõ tác giả") + " · " + book.format.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val preparing = state.preparing[book.id]
                    if (preparing != null) {
                        Text("Đang chuẩn bị ${(preparing * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                    } else {
                        StatusLine(book)
                    }
                    book.progress?.let { ProgressLine(it, Modifier.fillMaxWidth(LIST_PROGRESS_WIDTH)) }
                }
            }
        }
    }
}

private const val LIST_PROGRESS_WIDTH = 0.7f

@Composable
private fun BookActions(
    book: LibraryBook,
    onRead: () -> Unit,
    onListen: () -> Unit,
    onFavorite: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.padding(bottom = 24.dp)) {
        Text(
            book.title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        val itemColors = ListItemDefaults.colors(containerColor = Color.Transparent)
        ListItem(
            headlineContent = { Text("Nghe tiếp") },
            leadingContent = { Icon(Icons.Filled.Headphones, null) },
            colors = itemColors,
            modifier = Modifier.clickable(onClick = onListen),
        )
        ListItem(
            headlineContent = { Text("Mở để đọc") },
            leadingContent = { Icon(Icons.AutoMirrored.Outlined.MenuBook, null) },
            colors = itemColors,
            modifier = Modifier.clickable(onClick = onRead),
        )
        ListItem(
            headlineContent = { Text(if (book.favorite) "Bỏ yêu thích" else "Thêm vào yêu thích") },
            leadingContent = {
                Icon(
                    if (book.favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    null,
                    tint = Color(0xFFE5484D),
                )
            },
            colors = itemColors,
            modifier = Modifier.clickable(onClick = onFavorite),
        )
        ListItem(
            headlineContent = { Text("Sửa tên, tác giả, ảnh bìa") },
            leadingContent = { Icon(Icons.Outlined.Edit, null) },
            colors = itemColors,
            modifier = Modifier.clickable(onClick = onEdit),
        )
        ListItem(
            headlineContent = { Text("Xoá khỏi thư viện") },
            leadingContent = { Icon(Icons.Outlined.Delete, null) },
            colors = itemColors,
            modifier = Modifier.clickable(onClick = onDelete),
        )
    }
}

@Composable
private fun EmptyLibrary(onImport: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.AutoMirrored.Outlined.MenuBook,
            null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        Text("Chưa có sách nào", style = MaterialTheme.typography.titleMedium)
        Text(
            "Thêm sách EPUB, PDF, MOBI/AZW3, Word (DOCX), TXT hoặc HTML từ máy. Sách được chép vào app nên vẫn đọc được khi bạn xoá hay di chuyển file gốc.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        TextButton(onClick = onImport) { Text("Thêm sách") }
    }
}

@Composable
internal fun CenteredText(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
}
