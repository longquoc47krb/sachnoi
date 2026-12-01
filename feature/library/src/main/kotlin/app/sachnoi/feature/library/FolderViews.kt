package app.sachnoi.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sachnoi.core.data.FolderNames
import app.sachnoi.core.designsystem.BookCover
import app.sachnoi.core.model.BookFolder
import app.sachnoi.core.model.LibraryBook

/**
 * A folder's cover: the covers of its latest four books in a 2 × 2 grid (empty cells stay plain);
 * a folder icon when it holds no book.
 */
@Composable
fun FolderCover(
    folder: BookFolder,
    books: Map<String, LibraryBook>,
    modifier: Modifier = Modifier,
) {
    val shown = folder.bookIds.mapNotNull { books[it] }.take(COLLAGE)
    Box(
        modifier
            .aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (shown.isEmpty()) {
            Icon(
                Icons.Outlined.Folder,
                null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp),
            )
        } else {
            Column(Modifier.fillMaxSize().padding(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                for (row in 0 until 2) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        for (col in 0 until 2) {
                            val book = shown.getOrNull(row * 2 + col)
                            Box(Modifier.weight(1f).fillMaxSize()) {
                                if (book != null) {
                                    BookCover(
                                        book.coverPath,
                                        book.title,
                                        Modifier.fillMaxSize(),
                                        author = book.authors.firstOrNull(),
                                        corner = 4.dp,
                                        elevation = 0.dp,
                                        maxPx = 300,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val COLLAGE = 4

/** A folder in the folders grid: collage, name, number of books. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderTile(
    folder: BookFolder,
    books: Map<String, LibraryBook>,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.clip(RoundedCornerShape(10.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FolderCover(folder, books, Modifier.fillMaxWidth())
        Text(
            folder.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            "${folder.size} sách",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Asks for a folder name (create or rename); [error] is shown under the field.
 *
 * Drawn in the screen's own window, not as a dialog: on some phones (seen on ColorOS) the keyboard
 * never shows over a dialog window, while it always does in the app's window (like the library's
 * search field). Call it last in a full-size Box so it covers the screen; it opens the keyboard by
 * itself and moves above it. Back or a tap outside the card closes it.
 */
@Composable
fun FolderNameDialog(
    title: String,
    initial: String,
    confirm: String,
    error: String?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // Cursor at the end of the old name when renaming.
    var field by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val name = field.text
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    BackHandler(onBack = onDismiss)
    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = SCRIM_ALPHA))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ).imePadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            // Taps on the card stay on the card.
            modifier =
                Modifier
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 12.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = field,
                    onValueChange = { field = it.copy(text = it.text.take(FolderNames.MAX_CHARS)) },
                    singleLine = true,
                    label = { Text("Tên thư mục") },
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                    keyboardOptions =
                        KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Done,
                        ),
                    keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onConfirm(name) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Huỷ") }
                    TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text(confirm) }
                }
            }
        }
    }
}

private const val SCRIM_ALPHA = 0.5f

/** Confirms deleting a folder (its books stay in the library). */
@Composable
fun DeleteFolderDialog(
    folder: BookFolder,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Xoá thư mục “${folder.name}”?") },
        text = { Text("Chỉ xoá thư mục. ${folder.size} cuốn sách trong đó vẫn còn trong thư viện.") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Xoá thư mục") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } },
    )
}

/** Picks one folder (to move or copy books into); [except] (the current folder) is left out. */
@Composable
fun FolderChooser(
    title: String,
    folders: List<BookFolder>,
    books: Map<String, LibraryBook>,
    except: Long?,
    onPick: (BookFolder) -> Unit,
    onNewFolder: () -> Unit,
) {
    val itemColors = ListItemDefaults.colors(containerColor = Color.Transparent)
    Column(Modifier.padding(bottom = 24.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(folders.filter { it.id != except }, key = { it.id }) { folder ->
                ListItem(
                    headlineContent = { Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text("${folder.size} sách") },
                    leadingContent = { FolderCover(folder, books, Modifier.width(36.dp)) },
                    colors = itemColors,
                    modifier = Modifier.clickable { onPick(folder) },
                )
            }
        }
        NewFolderItem(onNewFolder)
    }
}

/**
 * Ticks the folders a book is in ("Thêm vào thư mục…"); saving puts it in exactly those.
 * [checked] starts from [pending] when the reader comes back from naming a new folder, which
 * [onNewFolder] is given the ticks to keep.
 */
@Composable
fun FolderChecklist(
    book: LibraryBook,
    folders: List<BookFolder>,
    pending: Set<Long>?,
    onSave: (Set<Long>) -> Unit,
    onNewFolder: (Set<Long>) -> Unit,
) {
    val initial = folders.filter { book.id in it.bookIds }.map { it.id }.toSet()
    var checked by remember(book.id, pending) { mutableStateOf(pending ?: initial) }
    val itemColors = ListItemDefaults.colors(containerColor = Color.Transparent)
    Column(Modifier.padding(bottom = 24.dp)) {
        Text(
            "Thư mục của “${book.title}”",
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        Text(
            "Một cuốn sách có thể nằm trong nhiều thư mục.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(folders, key = { it.id }) { folder ->
                val on = folder.id in checked
                ListItem(
                    headlineContent = { Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text("${folder.size} sách") },
                    leadingContent = { Checkbox(checked = on, onCheckedChange = null) },
                    colors = itemColors,
                    modifier = Modifier.clickable { checked = if (on) checked - folder.id else checked + folder.id },
                )
            }
        }
        NewFolderItem { onNewFolder(checked) }
        Button(
            onClick = { onSave(checked) },
            enabled = checked != initial,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).fillMaxWidth(),
        ) { Text("Lưu") }
    }
}

@Composable
private fun NewFolderItem(onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text("Thư mục mới…") },
        leadingContent = { Icon(Icons.Filled.Add, null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** Picks several library books to add to a folder; books already in it are shown ticked and fixed. */
@Composable
fun BookPicker(
    title: String,
    books: List<LibraryBook>,
    already: Set<String>,
    onAdd: (List<String>) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var picked by rememberSaveable { mutableStateOf(listOf<String>()) }
    val q = query.trim()
    val shown =
        books.filter { b ->
            q.isEmpty() || b.title.contains(q, ignoreCase = true) || b.authors.any { it.contains(q, ignoreCase = true) }
        }
    val itemColors = ListItemDefaults.colors(containerColor = Color.Transparent)
    Column(Modifier.padding(bottom = 16.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        SearchField(query, { query = it }, Modifier.padding(horizontal = 16.dp))
        LazyColumn(Modifier.heightIn(max = 460.dp)) {
            items(shown, key = { it.id }) { book ->
                val inFolder = book.id in already
                val on = inFolder || book.id in picked
                ListItem(
                    headlineContent = { Text(book.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Text(
                            if (inFolder) "Đã có trong thư mục" else book.authors.firstOrNull() ?: "Chưa rõ tác giả",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = on, onCheckedChange = null, enabled = !inFolder)
                            Spacer(Modifier.width(4.dp))
                            BookCover(
                                book.coverPath,
                                book.title,
                                Modifier.width(32.dp).aspectRatio(2f / 3f),
                                author = book.authors.firstOrNull(),
                                corner = 4.dp,
                                maxPx = 160,
                            )
                        }
                    },
                    colors = itemColors,
                    modifier =
                        Modifier.clickable(enabled = !inFolder) {
                            picked = if (book.id in picked) picked - book.id else picked + book.id
                        },
                )
            }
        }
        Button(
            onClick = { onAdd(picked) },
            enabled = picked.isNotEmpty(),
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).fillMaxWidth(),
        ) { Text(if (picked.isEmpty()) "Chọn sách để thêm" else "Thêm ${picked.size} sách") }
    }
}
