package app.sachnoi.feature.library

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sachnoi.core.model.LibraryBook
import app.sachnoi.core.model.LibrarySort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpenBook: (bookId: String) -> Unit,
    onOpenVoices: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            viewModel.import(uris)
        }
    LaunchedEffect(state.importMessage) {
        state.importMessage?.let {
            snackbar.showSnackbar(it)
            viewModel.importMessageShown()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Thư viện") },
                actions = {
                    TextButton(onClick = onOpenVoices) { Text("Giọng") }
                    TextButton(onClick = onOpenSettings) { Text("Cài đặt") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { picker.launch(viewModel.pickerMimeTypes) }) {
                Text(if (state.importing) "Đang thêm…" else "Thêm sách")
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.importing) LinearProgressIndicator(Modifier.fillMaxWidth())
            Toolbar(state, viewModel)
            when {
                state.loading -> Unit
                state.totalBooks == 0 -> EmptyLibrary(onImport = { picker.launch(viewModel.pickerMimeTypes) })
                state.books.isEmpty() -> CenteredText("Không có sách nào khớp “${state.query}”.")
                state.grid -> BookGrid(state.books, state.preparing, onOpenBook, viewModel::askDelete)
                else -> BookList(state.books, state.preparing, onOpenBook, viewModel::askDelete)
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

@Composable
private fun Toolbar(
    state: LibraryUiState,
    viewModel: LibraryViewModel,
) {
    var sortMenu by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::setQuery,
            placeholder = { Text("Tìm tên sách, tác giả") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        Box {
            TextButton(onClick = { sortMenu = true }) { Text(sortLabel(state.sort)) }
            DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                LibrarySort.entries.forEach { s ->
                    DropdownMenuItem(text = { Text(sortLabel(s)) }, onClick = {
                        viewModel.setSort(s)
                        sortMenu = false
                    })
                }
            }
        }
        TextButton(onClick = viewModel::toggleLayout) { Text(if (state.grid) "Danh sách" else "Lưới") }
    }
}

private fun sortLabel(sort: LibrarySort) =
    when (sort) {
        LibrarySort.RECENT -> "Vừa mở"
        LibrarySort.TITLE -> "Tên A–Z"
        LibrarySort.AUTHOR -> "Tác giả"
        LibrarySort.ADDED -> "Mới thêm"
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookGrid(
    books: List<LibraryBook>,
    preparing: Map<String, Float>,
    onOpen: (String) -> Unit,
    onLongPress: (LibraryBook) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 110.dp),
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(books, key = { it.id }) { book ->
            Column(
                Modifier.combinedClickable(onClick = { onOpen(book.id) }, onLongClick = { onLongPress(book) }),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Cover(book, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
                ReadProgress(book)
                Text(
                    book.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle(book, preparing[book.id]),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookList(
    books: List<LibraryBook>,
    preparing: Map<String, Float>,
    onOpen: (String) -> Unit,
    onLongPress: (LibraryBook) -> Unit,
) {
    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp), modifier = Modifier.fillMaxSize()) {
        items(books, key = { it.id }) { book ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .combinedClickable(onClick = { onOpen(book.id) }, onLongClick = { onLongPress(book) })
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(book, Modifier.width(48.dp).aspectRatio(2f / 3f))
                Column(Modifier.weight(1f)) {
                    Text(
                        book.title,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        subtitle(book, preparing[book.id]),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    ReadProgress(book, Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

/** A thin bar of how much of the book was read; nothing for a book never opened. */
@Composable
private fun ReadProgress(
    book: LibraryBook,
    modifier: Modifier = Modifier,
) {
    val progress = book.progress ?: return
    LinearProgressIndicator(
        progress = { progress },
        modifier = modifier.fillMaxWidth().height(3.dp),
        drawStopIndicator = {},
    )
}

/** "37%" ("100%" only when the end is reached; "<1%" just after starting). */
internal fun percent(progress: Float): String {
    val p = (progress * 100).toInt()
    return if (p == 0 && progress > 0f) "<1%" else "$p%"
}

private fun subtitle(
    book: LibraryBook,
    prepared: Float?,
): String {
    if (prepared != null) return "Đang chuẩn bị ${(prepared * 100).toInt()}%"
    val author = book.authors.firstOrNull() ?: book.format.name
    val progress = book.progress?.let { " · đã đọc ${percent(it)}" }.orEmpty()
    return author + progress
}

/** Loads the stored JPEG off the main thread; falls back to a title card. */
@Composable
private fun Cover(
    book: LibraryBook,
    modifier: Modifier,
) {
    val bitmap by produceState<ImageBitmap?>(null, book.coverPath) {
        value =
            book.coverPath?.let { path ->
                withContext(
                    Dispatchers.IO,
                ) { runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull() }
            }
    }
    val shape = RoundedCornerShape(6.dp)
    val image = bitmap
    Box(modifier) {
        if (image != null) {
            Image(
                image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize().clip(shape),
            )
        } else {
            Box(
                Modifier
                    .matchParentSize()
                    .clip(
                        shape,
                    ).background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    book.title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    textAlign = TextAlign.Center,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (book.scanned) ScanBadge(Modifier.align(Alignment.TopStart).padding(4.dp))
    }
}

/** Marks a scanned book (page images: its text comes from OCR, which may have mistakes). */
@Composable
private fun ScanBadge(modifier: Modifier) {
    Text(
        "SCAN",
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onTertiary,
        modifier =
            modifier
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.tertiary)
                .padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

@Composable
private fun EmptyLibrary(onImport: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Chưa có sách nào", style = MaterialTheme.typography.titleMedium)
        Text(
            "Thêm sách EPUB, PDF, MOBI/AZW3, Word (DOCX), TXT hoặc HTML từ máy. Sách được chép vào app nên vẫn đọc được khi bạn xoá hay di chuyển file gốc.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        TextButton(onClick = onImport) { Text("Chọn sách…") }
    }
}

@Composable
private fun CenteredText(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}
