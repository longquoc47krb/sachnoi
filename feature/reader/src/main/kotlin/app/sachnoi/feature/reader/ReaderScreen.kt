package app.sachnoi.feature.reader

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(state.currentSentence, state.chapterIndex) {
        if (state.currentSentence >= 0) listState.animateScrollToItem((state.currentSentence - 2).coerceAtLeast(0))
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(state.bookTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ Thư viện") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = 12.dp)) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = { viewModel.loadChapter(state.chapterIndex - 1) },
                    enabled = state.chapterIndex > 0,
                ) { Text("◀") }
                Text(
                    "${state.chapterIndex + 1}/${state.chapterTitles.size} · " +
                        state.chapterTitles.getOrNull(state.chapterIndex).orEmpty(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { viewModel.loadChapter(state.chapterIndex + 1) },
                    enabled = state.chapterIndex < state.chapterTitles.lastIndex,
                ) { Text("▶") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { viewModel.previous() }) { Text("⏮") }
                Button(onClick = viewModel::togglePlay, enabled = state.sentences.isNotEmpty()) {
                    Text(if (state.isPlaying) "Tạm dừng" else "Đọc")
                }
                OutlinedButton(onClick = { viewModel.next() }) { Text("⏭") }
                TextButton(onClick = viewModel::cycleSpeed) { Text("${"%.1f".format(state.speed)}x") }
                Text(
                    "câu ${state.currentSentence + 1}/${state.sentences.size}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            state.message?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 4.dp))
            }
            HorizontalDivider(Modifier.padding(top = 4.dp))
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                itemsIndexed(state.sentences) { i, sentence ->
                    val colors = MaterialTheme.colorScheme
                    Text(
                        sentence,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .background(if (i == state.currentSentence) colors.primaryContainer else colors.surface)
                                .clickable { viewModel.playFrom(i) }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                    )
                }
            }
        }
    }
}
