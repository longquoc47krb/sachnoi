package app.sachnoi.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sachnoi.audio.cache.AudioCache
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.core.designsystem.SoftCard
import app.sachnoi.core.model.PauseType
import app.sachnoi.core.model.PerformanceMode
import app.sachnoi.core.model.PronunciationCategory
import app.sachnoi.core.model.ReadingRhythm
import app.sachnoi.feature.player.Expressiveness
import app.sachnoi.tts.system.SystemTtsEngine

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    onOpenAi: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PerformanceCard(state, viewModel)
        VoiceCard(state, viewModel)
        ImproveCard(state, viewModel)
        SoftCard(onClick = onOpenAi, padding = 16.dp) {
            Text("Trợ lý AI (OpenRouter)", style = MaterialTheme.typography.titleMedium)
            Text(
                "Khoá API và model miễn phí cho soát chính tả và tự phiên âm từ nước ngoài, chữ viết tắt trong từ điển của sách.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = viewModel::resetVoiceSettings, modifier = Modifier.weight(1f)) { Text("Đặt lại") }
        }
        Text(
            "Thay đổi được lưu ngay; đổi giọng, tốc độ hay cao độ khi đang nghe sẽ đọc lại câu hiện tại với cài đặt mới.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        RhythmSection(state, viewModel)

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        PauseSection(state, viewModel)

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        ProfileSection(state, viewModel)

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

/** "Giọng đọc": engine, language, voice, preview, speed, pitch, loudness. */
@Composable
private fun VoiceCard(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
) {
    val piperVoices = state.voices.filter { it.id.startsWith(PIPER_PREFIX) }
    val androidVoices = state.voices.filterNot { it.id.startsWith(PIPER_PREFIX) }
    val usesPiper = state.prefs.voiceId.startsWith(PIPER_PREFIX)
    val engineVoices =
        if (usesPiper) {
            piperVoices.map { it.id to it.displayName }
        } else {
            listOf(SystemTtsEngine.DEFAULT_VOICE_ID to "Tự chọn giọng tốt nhất") +
                androidVoices.map { it.id to it.displayName }
        }
    val current = state.voices.firstOrNull { it.id == state.prefs.voiceId }
    SoftCard(padding = 16.dp) {
        Text("Giọng đọc", style = MaterialTheme.typography.titleMedium)
        if (state.loadingVoices) LinearProgressIndicator(Modifier.fillMaxWidth())
        DropdownRow(
            "Engine TTS",
            if (usesPiper) "Giọng AI (Piper)" else "Android TTS",
            buildList {
                if (piperVoices.isNotEmpty()) add("piper" to "Giọng AI (Piper) · offline, tự nhiên")
                add("android" to "Android TTS · giọng của máy")
            },
        ) { engine ->
            if (engine ==
                "piper"
            ) {
                piperVoices.firstOrNull()?.let { viewModel.selectVoice(it.id) }
            } else {
                viewModel.selectVoice(SystemTtsEngine.DEFAULT_VOICE_ID)
            }
        }
        DropdownRow<String>("Ngôn ngữ", languageName(current?.language), emptyList()) {}
        DropdownRow(
            "Giọng đọc",
            engineVoices.firstOrNull { it.first == state.prefs.voiceId }?.second ?: "Tự chọn",
            engineVoices,
        ) { viewModel.selectVoice(it) }
        state.message?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Button(
            onClick = viewModel::previewVoice,
            enabled = !state.previewing,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
            Icon(Icons.Filled.PlayArrow, null)
            Text(if (state.previewing) "Đang đọc thử…" else "Nghe thử")
        }
        ValueSlider(
            label = "Tốc độ đọc",
            value = state.prefs.speed,
            range = PlaybackSettingsRepository.MIN_SPEED..PlaybackSettingsRepository.MAX_SPEED,
            onCommit = viewModel::setSpeed,
        )
        ValueSlider(
            label = "Cao độ giọng",
            value = state.prefs.pitch,
            range = PlaybackSettingsRepository.MIN_PITCH..PlaybackSettingsRepository.MAX_PITCH,
            onCommit = viewModel::setPitch,
        )
        ValueSlider(
            label = "Âm lượng",
            value = state.prefs.volume,
            range = PlaybackSettingsRepository.MIN_VOLUME..PlaybackSettingsRepository.MAX_VOLUME,
            onCommit = viewModel::setVolume,
        )
    }
}

private const val PIPER_PREFIX = "piper:"

private fun languageName(tag: String?): String =
    when {
        tag == null || tag.startsWith("vi") -> "Tiếng Việt"
        tag.startsWith("en") -> "Tiếng Anh"
        else -> tag
    }

/** Chế độ hiệu năng: how much RAM, CPU and storage the app may use. */
@Composable
private fun PerformanceCard(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
) {
    SoftCard(padding = 16.dp) {
        Text("Chế độ hiệu năng", style = MaterialTheme.typography.titleMedium)
        state.specs?.let {
            Text(
                "Máy của bạn: ${"%.1f".format(it.ramGb)} GB RAM, ${it.cores} nhân CPU, " +
                    "còn trống ${"%.0f".format(it.freeStorageBytes / (1024.0 * 1024 * 1024))} GB.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        PerformanceMode.entries.forEach { mode ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = state.performanceMode == mode,
                            onClick = { viewModel.setPerformanceMode(mode) },
                        ),
            ) {
                RadioButton(selected = state.performanceMode == mode, onClick = { viewModel.setPerformanceMode(mode) })
                Column {
                    Text(
                        if (mode == PerformanceMode.AUTO) {
                            "Tự động (đang dùng: ${state.performance?.mode?.label ?: "…"})"
                        } else {
                            mode.label
                        },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        mode.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        state.performance?.let {
            Text(
                if (it.mode == PerformanceMode.LITE) {
                    "Chế độ Nhẹ: đọc trước ít câu hơn, biểu cảm tối đa mức 1, không ngắt nghỉ trong câu, " +
                        "không tải trước audio, không tự quét sách và giọng; bộ nhớ đệm audio ${it.audioCacheBytes / MB} MB."
                } else {
                    "Chế độ ${it.mode.label}: đọc trước ${it.prefetch} câu, ${it.threads} luồng CPU, " +
                        "bộ nhớ đệm audio ${it.audioCacheBytes / MB} MB."
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private const val MB = 1024L * 1024

/** "Cải thiện nội dung đọc": what the app does to the text before the voice reads it. */
@Composable
private fun ImproveCard(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
) {
    SoftCard(padding = 16.dp) {
        Text("Cải thiện nội dung đọc", style = MaterialTheme.typography.titleMedium)
        SwitchRow(
            "Chuẩn hoá số, ngày tháng, ký hiệu",
            "“27/11/2026” → “ngày hai mươi bảy tháng mười một…”, “25 m2”, “TP.”, “GS.”…",
            state.prefs.normalizeText,
            viewModel::setNormalizeText,
        )
        SwitchRow(
            "Xử lý dấu câu, khoảng nghỉ trong câu",
            "Nghỉ ở dấu , ; : … đúng như mục Khoảng nghỉ (câu được đọc theo từng vế). Tắt: giọng tự ngắt, tự nhiên hơn với Piper.",
            state.prefs.pauses.innerPauses,
            viewModel::setInnerPauses,
        )
        SwitchRow(
            "Không đọc lại tiêu đề lặp",
            "Bỏ qua tiêu đề đã đọc trong chương (tiêu đề in lại ở mỗi trang, tên sách lặp lại).",
            state.prefs.skipRepeatedHeadings,
            viewModel::setSkipRepeatedHeadings,
        )
        Text(
            "Luôn bật: chia câu và đoạn thông minh (không ngắt giữa câu, câu quá dài ngắt ở dấu câu), từ điển phát âm riêng (bên dưới).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    detail: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** A label with its value; tapping opens [options] (none: shown for information only). */
@Composable
private fun <T> DropdownRow(
    label: String,
    value: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .clickable(enabled = options.isNotEmpty()) { open = true }
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1.4f, fill = false),
            )
            if (options.isNotEmpty()) Icon(Icons.Filled.KeyboardArrowDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (key, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = {
                    onSelect(key)
                    open = false
                })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RhythmSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
) {
    Text("Nhịp đọc", style = MaterialTheme.typography.titleMedium)
    Text(
        "Chọn nhanh tốc độ, cao độ, âm lượng, khoảng nghỉ và mức biểu cảm. Sau đó vẫn chỉnh từng mục được. " +
            "Mỗi cuốn sách có thể có tốc độ riêng (màn đọc › ⋮).",
        style = MaterialTheme.typography.bodySmall,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ReadingRhythm.entries.forEach { r ->
            FilterChip(
                selected = r.matches(state.prefs),
                onClick = { viewModel.applyRhythm(r) },
                label = { Text(r.label) },
            )
        }
    }
    if (ReadingRhythm.entries.none { it.matches(state.prefs) }) {
        Text("Đang dùng cài đặt tuỳ chỉnh.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun PauseSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val pauses = state.prefs.pauses
    Text("Khoảng nghỉ", style = MaterialTheme.typography.titleMedium)
    Text(
        "Thời gian nghỉ sau từng loại dấu câu, khi sang đoạn và sang chương " +
            "(ở tốc độ 1x; đọc nhanh thì nghỉ ngắn lại). Mỗi mục có giới hạn để không nghỉ quá lâu.",
        style = MaterialTheme.typography.bodySmall,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { open = !open }) { Text(if (open) "Ẩn chi tiết" else "Chỉnh từng loại") }
        OutlinedButton(onClick = viewModel::previewPauses, enabled = !state.previewing) { Text("Nghe thử") }
        if (!pauses.isDefault) TextButton(onClick = viewModel::resetPauses) { Text("Mặc định") }
    }
    if (!open) return
    PauseType.entries.forEach { type ->
        PauseSlider(type, pauses[type]) { viewModel.setPause(type, it) }
    }
}

/** One pause in ms, saved on release; 20 ms steps. */
@Composable
private fun PauseSlider(
    type: PauseType,
    value: Int,
    onCommit: (Int) -> Unit,
) {
    var dragging by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column {
        Text("${type.label}: ${dragging.toInt()} ms" + if (dragging.toInt() == type.defaultMs) " (mặc định)" else "")
        @Suppress("DEPRECATION")
        Slider(
            value = dragging,
            onValueChange = { dragging = ((it / PAUSE_STEP_MS).toInt() * PAUSE_STEP_MS).toFloat() },
            onValueChangeFinished = { onCommit(dragging.toInt()) },
            valueRange = 0f..type.maxMs.toFloat(),
        )
    }
}

private const val PAUSE_STEP_MS = 20

@Composable
private fun ProfileSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
) {
    var name by rememberSaveable { mutableStateOf("") }
    Text("Cấu hình giọng đã lưu", style = MaterialTheme.typography.titleMedium)
    Text(
        "Lưu giọng, tốc độ, cao độ, âm lượng, khoảng nghỉ, biểu cảm và cách đọc tiếng Anh hiện tại " +
            "thành một cấu hình để đổi nhanh (vd: “Truyện kiếm hiệp”, “Sách khoa học”).",
        style = MaterialTheme.typography.bodySmall,
    )
    if (state.profiles.isEmpty()) Text("Chưa lưu cấu hình nào.", style = MaterialTheme.typography.bodySmall)
    state.profiles.forEach { profile ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(profile.name, style = MaterialTheme.typography.bodyLarge)
                val voice = viewModel.voiceName(profile.voiceId).ifEmpty { "giọng đã gỡ" }
                Text(
                    "$voice · ${"%.1f".format(
                        profile.speed,
                    )}x · cao độ ${"%.1f".format(profile.pitch)} · âm lượng ${"%.1f".format(profile.volume)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { viewModel.applyProfile(profile) }) { Text("Dùng") }
            TextButton(onClick = { viewModel.deleteProfile(profile.name) }) { Text("Xoá") }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Tên cấu hình") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        Button(
            onClick = {
                viewModel.saveProfile(name)
                name = ""
            },
            enabled = name.isNotBlank(),
        ) { Text("Lưu") }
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
        val current = state.prefs.vietnamizeEnglish to (state.prefs.vietnamizeEnglish && state.prefs.englishPhonemes)
        listOf(
            (true to true) to "Giữ giọng Piper, đọc âm tiếng Anh (“məˈʃiːn ˈlɜːnɪŋ”)",
            (true to false) to "Giữ giọng Piper, đọc kiểu Việt hoá (“mơ sin lơ ninh”)",
            (false to false) to "Đổi sang giọng tiếng Anh của Android",
        ).forEach { (value, label) ->
            val (vietnamize, phonemes) = value
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = current == value,
                            onClick = { viewModel.setEnglishReading(vietnamize, phonemes) },
                        ),
            ) {
                RadioButton(
                    selected = current == value,
                    onClick = { viewModel.setEnglishReading(vietnamize, phonemes) },
                )
                Text(label)
            }
        }
        Text(
            "Đọc âm tiếng Anh: giọng Việt nói từ tiếng Anh bằng âm tiếng Anh (theo từ điển CMUdict). Nghe tự nhiên " +
                "hay không tuỳ giọng: giọng train từ giọng tiếng Anh nói tốt hơn.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
    var category by rememberSaveable { mutableStateOf(PronunciationCategory.CHARACTER) }
    var filter by rememberSaveable { mutableStateOf<PronunciationCategory?>(null) }
    Text("Từ điển phát âm", style = MaterialTheme.typography.titleMedium)
    Text(
        "Dạy app đọc tên nhân vật, địa danh, thuật ngữ hay sửa từ đọc sai. Dùng chung cho mọi sách; " +
            "chỉ thay nguyên từ (“An” không đổi chữ “An” trong “Anh”), chữ trong sách giữ nguyên.",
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
    CategoryChips(selected = category, onSelect = { category = it ?: PronunciationCategory.OTHER }, withAll = false)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = {
                viewModel.addPronunciation(term, spoken, category)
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
    } else {
        CategoryChips(selected = filter, onSelect = { filter = it }, withAll = true)
    }
    state.pronunciations.filter { filter == null || it.category == filter }.forEach { entry ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(entry.term, style = MaterialTheme.typography.bodyLarge)
                Text(
                    "→ ${entry.spoken} · ${entry.category.label}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { viewModel.speak(entry.term) }, enabled = !state.previewing) { Text("Nghe") }
            TextButton(onClick = { viewModel.deletePronunciation(entry.id) }) { Text("Xoá") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryChips(
    selected: PronunciationCategory?,
    onSelect: (PronunciationCategory?) -> Unit,
    withAll: Boolean,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (withAll) FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text("Tất cả") })
        PronunciationCategory.entries.forEach { c ->
            FilterChip(selected = selected == c, onClick = { onSelect(c) }, label = { Text(c.label) })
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
