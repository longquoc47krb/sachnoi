package app.sachnoi.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.tts.system.SystemTtsEngine

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Giọng đọc", style = MaterialTheme.typography.titleMedium)
        if (state.loadingVoices) LinearProgressIndicator(Modifier.fillMaxWidth())
        val options =
            listOf(SystemTtsEngine.DEFAULT_VOICE_ID to "Android TTS · tự chọn giọng") +
                state.voices.map { it.id to it.displayName }
        options.forEach { (id, label) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .selectable(selected = state.prefs.voiceId == id, onClick = { viewModel.selectVoice(id) }),
            ) {
                RadioButton(selected = state.prefs.voiceId == id, onClick = { viewModel.selectVoice(id) })
                Text(label)
            }
        }
        state.message?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        ValueSlider(
            label = "Tốc độ",
            value = state.prefs.speed,
            range = PlaybackSettingsRepository.MIN_SPEED..PlaybackSettingsRepository.MAX_SPEED,
            onCommit = viewModel::setSpeed,
        )
        ValueSlider(
            label = "Cao độ",
            value = state.prefs.pitch,
            range = PlaybackSettingsRepository.MIN_PITCH..PlaybackSettingsRepository.MAX_PITCH,
            onCommit = viewModel::setPitch,
        )
        Button(onClick = viewModel::previewVoice, enabled = !state.previewing) {
            Text(if (state.previewing) "Đang đọc thử…" else "Nghe thử")
        }
        Text(
            "Đổi giọng, tốc độ hay cao độ khi đang nghe sẽ đọc lại câu hiện tại với cài đặt mới.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Slider that saves on release (DataStore writes per drag frame would restart playback constantly). */
@Composable
private fun ValueSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onCommit: (Float) -> Unit,
) {
    var dragging by remember(value) { mutableFloatStateOf(value) }
    Column {
        Text("$label: ${"%.1f".format(dragging)}x")
        @Suppress("DEPRECATION")
        Slider(
            value = dragging,
            onValueChange = { dragging = (it * STEPS_PER_UNIT).toInt() / STEPS_PER_UNIT },
            onValueChangeFinished = { onCommit(dragging) },
            valueRange = range,
        )
    }
}

private const val STEPS_PER_UNIT = 10f
