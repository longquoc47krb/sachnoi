package app.sachnoi.feature.voices

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.core.data.voices.DeviceProfile
import app.sachnoi.core.data.voices.VoiceState
import app.sachnoi.core.data.voices.VoiceStatus

/** Voice manager: download / cancel / delete neural voices, preview, choose the reading voice. */
@Composable
fun VoicesScreen(
    onOpenLab: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: VoicesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val pickZip =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(viewModel::importVoice)
        }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        state.device?.let {
            Text("Máy của bạn: ${it.ramGb} GB RAM, ${it.cores} nhân CPU", style = MaterialTheme.typography.bodySmall)
        }
        state.voices.forEach { status ->
            NeuralVoiceCard(status, state, viewModel)
        }
        SystemVoiceCard(state, viewModel)
        UserVoices(state, viewModel, onImport = {
            pickZip.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        })
        state.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        TextButton(onClick = onOpenLab) { Text("Công cụ đo hiệu năng giọng (thử nghiệm)") }
    }

    state.pendingDelete?.let { voice ->
        AlertDialog(
            onDismissRequest = viewModel::dismissDelete,
            title = { Text("Xoá ${voice.displayName}?") },
            text = { Text("Giải phóng ${mb(voice.totalBytes)}. Muốn dùng lại thì phải tải lại.") },
            confirmButton = { TextButton(onClick = viewModel::confirmDelete) { Text("Xoá") } },
            dismissButton = { TextButton(onClick = viewModel::dismissDelete) { Text("Huỷ") } },
        )
    }
}

@Composable
private fun NeuralVoiceCard(
    status: VoiceStatus,
    state: VoicesUiState,
    viewModel: VoicesViewModel,
) {
    val voice = status.voice
    val inUse = state.currentVoiceId == voice.voiceId
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        border =
            if (inUse) {
                BorderStroke(
                    2.dp,
                    MaterialTheme.colorScheme.primary,
                )
            } else {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(voice.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(voice.description, style = MaterialTheme.typography.bodyMedium)
            Text("Dung lượng: ${mb(voice.totalBytes)} · ${voice.license}", style = MaterialTheme.typography.bodySmall)
            Requirement(voice.minRamGb, voice.recommendedCores, state.device)
            when (status.state) {
                VoiceState.DOWNLOADING, VoiceState.WAITING -> {
                    LinearProgressIndicator(progress = { status.progress }, modifier = Modifier.fillMaxWidth())
                    Text(
                        if (status.state == VoiceState.WAITING) {
                            "Đang chờ mạng… (${(status.progress * 100).toInt()}%)"
                        } else {
                            "Đang tải ${(status.progress * 100).toInt()}% · ${mb(
                                (status.progress * voice.totalBytes).toLong(),
                            )}/${mb(voice.totalBytes)}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                VoiceState.FAILED ->
                    Text(
                        "Tải không thành công: ${status.error ?: "lỗi mạng"}",
                        color = MaterialTheme.colorScheme.error,
                    )
                else -> Unit
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (status.state) {
                    VoiceState.INSTALLED -> {
                        if (inUse) {
                            Text(
                                "✓ Đang dùng",
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(vertical = 10.dp),
                            )
                        } else {
                            Button(onClick = { viewModel.use(voice.voiceId) }) { Text("Dùng giọng này") }
                        }
                        OutlinedButton(
                            onClick = { viewModel.preview(voice.voiceId) },
                            enabled =
                                state.previewing == null,
                        ) {
                            Text(if (state.previewing == voice.voiceId) "Đang đọc…" else "Nghe thử")
                        }
                        TextButton(onClick = { viewModel.askDelete(voice) }) { Text("Xoá") }
                    }
                    VoiceState.DOWNLOADING, VoiceState.WAITING ->
                        OutlinedButton(
                            onClick = { viewModel.cancel(voice) },
                        ) { Text("Tạm dừng") }
                    VoiceState.NOT_INSTALLED, VoiceState.FAILED ->
                        Button(onClick = { viewModel.download(voice) }) {
                            Text(
                                if (status.state ==
                                    VoiceState.FAILED
                                ) {
                                    "Tải lại"
                                } else {
                                    "Tải xuống (${mb(voice.totalBytes)})"
                                },
                            )
                        }
                }
            }
        }
    }
}

@Composable
private fun SystemVoiceCard(
    state: VoicesUiState,
    viewModel: VoicesViewModel,
) {
    val inUse =
        state.currentVoiceId == PlaybackSettingsRepository.DEFAULT_VOICE || !state.currentVoiceId.startsWith("piper:")
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        border =
            if (inUse) {
                BorderStroke(
                    2.dp,
                    MaterialTheme.colorScheme.primary,
                )
            } else {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "Giọng hệ thống (Android TTS)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "Có sẵn trên máy, chạy trên mọi cấu hình. Chọn giọng cụ thể trong Cài đặt.",
                style = MaterialTheme.typography.bodyMedium,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (inUse) {
                    Text(
                        "✓ Đang dùng",
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(vertical = 10.dp),
                    )
                } else {
                    Button(
                        onClick = { viewModel.use(PlaybackSettingsRepository.DEFAULT_VOICE) },
                    ) { Text("Dùng giọng hệ thống") }
                }
                OutlinedButton(
                    onClick = { viewModel.preview(PlaybackSettingsRepository.DEFAULT_VOICE) },
                    enabled =
                        state.previewing == null,
                ) {
                    Text(if (state.previewing == PlaybackSettingsRepository.DEFAULT_VOICE) "Đang đọc…" else "Nghe thử")
                }
            }
        }
    }
}

@Composable
private fun UserVoices(
    state: VoicesUiState,
    viewModel: VoicesViewModel,
    onImport: () -> Unit,
) {
    Text("Giọng bạn đã thêm", style = MaterialTheme.typography.titleMedium)
    Text(
        "Giọng Piper tự train hoặc tải về, đóng gói .zip gồm file .onnx (xuất cho sherpa-onnx) và tokens.txt. " +
            "Giọng phải train tiếp từ vi_VN-vais1000 (cùng bộ âm vị) thì mới đọc đúng thanh điệu.",
        style = MaterialTheme.typography.bodySmall,
    )
    state.userVoices.forEach { (id, name) ->
        val inUse = state.currentVoiceId == id
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(if (inUse) "✓ $name" else name, modifier = Modifier.weight(1f))
            TextButton(onClick = { viewModel.preview(id) }, enabled = state.previewing == null) { Text("Nghe") }
            if (!inUse) TextButton(onClick = { viewModel.use(id) }) { Text("Dùng") }
            TextButton(onClick = { viewModel.deleteUserVoice(id) }) { Text("Xoá") }
        }
    }
    if (state.importing) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("Đang kiểm tra và cài giọng…", style = MaterialTheme.typography.bodySmall)
    } else {
        OutlinedButton(onClick = onImport) { Text("Thêm giọng từ file (.zip)") }
    }
}

@Composable
private fun Requirement(
    minRamGb: Int,
    cores: Int,
    device: DeviceProfile?,
) {
    val ok = device == null || (device.ramGb >= minRamGb && device.cores >= cores)
    Text(
        "Khuyến nghị: RAM từ $minRamGb GB, từ $cores nhân CPU" +
            if (device !=
                null
            ) {
                (if (ok) " · máy bạn đáp ứng" else " · máy bạn có thể đọc chậm, nên dùng giọng hệ thống")
            } else {
                ""
            },
        style = MaterialTheme.typography.bodySmall,
        color = if (ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
    )
}

private fun mb(bytes: Long) = "%.0f MB".format(bytes / 1_048_576.0)
