package app.sachnoi.feature.reader.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.sachnoi.core.data.search.SearchHit
import app.sachnoi.feature.reader.BookSearchState

/**
 * Tìm trong sách: type a word or phrase, see every sentence that has it (chapter and a line of
 * context), tap one to jump there and listen from it.
 */
@Composable
fun BookSearchSheet(
    state: BookSearchState,
    chapterTitles: List<String>,
    onSearch: (query: String, matchAccents: Boolean) -> Unit,
    onStop: () -> Unit,
    onOpen: (SearchHit) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf(state.query) }
    var accents by rememberSaveable { mutableStateOf(state.matchAccents) }
    val focus = remember { FocusRequester() }
    Column(
        Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Tìm trong sách", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Từ hoặc cụm từ") },
            singleLine = true,
            trailingIcon = {
                IconButton(onClick = { onSearch(query, accents) }) { Icon(Icons.Filled.Search, "Tìm") }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch(query, accents) }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = accents,
                onClick = {
                    accents = !accents
                    if (query.isNotBlank()) onSearch(query, accents)
                },
                label = { Text("Phân biệt dấu") },
            )
            Text(
                when {
                    state.running -> "Đang tìm… ${(state.progress * 100).toInt()}%"
                    state.searched && state.hits.isEmpty() -> "Không thấy “${state.query.trim()}”."
                    state.hits.isNotEmpty() ->
                        "${state.hits.size}${if (state.capped) "+" else ""} kết quả"
                    else -> "Bỏ dấu cũng tìm được: “tim kiem” thấy “tìm kiếm”."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (state.running) Text("Dừng", modifier = Modifier.clickable(onClick = onStop).padding(8.dp))
        }
        if (state.running) LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
        LazyColumn(Modifier.heightIn(max = 460.dp)) {
            itemsIndexed(state.hits, key = { _, h -> "${h.chapter}/${h.sentence}" }) { i, hit ->
                if (i > 0) HorizontalDivider()
                Column(Modifier.fillMaxWidth().clickable { onOpen(hit) }.padding(vertical = 10.dp)) {
                    Text(
                        "Chương ${hit.chapter + 1}" + chapterTitles.getOrNull(hit.chapter)?.let { " · $it" }.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(snippet(hit), style = MaterialTheme.typography.bodyMedium, maxLines = 3)
                }
            }
        }
    }
}

private const val CONTEXT = 70

/** The sentence around the match, with the matched text in bold. */
private fun snippet(hit: SearchHit) =
    buildAnnotatedString {
        val from = (hit.start - CONTEXT).coerceAtLeast(0)
        val to = (hit.end + CONTEXT).coerceAtMost(hit.text.length)
        if (from > 0) append("…")
        append(hit.text.substring(from, hit.start))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = androidx.compose.ui.graphics.Color.Unspecified)) {
            append(hit.text.substring(hit.start, hit.end))
        }
        append(hit.text.substring(hit.end, to))
        if (to < hit.text.length) append("…")
    }
