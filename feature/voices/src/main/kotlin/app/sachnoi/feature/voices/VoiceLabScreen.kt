package app.sachnoi.feature.voices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun VoiceLabScreen(
    modifier: Modifier = Modifier,
    viewModel: VoiceLabViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = state.text,
            onValueChange = viewModel::setText,
            label = { Text("Văn bản") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
        )

        Text("Engine / giọng", style = MaterialTheme.typography.titleSmall)
        state.options.forEachIndexed { i, option ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.fillMaxWidth().selectable(
                        selected = i == state.selected,
                        onClick = { viewModel.select(i) },
                    ),
            ) {
                RadioButton(selected = i == state.selected, onClick = { viewModel.select(i) })
                Text(option.label, style = MaterialTheme.typography.bodyMedium)
            }
        }
        RefreshVoicesButton(onRefresh = viewModel::refreshVoices)

        if (state.options.getOrNull(state.selected)?.piperVoiceId != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Số luồng:")
                listOf(1, 2, 4).forEach { n ->
                    FilterChip(
                        selected = state.threads == n,
                        onClick = { viewModel.setThreads(n) },
                        label = { Text("$n") },
                    )
                }
            }
        }
        Text("Tốc độ: ${"%.1f".format(state.speed)}x")
        Slider(value = state.speed, onValueChange = viewModel::setSpeed, valueRange = 0.5f..2f, steps = 14)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = viewModel::play, enabled = !state.running) { Text("Phát") }
            OutlinedButton(onClick = viewModel::stop, enabled = state.running) { Text("Dừng") }
        }

        val metrics =
            buildString {
                appendLine("Nạp engine/model : ${state.loadMs?.let { "$it ms" } ?: "—"}")
                appendLine("Bấm → có tiếng   : ${state.firstAudioMs?.let { "$it ms" } ?: "—"}")
                appendLine(
                    "RTF (tổng hợp)   : ${state.rtf?.let { "%.3f".format(it) } ?: "— (Android TTS không đo được)"}",
                )
                appendLine("RAM process      : ${state.rssMb?.let { "$it MB" } ?: "—"}")
                append("Câu              : ${state.sentenceIndex + 1}/${state.sentenceCount}")
            }
        Text(metrics, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        if (state.status.isNotEmpty()) Text(state.status, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun RefreshVoicesButton(onRefresh: () -> Unit) {
    OutlinedButton(onClick = onRefresh) { Text("Tải lại danh sách giọng") }
}
