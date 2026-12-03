package app.sachnoi.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.data.search.BookHits
import app.sachnoi.core.data.search.LibrarySearcher
import app.sachnoi.core.data.search.SearchHit
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LibrarySearchState(
    val running: Boolean = false,
    val done: Int = 0,
    val of: Int = 0,
    val results: List<BookHits> = emptyList(),
    val searched: Boolean = false,
)

@HiltViewModel
class LibrarySearchViewModel
    @Inject
    constructor(
        private val library: LibraryRepository,
        private val searcher: LibrarySearcher,
        savedState: SavedStateHandle,
    ) : ViewModel() {
        /** The words typed in the library's search field, carried over (the route's "query"). */
        val initialQuery: String = savedState["query"] ?: ""

        private val _state = MutableStateFlow(LibrarySearchState())
        val state: StateFlow<LibrarySearchState> = _state.asStateFlow()
        private var job: Job? = null

        fun search(
            query: String,
            matchAccents: Boolean,
        ) {
            job?.cancel()
            if (query.isBlank()) {
                _state.value = LibrarySearchState()
                return
            }
            job =
                viewModelScope.launch {
                    _state.value = LibrarySearchState(running = true)
                    try {
                        val books = library.observeBooks().first()
                        searcher.search(
                            books,
                            query,
                            matchAccents,
                            onProgress = { d, n -> _state.update { it.copy(done = d, of = n) } },
                        ) { found -> _state.update { it.copy(results = it.results + found) } }
                        _state.update { it.copy(running = false, searched = true) }
                    } catch (e: CancellationException) {
                        _state.update { it.copy(running = false, searched = true) }
                        throw e
                    }
                }
        }

        fun stop() {
            job?.cancel()
        }
    }

/**
 * Tìm trong cả thư viện: every sentence of every book that has the words, grouped by book; a tap opens
 * the book at that sentence.
 */
@Composable
fun LibrarySearchScreen(
    onOpen: (bookId: String, chapter: Int, sentence: Int) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LibrarySearchViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf(viewModel.initialQuery) }
    var accents by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (query.isNotBlank()) viewModel.search(query, accents) }
    Column(modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Từ hoặc cụm từ trong nội dung sách") },
            singleLine = true,
            trailingIcon = {
                IconButton(onClick = { viewModel.search(query, accents) }) { Icon(Icons.Filled.Search, "Tìm") }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { viewModel.search(query, accents) }),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = accents,
                onClick = {
                    accents = !accents
                    if (query.isNotBlank()) viewModel.search(query, accents)
                },
                label = { Text("Phân biệt dấu") },
            )
            val total = s.results.sumOf { it.hits.size }
            Text(
                when {
                    s.running -> "Đang tìm trong sách ${s.done}/${s.of}…"
                    s.searched && total == 0 -> "Không thấy “${query.trim()}” trong sách nào."
                    total > 0 -> "$total kết quả trong ${s.results.size} sách"
                    else -> "Tìm kiếm trong nội dung mọi sách; không cần nhớ sách nào."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (s.running) Text("Dừng", Modifier.clickable(onClick = viewModel::stop).padding(8.dp))
        }
        if (s.running) {
            LinearProgressIndicator(progress = {
                s.done.toFloat() / s.of.coerceAtLeast(1)
            }, modifier = Modifier.fillMaxWidth())
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(s.results, key = { it.bookId }) { book ->
                Text(
                    book.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
                )
                book.hits.forEachIndexed { i, hit ->
                    if (i > 0) HorizontalDivider()
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                onOpen(
                                    book.bookId,
                                    hit.chapter,
                                    hit.sentence,
                                )
                            }.padding(vertical = 8.dp),
                    ) {
                        Text(
                            "Chương ${hit.chapter + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(snippet(hit), style = MaterialTheme.typography.bodyMedium, maxLines = 3)
                    }
                }
            }
        }
    }
}

private const val CONTEXT = 70

/** The sentence around the match, the matched text in bold. */
private fun snippet(hit: SearchHit) =
    buildAnnotatedString {
        val from = (hit.start - CONTEXT).coerceAtLeast(0)
        val to = (hit.end + CONTEXT).coerceAtMost(hit.text.length)
        if (from > 0) append("…")
        append(hit.text.substring(from, hit.start))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(hit.text.substring(hit.start, hit.end)) }
        append(hit.text.substring(hit.end, to))
        if (to < hit.text.length) append("…")
    }
