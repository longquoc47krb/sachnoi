package app.sachnoi.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.data.UiSettings
import app.sachnoi.core.designsystem.BookCover
import app.sachnoi.core.designsystem.ProgressLine
import app.sachnoi.core.designsystem.SachNoiColors
import app.sachnoi.core.designsystem.SectionHeader
import app.sachnoi.core.designsystem.SoftCard
import app.sachnoi.core.model.BookFormat
import app.sachnoi.core.model.LibraryBook
import app.sachnoi.core.model.ReadingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class HomeUiState(
    val loading: Boolean = true,
    val name: String = "",
    /** The book to continue: the one opened last that is not finished. */
    val current: LibraryBook? = null,
    val all: List<LibraryBook> = emptyList(),
) {
    val favorites: Int get() = all.count { it.favorite }
    val finished: Int get() = all.count { it.status == ReadingStatus.FINISHED }
    val reading: List<LibraryBook> get() =
        all.filter { it.status == ReadingStatus.READING }.sortedByDescending {
            it.lastOpenedAtMillis
                ?: 0
        }
    val recent: List<LibraryBook> get() = all.sortedByDescending { it.addedAtMillis }
    val unread: List<LibraryBook> get() =
        all
            .filter {
                it.status == ReadingStatus.UNREAD
            }.sortedByDescending { it.addedAtMillis }

    /** Authors with more than one book, most books first. */
    val authors: List<Pair<String, List<LibraryBook>>>
        get() =
            all
                .flatMap { b -> b.authors.map { it to b } }
                .groupBy({ it.first }, { it.second })
                .filter { it.value.size > 1 }
                .toList()
                .sortedByDescending { it.second.size }
}

@HiltViewModel
class HomeViewModel
    @Inject
    constructor(
        repository: LibraryRepository,
        ui: UiSettings,
    ) : ViewModel() {
        val state: StateFlow<HomeUiState> =
            combine(repository.observeBooks(), ui.name) { books, name ->
                HomeUiState(
                    loading = false,
                    name = name,
                    current =
                        books
                            .filter { it.lastOpenedAtMillis != null && it.status != ReadingStatus.FINISHED }
                            .maxByOrNull { it.lastOpenedAtMillis ?: 0L },
                    all = books,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())
    }

/** Trang chủ: continue listening, the reader's shelves, suggestions from their own library. */
@Composable
fun HomeScreen(
    onResume: (bookId: String) -> Unit,
    onOpenBook: (bookId: String) -> Unit,
    onOpenShelf: (Shelf) -> Unit,
    onSearch: () -> Unit,
    onDiscover: () -> Unit,
    onProfile: () -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    LazyColumn(
        modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item { Header(s.name, onSearch, onProfile) }
        if (s.loading) return@LazyColumn
        if (s.all.isEmpty()) {
            item { Welcome(onImport) }
            return@LazyColumn
        }
        s.current?.let { book -> item { ContinueCard(book, onResume, onOpenBook) } }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader("Thư viện của tôi", action = "Xem tất cả") { onOpenShelf(Shelf.ALL) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ShelfTile(
                        Icons.AutoMirrored.Filled.LibraryBooks,
                        SachNoiColors.Accent,
                        "Tất cả",
                        s.all.size,
                        Modifier.weight(1f),
                    ) {
                        onOpenShelf(Shelf.ALL)
                    }
                    ShelfTile(Icons.Filled.Favorite, Color(0xFFE5484D), "Yêu thích", s.favorites, Modifier.weight(1f)) {
                        onOpenShelf(Shelf.FAVORITE)
                    }
                    ShelfTile(Icons.Filled.CheckCircle, SachNoiColors.Done, "Đã đọc", s.finished, Modifier.weight(1f)) {
                        onOpenShelf(Shelf.FINISHED)
                    }
                }
            }
        }
        val suggestions = (s.unread + s.recent).distinctBy { it.id }.take(SUGGESTIONS)
        if (suggestions.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader("Khám phá", action = "Xem tất cả", onAction = onDiscover)
                    BookRow(suggestions, onOpenBook)
                }
            }
        }
    }
}

private const val SUGGESTIONS = 10

@Composable
private fun Header(
    name: String,
    onSearch: () -> Unit,
    onProfile: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Filled.MenuBook, null, tint = SachNoiColors.Accent, modifier = Modifier.size(36.dp))
        Column(Modifier.padding(start = 8.dp).weight(1f)) {
            Text("Sách Nói", style = MaterialTheme.typography.titleLarge)
            Text(
                "by LongQ",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, "Tìm sách") }
        Avatar(name, Modifier.clickable(onClick = onProfile))
    }
}

/** The reader's initial in a warm circle (no accounts: the app is personal). */
@Composable
fun Avatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Int = 38,
) {
    Box(
        modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name
                .trim()
                .split(' ')
                .lastOrNull()
                ?.firstOrNull()
                ?.uppercase() ?: "☺",
            style = if (size > 50) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@Composable
private fun ContinueCard(
    book: LibraryBook,
    onResume: (String) -> Unit,
    onOpenBook: (String) -> Unit,
) {
    SoftCard(onClick = { onOpenBook(book.id) }, padding = 16.dp) {
        Text("Tiếp tục nghe", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            BookCover(
                book.coverPath,
                book.title,
                Modifier.width(72.dp).aspectRatio(2f / 3f),
                author = book.authors.firstOrNull(),
                corner = 6.dp,
                maxPx = 300,
            )
            Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    book.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                book.position?.let {
                    Text(
                        "Chương ${it.chapterIndex + 1}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProgressLine(book.progress ?: 0f, Modifier.weight(1f))
                    Text(
                        percent(book.progress ?: 0f),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                Button(
                    onClick = { onResume(book.id) },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    modifier = Modifier.align(Alignment.End).padding(top = 4.dp),
                ) { Text("Tiếp tục") }
            }
        }
    }
}

@Composable
private fun ShelfTile(
    icon: ImageVector,
    tint: Color,
    label: String,
    count: Int,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    SoftCard(modifier, onClick = onClick, padding = 12.dp) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(28.dp).align(Alignment.CenterHorizontally))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Text(
            "($count)",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

@Composable
private fun BookRow(
    books: List<LibraryBook>,
    onOpenBook: (String) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(books, key = { it.id }) { book ->
            BookTile(book, { onOpenBook(book.id) }, Modifier.width(100.dp))
        }
    }
}

@Composable
private fun Welcome(onImport: () -> Unit) {
    SoftCard(padding = 20.dp) {
        Text("Chào mừng đến với Sách Nói", style = MaterialTheme.typography.titleLarge)
        Text(
            "Thêm sách của bạn (EPUB, PDF, MOBI, DOCX, TXT, HTML) để đọc và nghe ngay trên máy, không cần mạng.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onImport, modifier = Modifier.padding(top = 8.dp)) { Text("Thêm sách") }
    }
}

/** Khám phá: suggestions from the reader's own library (the app has no online store). */
@Composable
fun DiscoverScreen(
    onOpenBook: (bookId: String) -> Unit,
    onOpenFormat: (BookFormat) -> Unit,
    onOpenInsights: (bookId: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    LazyColumn(
        modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        item {
            Column {
                Text("Khám phá", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Gợi ý từ thư viện của bạn",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!s.loading && s.all.isEmpty()) {
            item { Text("Thêm sách vào thư viện để có gợi ý.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (s.all.isNotEmpty()) {
            item(key = "insights") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader("Phân tích sách bằng AI")
                    Text(
                        "Chọn một cuốn để AI tóm tắt, phân tích và nêu cảm nghĩ theo từng chương.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // Books being read first, then the newest.
                    val books =
                        s.all.sortedWith(
                            compareByDescending<LibraryBook> {
                                it.lastOpenedAtMillis ?: 0L
                            }.thenByDescending { it.addedAtMillis },
                        )
                    BookRow(books, onOpenInsights)
                }
            }
        }
        shelf("Đang đọc dở", s.reading, onOpenBook)
        shelf("Mới thêm", s.recent.take(RECENT), onOpenBook)
        shelf("Chưa đọc", s.unread, onOpenBook)
        s.authors.take(AUTHORS).forEach { (author, books) -> shelf("Của $author", books, onOpenBook) }
        val formats = s.all.groupBy { it.format }
        if (formats.size > 1) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader("Theo định dạng")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        formats.forEach { (format, books) ->
                            FilterChip(
                                selected = false,
                                onClick = { onOpenFormat(format) },
                                label = { Text("${format.name} (${books.size})") },
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val RECENT = 12
private const val AUTHORS = 4

private fun androidx.compose.foundation.lazy.LazyListScope.shelf(
    title: String,
    books: List<LibraryBook>,
    onOpenBook: (String) -> Unit,
) {
    if (books.isEmpty()) return
    item(key = title) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeader(title)
            BookRow(books, onOpenBook)
        }
    }
}
