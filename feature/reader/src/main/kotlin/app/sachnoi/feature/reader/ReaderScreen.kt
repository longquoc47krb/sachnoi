package app.sachnoi.feature.reader

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import java.io.File

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun ReaderScreen(
    modifier: Modifier = Modifier,
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val openDocument =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(viewModel::openUri)
        }
    val notificationPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Column(modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            Button(onClick = { openDocument.launch(arrayOf("application/epub+zip", "application/pdf")) }) {
                Text("Mở sách…")
            }
            OutlinedButton(onClick = viewModel::scanTestFiles, enabled = state.testFiles.isNotEmpty()) {
                Text("Quét bộ test (${state.testFiles.size})")
            }
        }
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.message?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }

        if (state.bookTitle == null) {
            FilePicker(state, viewModel.testDir, viewModel::openFile, Modifier.weight(1f))
        } else {
            BookView(state, viewModel, Modifier.weight(1f))
        }
    }
}

@Composable
private fun FilePicker(
    state: ReaderUiState,
    testDir: File?,
    onOpen: (File) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.verticalScroll(rememberScrollState())) {
        state.report?.let { report ->
            Text(
                report,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
            )
            HorizontalDivider()
        }
        if (state.testFiles.isEmpty()) {
            Text(
                "Chưa có file test. Đẩy sách vào:\n${testDir?.absolutePath}",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        state.testFiles.forEach { file ->
            Text(
                file.relativeTo(testDir ?: file.parentFile!!).path,
                modifier = Modifier.fillMaxWidth().clickable { onOpen(file) }.padding(vertical = 10.dp),
            )
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun BookView(
    state: ReaderUiState,
    viewModel: ReaderViewModel,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(state.currentSentence) {
        if (state.currentSentence >= 0) listState.animateScrollToItem((state.currentSentence - 2).coerceAtLeast(0))
    }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                state.bookTitle.orEmpty(),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = viewModel::closeBook) { Text("Đổi sách") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = { viewModel.loadChapter(state.chapterIndex - 1) },
                enabled = state.chapterIndex > 0,
            ) { Text("◀") }
            Text(
                "${state.chapterIndex + 1}/${state.chapterTitles.size} · ${state.chapterTitles.getOrNull(
                    state.chapterIndex,
                ).orEmpty()}",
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
            Text(
                "câu ${state.currentSentence + 1}/${state.sentences.size}",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        HorizontalDivider(Modifier.padding(top = 4.dp))
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(state.sentences) { i, sentence ->
                val current = i == state.currentSentence
                val colors = MaterialTheme.colorScheme
                Text(
                    sentence,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(
                                if (current) colors.primaryContainer else colors.surface,
                            ).clickable { viewModel.playFrom(i) }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                )
            }
        }
    }
}
