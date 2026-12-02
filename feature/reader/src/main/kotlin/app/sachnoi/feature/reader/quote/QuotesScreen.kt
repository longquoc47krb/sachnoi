package app.sachnoi.feature.reader.quote

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sachnoi.core.model.Quote

/** The reader's saved quotes: search, filter by book, author, collection or favourites, and edit. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuotesScreen(
    onBack: () -> Unit,
    onOpenInBook: (Quote) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: QuotesViewModel = hiltViewModel(),
) {
    val all by viewModel.quotes.collectAsStateWithLifecycle()
    var filter by remember { mutableStateOf(QuoteFilter()) }
    var editing by remember { mutableStateOf<Quote?>(null) }
    var deleting by remember { mutableStateOf<Quote?>(null) }
    var filing by remember { mutableStateOf<Quote?>(null) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Trích dẫn") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") }
                },
            )
        },
    ) { padding ->
        val quotes = all
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (quotes == null) return@Column
            if (quotes.isEmpty()) {
                Text(
                    "Chưa có trích dẫn nào. Nhấn giữ một câu khi đọc, rồi chọn “Tạo trích dẫn”.",
                    modifier = Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            OutlinedTextField(
                value = filter.query,
                onValueChange = { filter = filter.copy(query = it) },
                label = { Text("Tìm trích dẫn") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            FilterRow(quotes, filter) { filter = it }
            val shown = quotes.filtered(filter)
            if (shown.isEmpty()) {
                Text(
                    "Không có trích dẫn khớp.",
                    modifier = Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(shown, key = { it.id }) { q ->
                    QuoteRow(
                        q,
                        onFavorite = { viewModel.setFavorite(q.id, !q.favorite) },
                        onEdit = { editing = q },
                        onFile = { filing = q },
                        onOpen = { onOpenInBook(q) },
                        onDelete = { deleting = q },
                    )
                }
            }
        }
    }
    editing?.let { q ->
        QuoteEditor(initial = q.toDraft(), onSave = viewModel::save, onClose = { editing = null })
    }
    deleting?.let { q ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Xoá trích dẫn?") },
            text = { Text(q.content, maxLines = 4, overflow = TextOverflow.Ellipsis) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(q.id)
                    deleting = null
                }) { Text("Xoá") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Huỷ") } },
        )
    }
    filing?.let { q ->
        CollectionDialog(
            current = q.collection,
            existing =
                all
                    .orEmpty()
                    .map { it.collection }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .sorted(),
            onDone = {
                viewModel.setCollection(q.id, it)
                filing = null
            },
            onDismiss = { filing = null },
        )
    }
}

@Composable
private fun FilterRow(
    quotes: List<Quote>,
    filter: QuoteFilter,
    onChange: (QuoteFilter) -> Unit,
) {
    androidx.compose.foundation.lazy.LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            FilterChip(
                selected = filter.favoritesOnly,
                onClick = { onChange(filter.copy(favoritesOnly = !filter.favoritesOnly)) },
                label = { Text("Yêu thích") },
            )
        }
        item {
            ChoiceChip("Sách", filter.book, quotes.map { it.bookTitle }) { onChange(filter.copy(book = it)) }
        }
        item {
            ChoiceChip("Tác giả", filter.author, quotes.map { it.author }) { onChange(filter.copy(author = it)) }
        }
        item {
            ChoiceChip(
                "Bộ sưu tập",
                filter.collection,
                quotes.map { it.collection },
            ) { onChange(filter.copy(collection = it)) }
        }
    }
}

/** A chip that opens a menu of the distinct values; choosing the chosen one again clears it. */
@Composable
private fun ChoiceChip(
    label: String,
    value: String,
    options: List<String>,
    onChoose: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val values = options.filter { it.isNotBlank() }.distinct().sorted()
    Box {
        FilterChip(
            selected = value.isNotBlank(),
            onClick = { open = true },
            label = { Text(value.ifBlank { label }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            enabled = values.isNotEmpty(),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (value.isNotBlank()) {
                DropdownMenuItem(text = { Text("Bỏ lọc") }, onClick = {
                    open = false
                    onChoose("")
                })
            }
            values.forEach { v ->
                DropdownMenuItem(text = { Text(v) }, onClick = {
                    open = false
                    onChoose(if (v == value) "" else v)
                })
            }
        }
    }
}

@Composable
private fun QuoteRow(
    q: Quote,
    onFavorite: () -> Unit,
    onEdit: () -> Unit,
    onFile: () -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val template = QuoteTemplates.byId(q.templateId)
    val thumbWidth = 96.dp
    val full = 300.dp
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClick = onEdit)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // The card drawn at full size, scaled down to a thumbnail.
        val scale = thumbWidth / full
        val ratio = q.style.aspect.ratio
        Box(
            Modifier
                .size(thumbWidth, full / ratio * scale)
                .clip(RoundedCornerShape(8.dp))
                .background(template.background),
        ) {
            QuoteCard(
                text = q.content,
                template = template,
                style = q.style,
                source = QuoteSource(q.bookTitle, q.author, q.chapterTitle),
                modifier =
                    Modifier
                        .requiredSize(full, full / ratio)
                        .graphicsLayer(scaleX = scale, scaleY = scale, transformOrigin = TransformOrigin(0f, 0f)),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(q.content, maxLines = 4, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            Text(
                listOf(q.bookTitle, q.author).filter { it.isNotBlank() }.joinToString(" · "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (q.collection.isNotBlank()) {
                Text(
                    "Bộ sưu tập: ${q.collection}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            IconButton(onClick = onFavorite) {
                Icon(
                    if (q.favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    if (q.favorite) "Bỏ yêu thích" else "Yêu thích",
                    tint =
                        if (q.favorite) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Thêm") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Sửa trích dẫn") }, onClick = {
                        menu = false
                        onEdit()
                    })
                    DropdownMenuItem(text = { Text("Về vị trí trong sách") }, onClick = {
                        menu = false
                        onOpen()
                    })
                    DropdownMenuItem(text = { Text("Bộ sưu tập…") }, onClick = {
                        menu = false
                        onFile()
                    })
                    DropdownMenuItem(text = { Text("Xoá") }, onClick = {
                        menu = false
                        onDelete()
                    })
                }
            }
        }
    }
}

@Composable
private fun CollectionDialog(
    current: String,
    existing: List<String>,
    onDone: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bộ sưu tập") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    name,
                    { name = it },
                    label = { Text("Tên bộ sưu tập (để trống: không xếp)") },
                    singleLine = true,
                )
                existing.forEach { e ->
                    Text(
                        e,
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                name = e
                            }.padding(vertical = 6.dp),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(name) }) { Text("Lưu") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } },
    )
}
