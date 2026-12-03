package app.sachnoi.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.sachnoi.audio.cache.AudioCache
import app.sachnoi.core.data.BackupManager
import app.sachnoi.core.data.DayListening
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.data.ListeningStats
import app.sachnoi.core.data.UiSettings
import app.sachnoi.core.designsystem.SachNoiColors
import app.sachnoi.core.designsystem.SoftCard
import app.sachnoi.core.designsystem.ThemeMode
import app.sachnoi.core.model.HistoryEntry
import app.sachnoi.core.model.LibraryBook
import app.sachnoi.core.model.ReadingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import kotlin.system.exitProcess

data class ProfileUiState(
    val name: String = "",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val appCovers: Boolean = false,
    val books: List<LibraryBook> = emptyList(),
    val listeningSeconds: Long = 0,
    val days: List<DayListening> = emptyList(),
    val booksBytes: Long = 0,
    val cacheBytes: Long = 0,
    /** Backup or restore running; message when done. */
    val busy: Boolean = false,
    val message: String? = null,
) {
    val finished: Int get() = books.count { it.status == ReadingStatus.FINISHED }
    val favorites: List<LibraryBook> get() = books.filter { it.favorite }

    /** When the reader added their first book: "Đọc từ 12/2024". */
    val since: Long? get() = books.minOfOrNull { it.addedAtMillis }
}

@HiltViewModel
class ProfileViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val ui: UiSettings,
        library: LibraryRepository,
        stats: ListeningStats,
        private val backup: BackupManager,
        private val audioCache: AudioCache,
    ) : ViewModel() {
        private val local = MutableStateFlow(ProfileUiState())

        val state: StateFlow<ProfileUiState> =
            combine(
                local,
                ui.name,
                ui.themeMode,
                library.observeBooks(),
                stats.totalSeconds,
            ) { l, name, mode, books, seconds ->
                l.copy(
                    name = name,
                    themeMode = runCatching { ThemeMode.valueOf(mode) }.getOrDefault(ThemeMode.SYSTEM),
                    books = books,
                    listeningSeconds = seconds,
                    days = stats.lastDays(WEEK),
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), local.value)

        val history: StateFlow<List<HistoryEntry>> =
            library.observeHistory().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

        init {
            refreshStorage()
        }

        fun refreshStorage() {
            viewModelScope.launch {
                val books =
                    withContext(
                        Dispatchers.IO,
                    ) { File(context.filesDir, "books").walkTopDown().filter { it.isFile }.sumOf { it.length() } }
                audioCache.refresh()
                local.update { it.copy(booksBytes = books, cacheBytes = audioCache.usage.value.usedBytes) }
            }
        }

        fun setName(name: String) = ui.setName(name)

        fun setThemeMode(mode: ThemeMode) = ui.setThemeMode(mode.name)

        fun setAppCovers(enabled: Boolean) = ui.setAppCovers(enabled)

        val appCovers: StateFlow<Boolean> = ui.appCovers

        fun clearCache() =
            viewModelScope.launch {
                audioCache.clear()
                refreshStorage()
            }

        fun backupTo(uri: Uri) =
            viewModelScope.launch {
                local.update { it.copy(busy = true, message = null) }
                val msg =
                    runCatching {
                        backup.export(
                            uri,
                        )
                    }.fold({ "Đã sao lưu $it file." }, { "Sao lưu lỗi: ${it.message}" })
                local.update { it.copy(busy = false, message = msg) }
            }

        /** Restores and restarts the app (the database is reopened from the restored file). */
        fun restoreFrom(uri: Uri) =
            viewModelScope.launch {
                local.update { it.copy(busy = true, message = null) }
                runCatching { backup.restore(uri) }
                    .onSuccess {
                        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
                        intent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        context.startActivity(intent)
                        exitProcess(0)
                    }.onFailure { e -> local.update { it.copy(busy = false, message = "Khôi phục lỗi: ${e.message}") } }
            }

        fun messageShown() = local.update { it.copy(message = null) }

        private companion object {
            const val WEEK = 7
        }
    }

/** Cá nhân: the reader, their numbers, history, favourites, statistics, backup, appearance. */
@Composable
fun ProfileScreen(
    onHistory: () -> Unit,
    onFavorites: () -> Unit,
    onStats: () -> Unit,
    onVoiceSettings: () -> Unit,
    onVoices: () -> Unit,
    onAiSettings: () -> Unit,
    onQuotes: () -> Unit,
    onStorage: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    val appCovers by viewModel.appCovers.collectAsStateWithLifecycle()
    var dialog by rememberSaveable { mutableStateOf(ProfileDialog.NONE) }
    val backupPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            uri?.let(viewModel::backupTo)
        }
    val restorePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(viewModel::restoreFrom)
        }
    Column(
        modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            InitialAvatar(s.name)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(s.name.ifBlank { "Bạn đọc" }, style = MaterialTheme.typography.titleLarge)
                Text(
                    s.since?.let {
                        "Đọc cùng Sách Nói từ " +
                            SimpleDateFormat("MM/yyyy", Locale.getDefault()).format(Date(it))
                    }
                        ?: "Thêm cuốn sách đầu tiên để bắt đầu",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { dialog = ProfileDialog.NAME }) { Icon(Icons.Outlined.Edit, "Đổi tên") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard(Icons.AutoMirrored.Outlined.MenuBook, "${s.finished}", "Sách đã đọc", Modifier.weight(1f))
            StatCard(Icons.Outlined.Schedule, hours(s.listeningSeconds), "Thời gian nghe", Modifier.weight(1f))
            StatCard(
                Icons.Filled.Favorite,
                "${s.favorites.size}",
                "Yêu thích",
                Modifier.weight(1f),
                tint = Color(0xFFE5484D),
            )
        }
        SoftCard(padding = 4.dp) {
            MenuRow(Icons.Outlined.History, "Lịch sử đọc và nghe", onClick = onHistory)
            MenuRow(Icons.Outlined.FavoriteBorder, "Sách yêu thích", onClick = onFavorites)
            MenuRow(Icons.Outlined.FormatQuote, "Trích dẫn", onClick = onQuotes)
            MenuRow(Icons.Outlined.BarChart, "Thống kê", onClick = onStats)
            MenuRow(Icons.Outlined.Backup, "Sao lưu và khôi phục") { dialog = ProfileDialog.BACKUP }
            MenuRow(Icons.Outlined.Palette, "Giao diện", value = s.themeMode.label) { dialog = ProfileDialog.THEME }
            MenuRow(Icons.Outlined.Image, "Ảnh bìa sách", value = if (appCovers) "Bìa của app" else "Bìa của sách") {
                dialog = ProfileDialog.COVERS
            }
        }
        SoftCard(padding = 4.dp) {
            MenuRow(Icons.Outlined.Tune, "Cài đặt giọng đọc", onClick = onVoiceSettings)
            MenuRow(Icons.Outlined.RecordVoiceOver, "Quản lý giọng đọc", onClick = onVoices)
            MenuRow(Icons.Outlined.AutoAwesome, "Trợ lý AI (OpenRouter)", onClick = onAiSettings)
            MenuRow(Icons.Outlined.Storage, "Dung lượng", value = mb(s.booksBytes + s.cacheBytes)) {
                dialog =
                    ProfileDialog.STORAGE
            }
            MenuRow(Icons.Outlined.Info, "Giới thiệu") { dialog = ProfileDialog.ABOUT }
        }
        if (s.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        s.message?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }

    when (dialog) {
        ProfileDialog.NAME ->
            NameDialog(s.name, onDismiss = { dialog = ProfileDialog.NONE }) {
                viewModel.setName(it)
                dialog = ProfileDialog.NONE
            }
        ProfileDialog.THEME ->
            ChoiceDialog("Giao diện", ThemeMode.entries.map { it to it.label }, s.themeMode, onDismiss = {
                dialog =
                    ProfileDialog.NONE
            }) {
                viewModel.setThemeMode(it)
                dialog = ProfileDialog.NONE
            }
        ProfileDialog.COVERS ->
            ChoiceDialog(
                "Ảnh bìa sách",
                listOf(
                    false to "Bìa của từng sách (bìa mặc định khi sách không có)",
                    true to "Bìa mặc định của app cho mọi sách",
                ),
                appCovers,
                onDismiss = { dialog = ProfileDialog.NONE },
            ) {
                viewModel.setAppCovers(it)
                dialog = ProfileDialog.NONE
            }
        ProfileDialog.BACKUP ->
            AlertDialog(
                onDismissRequest = { dialog = ProfileDialog.NONE },
                title = { Text("Sao lưu và khôi phục") },
                text = {
                    Text(
                        "Sao lưu: sách, ảnh bìa, vị trí đọc, lịch sử, bookmark, từ điển phát âm và cài đặt " +
                            "vào một file .zip (lưu ở đâu tuỳ bạn, ví dụ Google Drive). " +
                            "Giọng đọc đã tải không kèm theo (tải lại trong Giọng đọc).\n\n" +
                            "Khôi phục: thay toàn bộ dữ liệu hiện tại bằng file sao lưu, rồi mở lại app.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        dialog = ProfileDialog.NONE
                        backupPicker.launch(
                            "SachNoi-saoluu-" + SimpleDateFormat("yyyyMMdd", Locale.US).format(Date()) + ".zip",
                        )
                    }) { Text("Sao lưu") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        dialog = ProfileDialog.NONE
                        restorePicker.launch(arrayOf("application/zip", "application/octet-stream"))
                    }) { Text("Khôi phục…") }
                },
            )
        ProfileDialog.STORAGE ->
            AlertDialog(
                onDismissRequest = { dialog = ProfileDialog.NONE },
                title = { Text("Dung lượng") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Sách trong thư viện: ${mb(s.booksBytes)}")
                        Text("Audio đã đọc (bộ nhớ đệm): ${mb(s.cacheBytes)}")
                        Text(
                            "Xoá bộ nhớ đệm không mất sách hay vị trí đọc; câu đã nghe sẽ phải tổng hợp lại.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = { viewModel.clearCache() },
                        enabled = s.cacheBytes > 0,
                    ) { Text("Xoá bộ nhớ đệm") }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = {
                            dialog = ProfileDialog.NONE
                            onStorage()
                        }) { Text("Dọn dung lượng…") }
                        TextButton(onClick = { dialog = ProfileDialog.NONE }) { Text("Đóng") }
                    }
                },
            )
        ProfileDialog.ABOUT ->
            AlertDialog(
                onDismissRequest = { dialog = ProfileDialog.NONE },
                title = { Text("Sách Nói by LongQ") },
                text = { AboutText() },
                confirmButton = { TextButton(onClick = { dialog = ProfileDialog.NONE }) { Text("Đóng") } },
            )
        ProfileDialog.NONE -> Unit
    }
}

private enum class ProfileDialog { NONE, NAME, THEME, COVERS, BACKUP, STORAGE, ABOUT }

@Composable
private fun AboutText() {
    val context = LocalContext.current
    val version = remember { appVersion(context) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Phiên bản $version")
        Text("Đọc và nghe sách offline: EPUB, PDF (kể cả sách scan), MOBI/AZW3, DOCX, TXT, HTML.")
        Text(
            "Mã nguồn mở dùng trong app: sherpa-onnx và ONNX Runtime (Apache 2.0), giọng Piper, " +
                "Tesseract (Apache 2.0), " +
                "PdfBox-Android (Apache 2.0), jsoup (MIT), CMUdict (BSD), font Be Vietnam Pro (SIL OFL 1.1).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun appVersion(context: Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"

@Composable
private fun InitialAvatar(name: String) {
    Box(
        Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name
                .trim()
                .split(' ')
                .lastOrNull()
                ?.firstOrNull()
                ?.uppercase() ?: "☺",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@Composable
private fun StatCard(
    icon: ImageVector,
    value: String,
    label: String,
    modifier: Modifier,
    tint: Color = SachNoiColors.Accent,
) {
    SoftCard(modifier, padding = 12.dp) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp).align(Alignment.CenterHorizontally))
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

@Composable
private fun MenuRow(
    icon: ImageVector,
    label: String,
    value: String? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(
                RoundedCornerShape(12.dp),
            ).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(start = 14.dp))
        value?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NameDialog(
    current: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tên của bạn") },
        text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Tên hiển thị") }) },
        confirmButton = { TextButton(onClick = { onSave(name) }) { Text("Lưu") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } },
    )
}

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onSelect(value) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = value == selected, onClick = { onSelect(value) })
                        Text(label)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Đóng") } },
    )
}

private fun hours(seconds: Long): String {
    val h = seconds / SECONDS_PER_HOUR
    val m = seconds % SECONDS_PER_HOUR / SECONDS_PER_MINUTE
    return if (h > 0) "$h giờ" else "$m phút"
}

private fun mb(bytes: Long) = "%.0f MB".format(bytes / BYTES_PER_MB)

private const val SECONDS_PER_HOUR = 3600
private const val SECONDS_PER_MINUTE = 60
private const val BYTES_PER_MB = 1_048_576.0

/** Lịch sử đọc và nghe: every book's history, newest first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    onBack: () -> Unit,
    onOpenBook: (bookId: String) -> Unit,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val history by viewModel.history.collectAsStateWithLifecycle()
    SubScreen("Lịch sử đọc và nghe", onBack) { mod ->
        if (history.isEmpty()) {
            Text(
                "Chưa có lịch sử. Vị trí được ghi lại mỗi khi bạn tạm dừng, sang chương hay rời màn đọc.",
                modifier = mod.padding(16.dp),
            )
            return@SubScreen
        }
        val format = remember { SimpleDateFormat("HH:mm · dd/MM/yyyy", Locale.getDefault()) }
        LazyColumn(mod.fillMaxSize()) {
            items(history, key = { it.checkpoint.id }) { e ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            onOpenBook(
                                e.bookId,
                            )
                        }.padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(
                        e.bookTitle,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "Chương ${e.checkpoint.position.chapterIndex + 1} · " +
                            format.format(Date(e.checkpoint.createdAtMillis)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        e.checkpoint.excerpt,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

/** Thống kê: listening time per day this week, all-time totals, books by status. */
@Composable
fun StatsScreen(
    onBack: () -> Unit,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    SubScreen("Thống kê", onBack) { mod ->
        Column(
            mod.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SoftCard(padding = 16.dp) {
                Text("Thời gian nghe 7 ngày qua", style = MaterialTheme.typography.titleMedium)
                val max = (s.days.maxOfOrNull { it.seconds } ?: 0L).coerceAtLeast(1L)
                Row(
                    Modifier.fillMaxWidth().height(140.dp).padding(top = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    s.days.forEach { d ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxHeight(),
                            verticalArrangement = Arrangement.Bottom,
                        ) {
                            Text(
                                if (d.seconds >= SECONDS_PER_MINUTE) "${d.seconds / SECONDS_PER_MINUTE}′" else "",
                                style = MaterialTheme.typography.labelSmall,
                            )
                            Box(
                                Modifier
                                    .width(22.dp)
                                    .fillMaxHeight(BAR_MAX * d.seconds / max + BAR_MIN)
                                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                    .background(
                                        if (d.seconds >
                                            0
                                        ) {
                                            SachNoiColors.Accent
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        },
                                    ),
                            )
                            Text(
                                d.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.forLanguageTag("vi")),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Text(
                    "Tuần này: ${hours(s.days.sumOf { it.seconds })} · Tổng cộng: ${hours(s.listeningSeconds)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SoftCard(padding = 16.dp) {
                Text("Sách", style = MaterialTheme.typography.titleMedium)
                ReadingStatus.entries.forEach { status ->
                    Row {
                        Text(status.label, modifier = Modifier.weight(1f))
                        Text("${s.books.count { it.status == status }}", fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Thời gian nghe chỉ tính lúc app đang đọc to; đọc bằng mắt không được tính.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private const val BAR_MAX = 0.75f
private const val BAR_MIN = 0.02f

/** A screen with a back arrow and a title, on the paper background. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubScreen(
    title: String,
    onBack: () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding -> content(Modifier.padding(padding)) }
}
