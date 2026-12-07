package app.sachnoi.feature.voices

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.core.data.voices.DeviceProfile
import app.sachnoi.core.data.voices.VoiceGender
import app.sachnoi.core.data.voices.VoiceLabel
import app.sachnoi.core.data.voices.VoiceRegion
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

    /** Voice being renamed / reclassified: id and the name it has on disk. */
    var editing by remember { mutableStateOf<Pair<String, String>?>(null) }
    val pickZip =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(viewModel::importVoice)
        }
    val pickImport = {
        pickZip.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
    }
    var showInstalled by remember { mutableStateOf(false) }
    var showAvailable by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    val visible = state.voices.filter { state.matches(state.labelOf(it.voice.voiceId, it.voice.displayName)) }
    val installed = visible.filter { it.state == VoiceState.INSTALLED }
    val available = visible.filter { it.state != VoiceState.INSTALLED }
    val userShown =
        state.userVoices
            .map { (id, name) -> Triple(id, name, state.labelOf(id, name)) }
            .filter { (_, _, label) -> state.matches(label) }
    val busy = available.any { it.state == VoiceState.DOWNLOADING || it.state == VoiceState.WAITING }
    val systemInUse =
        state.currentVoiceId == PlaybackSettingsRepository.DEFAULT_VOICE || !state.currentVoiceId.startsWith("piper:")
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        state.device?.let {
            Text(
                "Máy của bạn: ${it.ramGb} GB RAM, ${it.cores} nhân CPU",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        VoiceFilters(state, viewModel)
        SectionHeader(
            "Đã cài (${installed.size + userShown.size + 1})",
            expanded = showInstalled,
            onToggle = { showInstalled = !showInstalled },
        )
        if (showInstalled || systemInUse) VoiceRow(
            title = "Giọng hệ thống (Android TTS)",
            subtitle = "Có sẵn trên máy, chạy mọi cấu hình",
            selected = systemInUse,
            trailing = {
                if (systemInUse) UsingMark() else TextButton(onClick = { viewModel.use(PlaybackSettingsRepository.DEFAULT_VOICE) }) { Text("Dùng") }
            },
        ) {
            OutlinedButton(
                onClick = { viewModel.preview(PlaybackSettingsRepository.DEFAULT_VOICE) },
                enabled = state.previewing == null,
            ) { Text(if (state.previewing == PlaybackSettingsRepository.DEFAULT_VOICE) "Đang đọc…" else "Nghe thử") }
        }
        installed.forEach { status ->
            val voice = status.voice
            val label = state.labelOf(voice.voiceId, voice.displayName)
            val inUse = state.currentVoiceId == voice.voiceId
            if (showInstalled || inUse) VoiceRow(
                title = label.name.orEmpty(),
                subtitle = tagsOf(label),
                selected = inUse,
                trailing = {
                    if (inUse) UsingMark() else TextButton(onClick = { viewModel.use(voice.voiceId) }) { Text("Dùng") }
                },
            ) {
                PackDetails(status, state.device)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.preview(voice.voiceId) },
                        enabled = state.previewing == null,
                    ) { Text(if (state.previewing == voice.voiceId) "Đang đọc…" else "Nghe thử") }
                    TextButton(onClick = { editing = voice.voiceId to voice.displayName }) { Text("Sửa") }
                    TextButton(onClick = { viewModel.askDelete(voice) }) { Text("Xoá") }
                }
            }
        }
        userShown.forEach { (id, name, label) ->
            val inUse = state.currentVoiceId == id
            if (showInstalled || inUse) VoiceRow(
                title = label.name.orEmpty(),
                subtitle = tagsOf(label),
                selected = inUse,
                trailing = {
                    if (inUse) UsingMark() else TextButton(onClick = { viewModel.use(id) }) { Text("Dùng") }
                },
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.preview(id) },
                        enabled = state.previewing == null,
                    ) { Text(if (state.previewing == id) "Đang đọc…" else "Nghe thử") }
                    TextButton(onClick = { editing = id to name }) { Text("Sửa") }
                    TextButton(onClick = { viewModel.deleteUserVoice(id) }) { Text("Xoá") }
                }
            }
        }
        if (available.isNotEmpty()) {
            SectionHeader(
                "Tải thêm giọng (${available.size})",
                expanded = showAvailable || busy,
                onToggle = { showAvailable = !showAvailable },
            )
            if (showAvailable || busy) {
                available.forEach { status ->
                    val voice = status.voice
                    val label = state.labelOf(voice.voiceId, voice.displayName)
                    VoiceRow(
                        title = label.name.orEmpty(),
                        subtitle = tagsOf(label),
                        selected = false,
                        trailing = {
                            when (status.state) {
                                VoiceState.DOWNLOADING, VoiceState.WAITING ->
                                    TextButton(onClick = { viewModel.cancel(voice) }) {
                                        Text("${(status.progress * 100).toInt()}% · Dừng")
                                    }
                                else ->
                                    TextButton(onClick = { viewModel.download(voice) }) {
                                        Text(
                                            (if (status.state == VoiceState.FAILED) "Tải lại" else "Tải") +
                                                " · ${mb(voice.totalBytes)}",
                                        )
                                    }
                            }
                        },
                    ) {
                        PackDetails(status, state.device)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { editing = voice.voiceId to voice.displayName }) { Text("Sửa tên, phân loại") }
                        }
                    }
                }
            }
        }
        if (state.userVoices.isNotEmpty() && userShown.isEmpty() && installed.isEmpty() && available.isEmpty()) {
            Text("Không có giọng nào khớp bộ lọc.", style = MaterialTheme.typography.bodySmall)
        }
        SectionHeader("Thêm giọng riêng, công cụ", expanded = showAdvanced, onToggle = { showAdvanced = !showAdvanced })
        if (showAdvanced) {
            Text(
                "Giọng Piper tự train, đóng gói .zip gồm file .onnx (xuất cho sherpa-onnx) và tokens.txt. " +
                    "Giọng phải dùng âm vị espeak tiếng Việt có số thanh điệu (như vi_VN-vais1000) thì mới đọc đúng thanh điệu.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (state.importing) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Đang kiểm tra và cài giọng…", style = MaterialTheme.typography.bodySmall)
            } else {
                OutlinedButton(onClick = pickImport) { Text("Thêm giọng từ file (.zip)") }
            }
            DownloadFolderVoices(viewModel)
            TextButton(onClick = onOpenLab) { Text("Công cụ đo hiệu năng giọng (thử nghiệm)") }
        }
        state.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }

    editing?.let { (id, defaultName) ->
        EditLabelDialog(
            initial = state.labelOf(id, defaultName),
            onDismiss = { editing = null },
            onSave = { label ->
                viewModel.saveLabel(id, label)
                editing = null
            },
        )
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

private fun tagsOf(label: VoiceLabel): String {
    val tags = listOfNotNull(label.gender?.label, label.region?.let { "miền " + it.label })
    return if (tags.isEmpty()) "Chưa phân loại" else tags.joinToString(" · ")
}

@Composable
private fun UsingMark() {
    Text(
        "✓ Đang dùng",
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}

@Composable
private fun SectionHeader(
    title: String,
    expanded: Boolean,
    onToggle: (() -> Unit)?,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp).let { if (onToggle != null) it.clickable(onClick = onToggle) else it }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        if (onToggle != null) Text(if (expanded) "Thu gọn ▴" else "Mở ▾", style = MaterialTheme.typography.labelMedium)
    }
}

/** One compact line per voice; tap to show description and actions. */
@Composable
private fun VoiceRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    trailing: @Composable () -> Unit,
    details: @Composable ColumnScope.() -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            trailing()
        }
        if (open) {
            Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { details() }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** Description, size, license, device fit, and download progress or error of a catalog voice. */
@Composable
private fun PackDetails(
    status: VoiceStatus,
    device: DeviceProfile?,
) {
    val voice = status.voice
    Text(voice.description, style = MaterialTheme.typography.bodyMedium)
    Text("Dung lượng: ${mb(voice.totalBytes)} · ${voice.license}", style = MaterialTheme.typography.bodySmall)
    Requirement(voice.minRamGb, voice.recommendedCores, device)
    when (status.state) {
        VoiceState.DOWNLOADING, VoiceState.WAITING -> {
            LinearProgressIndicator(progress = { status.progress }, modifier = Modifier.fillMaxWidth())
            Text(
                if (status.state == VoiceState.WAITING) "Đang chờ mạng…" else "Đang tải ${mb((status.progress * voice.totalBytes).toLong())}/${mb(voice.totalBytes)}",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        VoiceState.FAILED ->
            Text("Tải không thành công: ${status.error ?: "lỗi mạng"}", color = MaterialTheme.colorScheme.error)
        else -> Unit
    }
}

/** Gender and region filter chips for the voice lists. */
@Composable
private fun VoiceFilters(
    state: VoicesUiState,
    viewModel: VoicesViewModel,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VoiceGender.entries.forEach { g ->
            FilterChip(
                selected = state.genderFilter == g,
                onClick = { viewModel.setGenderFilter(if (state.genderFilter == g) null else g) },
                label = { Text(g.label) },
            )
        }
        VoiceRegion.entries.forEach { r ->
            FilterChip(
                selected = state.regionFilter == r,
                onClick = { viewModel.setRegionFilter(if (state.regionFilter == r) null else r) },
                label = { Text("Miền ${r.label}") },
            )
        }
    }
}

/** Rename a voice and set its gender and region. */
@Composable
private fun EditLabelDialog(
    initial: VoiceLabel,
    onDismiss: () -> Unit,
    onSave: (VoiceLabel) -> Unit,
) {
    var name by remember { mutableStateOf(initial.name.orEmpty()) }
    var gender by remember { mutableStateOf(initial.gender) }
    var region by remember { mutableStateOf(initial.region) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Đổi tên, phân loại giọng") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tên giọng") },
                    singleLine = true,
                )
                Text("Giới tính", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = gender == null, onClick = { gender = null }, label = { Text("Chưa rõ") })
                    VoiceGender.entries.forEach { g ->
                        FilterChip(selected = gender == g, onClick = { gender = g }, label = { Text(g.label) })
                    }
                }
                Text("Vùng miền", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = region == null, onClick = { region = null }, label = { Text("Chưa rõ") })
                    VoiceRegion.entries.forEach { r ->
                        FilterChip(selected = region == r, onClick = { region = r }, label = { Text(r.label) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(VoiceLabel(name.trim(), gender, region))
            }, enabled = name.isNotBlank()) { Text("Lưu") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } },
    )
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

/** Tự tìm giọng trong Download: zip giọng đọc đặt vào thư mục Download được thêm tự động. */
@Composable
private fun DownloadFolderVoices(viewModel: VoicesViewModel) {
    val context = LocalContext.current
    val scan by viewModel.folderScan.collectAsStateWithLifecycle()
    val auto by viewModel.folderAuto.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer =
            LifecycleEventObserver { _, e ->
                if (e ==
                    Lifecycle.Event.ON_RESUME
                ) {
                    viewModel.refreshFolderAccess()
                }
            }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val storagePermission =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { viewModel.refreshFolderAccess() }
    OutlinedCard(Modifier.fillMaxWidth(), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Giọng trong thư mục Download", style = MaterialTheme.typography.titleMedium)
            Text(
                "Chép file zip giọng đọc (có file .onnx và tokens.txt) vào Download, app tự tìm và thêm giọng. " +
                    "Giọng đã xoá khỏi app không bị thêm lại khi tự quét.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!scan.hasAccess) {
                Text(
                    "Cần cho phép app đọc file trong Download.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Button(onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:${context.packageName}"),
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    } else {
                        storagePermission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                    }
                }) { Text("Cho phép truy cập file") }
            } else if (scan.running) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(scan.progress.orEmpty(), style = MaterialTheme.typography.bodyMedium)
            } else {
                Button(onClick = viewModel::scanFolder) { Text("Quét và thêm giọng ngay") }
            }
            scan.summary?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            scan.found?.takeIf { it.isNotEmpty() && !scan.running }?.let { found ->
                Text(
                    "Thấy ${found.size} file giọng: ${found.count { it.installed }} đã cài.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Tự quét khi mở app", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(checked = auto, onCheckedChange = viewModel::setFolderAuto)
            }
        }
    }
}
