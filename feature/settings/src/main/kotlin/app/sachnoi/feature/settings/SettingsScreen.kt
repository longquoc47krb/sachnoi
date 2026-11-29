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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sachnoi.audio.cache.AudioCache
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.feature.player.Expressiveness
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

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        ExpressiveSection(state, viewModel)

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        EnglishSection(state, viewModel)

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        PronunciationSection(state, viewModel)

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        CacheSection(state, viewModel)
    }
}

@Composable
private fun CacheSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
) {
    Text("Bộ nhớ đệm audio", style = MaterialTheme.typography.titleMedium)
    if (!state.cacheSupported) {
        Text("Máy cần Android 10 trở lên để lưu audio đã đọc.", style = MaterialTheme.typography.bodySmall)
        return
    }
    Text(
        "Câu đã nghe hoặc đã chuẩn bị trước được lưu lại, nghe lại không phải tổng hợp. " +
            "Khi đầy, câu lâu không nghe nhất bị xoá trước.",
        style = MaterialTheme.typography.bodySmall,
    )
    val usage = state.cache
    if (usage != null) {
        LinearProgressIndicator(
            progress = { (usage.usedBytes.toFloat() / usage.limitBytes).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Đã dùng ${mb(usage.usedBytes)} / ${mb(usage.limitBytes)} · ${usage.sentences} câu")
        Text("Giới hạn:")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AudioCache.LIMIT_CHOICES.forEach { limit ->
                FilterChip(
                    selected = usage.limitBytes == limit,
                    onClick = { viewModel.setCacheLimit(limit) },
                    label = { Text(if (limit >= GB) "${limit / GB} GB" else "${limit / AudioCache.MB} MB") },
                )
            }
        }
    }
    OutlinedButton(onClick = viewModel::clearCache, enabled = (usage?.sentences ?: 0) > 0) { Text("Xoá bộ nhớ đệm") }
}

private const val GB = 1024 * AudioCache.MB

private fun mb(bytes: Long) = "%.0f MB".format(bytes / AudioCache.MB.toDouble())

@Composable
private fun ExpressiveSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
) {
    Text("Biểu cảm khi đọc", style = MaterialTheme.typography.titleMedium)
    Text(
        "Đọc theo ngữ cảnh: lời thoại, câu hỏi, câu cảm thán, chỗ ngập ngừng và cảm xúc trong câu " +
            "(“quát”, “thì thầm”, “khóc”, “reo lên”…) được đọc khác giọng kể. " +
            "Mức Vừa và Mạnh còn làm giọng Piper bớt đều đều.",
        style = MaterialTheme.typography.bodySmall,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Expressiveness.LABELS.forEachIndexed { level, label ->
            FilterChip(
                selected = state.prefs.expressiveness == level,
                onClick = { viewModel.setExpressiveness(level) },
                label = { Text(label) },
            )
        }
    }
    OutlinedButton(onClick = viewModel::previewExpressive, enabled = !state.previewing) {
        Text(if (state.previewing) "Đang đọc thử…" else "Nghe thử biểu cảm")
    }
}

@Composable
private fun EnglishSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text("Đoạn tiếng Anh", style = MaterialTheme.typography.titleMedium)
            Text(
                "Tự nhận từ và câu tiếng Anh trong sách (tên riêng, thuật ngữ, đoạn trích) để đọc cho đúng.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(checked = state.prefs.autoLanguage, onCheckedChange = viewModel::setAutoLanguage)
    }
    if (!state.prefs.autoLanguage) return
    val piper = state.prefs.voiceId.startsWith("piper:")
    if (piper) {
        Text("Với giọng Piper, từ và đoạn tiếng Anh:", style = MaterialTheme.typography.bodyMedium)
        listOf(
            true to "Giữ giọng Piper, đọc kiểu Việt hoá (“mơ sin lơ ninh”)",
            false to "Đổi sang giọng tiếng Anh của Android",
        ).forEach { (value, label) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = state.prefs.vietnamizeEnglish == value,
                            onClick = { viewModel.setVietnamizeEnglish(value) },
                        ),
            ) {
                RadioButton(
                    selected = state.prefs.vietnamizeEnglish == value,
                    onClick = { viewModel.setVietnamizeEnglish(value) },
                )
                Text(label)
            }
        }
        OutlinedButton(
            onClick = viewModel::previewMixed,
            enabled = !state.previewing,
        ) { Text("Nghe thử câu có tiếng Anh") }
        if (state.prefs.vietnamizeEnglish) return
    }
    val options =
        listOf(SystemTtsEngine.ENGLISH_DEFAULT to "Tự chọn giọng tiếng Anh") +
            state.englishVoices.map { it.id to it.displayName }
    if (state.englishVoices.isEmpty() && !state.loadingVoices) {
        Text(
            "Máy chưa có giọng tiếng Anh offline: cài trong Cài đặt › Chuyển văn bản sang lời nói.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
    options.take(MAX_ENGLISH_OPTIONS).forEach { (id, label) ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .selectable(
                        selected = state.prefs.englishVoiceId == id,
                        onClick = { viewModel.selectEnglishVoice(id) },
                    ),
        ) {
            RadioButton(selected = state.prefs.englishVoiceId == id, onClick = { viewModel.selectEnglishVoice(id) })
            Text(label)
        }
    }
    OutlinedButton(
        onClick = viewModel::previewEnglish,
        enabled = !state.previewing,
    ) { Text("Nghe thử giọng tiếng Anh") }
}

private const val MAX_ENGLISH_OPTIONS = 12

@Composable
private fun PronunciationSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
) {
    var term by rememberSaveable { mutableStateOf("") }
    var spoken by rememberSaveable { mutableStateOf("") }
    Text("Từ điển phát âm", style = MaterialTheme.typography.titleMedium)
    Text(
        "Dạy app đọc tên riêng, từ mượn hay viết tắt theo ý bạn. Chỉ đổi cách đọc, chữ trong sách giữ nguyên.",
        style = MaterialTheme.typography.bodySmall,
    )
    OutlinedTextField(
        value = term,
        onValueChange = { term = it },
        label = { Text("Chữ trong sách (vd: COVID)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = spoken,
        onValueChange = { spoken = it },
        label = { Text("Đọc là (vd: cô vít)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = {
                viewModel.addPronunciation(term, spoken)
                term = ""
                spoken = ""
            },
            enabled = term.isNotBlank() && spoken.isNotBlank(),
        ) { Text("Thêm") }
        OutlinedButton(
            onClick = { viewModel.speak(if (spoken.isNotBlank()) spoken else term) },
            enabled = (term.isNotBlank() || spoken.isNotBlank()) && !state.previewing,
        ) { Text("Nghe thử") }
    }
    if (state.pronunciations.isEmpty()) {
        Text("Chưa có từ nào.", style = MaterialTheme.typography.bodySmall)
    }
    state.pronunciations.forEach { entry ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(entry.term, style = MaterialTheme.typography.bodyLarge)
                Text(
                    "→ ${entry.spoken}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { viewModel.speak(entry.term) }, enabled = !state.previewing) { Text("Nghe") }
            TextButton(onClick = { viewModel.deletePronunciation(entry.id) }) { Text("Xoá") }
        }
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
