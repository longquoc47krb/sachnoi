package app.sachnoi.feature.settings

import android.content.Context
import android.os.StatFs
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.sachnoi.audio.cache.AudioCache
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.core.data.voices.VoiceCatalog
import app.sachnoi.core.data.voices.VoiceLabels
import app.sachnoi.core.data.voices.VoiceRepository
import app.sachnoi.core.data.voices.VoiceUsage
import app.sachnoi.core.model.LibraryBook
import app.sachnoi.feature.player.Engines
import app.sachnoi.tts.onnx.SherpaPiperEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import javax.inject.Inject

data class StorageState(
    val loading: Boolean = true,
    val freeBytes: Long = 0,
    val booksBytes: Long = 0,
    val cacheBytes: Long = 0,
    val voicesBytes: Long = 0,
    val days: Int = 90,
    val staleBooks: List<LibraryBook> = emptyList(),
    val selected: Set<String> = emptySet(),
    val voices: List<InstalledVoice> = emptyList(),
    val message: String? = null,
)

@HiltViewModel
class StorageViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val library: LibraryRepository,
        private val audioCache: AudioCache,
        private val voiceRepository: VoiceRepository,
        private val voiceLabels: VoiceLabels,
        private val voiceUsage: VoiceUsage,
        private val settings: PlaybackSettingsRepository,
    ) : ViewModel() {
        private val _state = MutableStateFlow(StorageState())
        val state: StateFlow<StorageState> = _state.asStateFlow()

        init {
            reload()
        }

        fun reload() {
            viewModelScope.launch {
                audioCache.refresh()
                val books = library.observeBooks().first()
                val days = _state.value.days
                val voices = withContext(Dispatchers.IO) { installedVoices() }
                _state.update {
                    it.copy(
                        loading = false,
                        freeBytes = runCatching { StatFs(context.filesDir.path).availableBytes }.getOrDefault(0L),
                        booksBytes = books.sumOf { b -> b.fileSizeBytes },
                        cacheBytes = audioCache.usage.value.usedBytes,
                        voicesBytes = voices.sumOf { v -> v.sizeBytes },
                        staleBooks = StorageCleanup.staleBooks(books, System.currentTimeMillis(), days),
                        selected = emptySet(),
                        voices = StorageCleanup.voicesToOffer(voices),
                    )
                }
            }
        }

        fun setDays(days: Int) {
            _state.update { it.copy(days = days) }
            reload()
        }

        fun toggle(id: String) =
            _state.update { it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id) }

        fun deleteSelectedBooks() {
            val ids = _state.value.selected
            viewModelScope.launch {
                ids.forEach { library.deleteBook(it) }
                _state.update { it.copy(message = "Đã xoá ${ids.size} sách.") }
                reload()
            }
        }

        fun clearCache() {
            viewModelScope.launch {
                audioCache.clear()
                _state.update { it.copy(message = "Đã xoá bộ nhớ đệm audio.") }
                reload()
            }
        }

        fun deleteVoice(voice: InstalledVoice) {
            viewModelScope.launch {
                val catalog = VoiceCatalog.all.firstOrNull { it.dirName == voice.dirName }
                if (catalog != null) {
                    voiceRepository.delete(catalog)
                } else {
                    withContext(Dispatchers.IO) { File(Engines.voicesDir(context), voice.dirName).deleteRecursively() }
                    voiceLabels.remove(voice.voiceId)
                }
                voiceUsage.forget(voice.dirName)
                if (settings.prefs.first().voiceId.let {
                        it.startsWith(SherpaPiperEngine.VOICE_PREFIX) &&
                            SherpaPiperEngine.dirOf(it) == voice.dirName
                    }
                ) {
                    settings.setVoice(PlaybackSettingsRepository.DEFAULT_VOICE)
                }
                _state.update { it.copy(message = "Đã xoá giọng ${voice.name}.") }
                reload()
            }
        }

        /** The Piper voices on the phone: from the catalog (installed) or imported by the reader. */
        private suspend fun installedVoices(): List<InstalledVoice> {
            val root = Engines.voicesDir(context)
            val current = settings.prefs.first().voiceId
            return root
                .listFiles { f -> f.isDirectory && !f.name.startsWith(".") }
                .orEmpty()
                .mapNotNull { dir ->
                    val catalog = VoiceCatalog.all.firstOrNull { it.dirName == dir.name }
                    val name =
                        when {
                            catalog != null ->
                                if (voiceRepository.isInstalled(
                                        catalog,
                                    )
                                ) {
                                    catalog.displayName
                                } else {
                                    return@mapNotNull null
                                }
                            else ->
                                File(dir, ".complete").takeIf { it.isFile }?.readText()?.takeIf { it.isNotBlank() }
                                    ?: return@mapNotNull null
                        }
                    InstalledVoice(
                        dirName = dir.name,
                        voiceId = SherpaPiperEngine.VOICE_PREFIX + dir.name,
                        name = name,
                        sizeBytes = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() },
                        lastUsedMillis = voiceUsage.lastUsed(dir.name),
                        current =
                            current.startsWith(SherpaPiperEngine.VOICE_PREFIX) &&
                                SherpaPiperEngine.dirOf(current) == dir.name,
                        fromCatalog = catalog != null,
                    )
                }
        }
    }

/** Dọn dung lượng: books left unopened, saved audio and voices left unused, each removable in a tap. */
@Composable
fun StorageScreen(
    modifier: Modifier = Modifier,
    viewModel: StorageViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.reload() }
    var confirmBooks by remember { mutableStateOf(false) }
    var confirmCache by remember { mutableStateOf(false) }
    var confirmVoice by remember { mutableStateOf<InstalledVoice?>(null) }
    val now = System.currentTimeMillis()
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (s.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("Còn trống trên máy: ${mb(s.freeBytes)}", style = MaterialTheme.typography.titleMedium)
        Text(
            "Sách ${mb(s.booksBytes)} · audio đã lưu ${mb(s.cacheBytes)} · giọng đọc ${mb(s.voicesBytes)}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        s.message?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        HorizontalDivider()
        Text("Sách lâu chưa mở", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StorageCleanup.STALE_DAYS.forEach { d ->
                FilterChip(selected = s.days == d, onClick = { viewModel.setDays(d) }, label = { Text("$d ngày") })
            }
        }
        if (s.staleBooks.isEmpty()) {
            Text("Không có sách nào lâu chưa mở.", style = MaterialTheme.typography.bodyMedium)
        } else {
            s.staleBooks.forEach { b ->
                Row(
                    Modifier.fillMaxWidth().clickable { viewModel.toggle(b.id) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = b.id in s.selected, onCheckedChange = { viewModel.toggle(b.id) })
                    Column(Modifier.weight(1f)) {
                        Text(
                            b.title,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            "${mb(
                                b.fileSizeBytes,
                            )} · ${b.lastOpenedAtMillis?.let {
                                "mở lần cuối ${(now - it) / StorageCleanup.DAY_MS} ngày trước"
                            } ?: "chưa mở lần nào"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            val bytes = s.staleBooks.filter { it.id in s.selected }.sumOf { it.fileSizeBytes }
            Button(onClick = { confirmBooks = true }, enabled = s.selected.isNotEmpty()) {
                Text("Xoá ${s.selected.size} sách (${mb(bytes)})")
            }
        }

        HorizontalDivider()
        Text("Audio đã lưu", style = MaterialTheme.typography.titleMedium)
        Text(
            "Gồm audio câu đã nghe và audio tải trước của mọi sách (dùng chung một bộ nhớ nên không tách riêng " +
                "từng sách được). Xoá không mất sách hay vị trí đọc; câu nào nghe lại sẽ được tạo lại.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = { confirmCache = true }, enabled = s.cacheBytes > 0) {
            Text("Xoá audio đã lưu (${mb(s.cacheBytes)})")
        }

        HorizontalDivider()
        Text("Giọng đọc ít dùng", style = MaterialTheme.typography.titleMedium)
        if (s.voices.isEmpty()) {
            Text("Chỉ có giọng đang dùng, không có giọng nào khác để xoá.", style = MaterialTheme.typography.bodyMedium)
        }
        s.voices.forEach { v ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        v.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "${mb(v.sizeBytes)} · ${StorageCleanup.lastUsedText(v.lastUsedMillis, now)}" +
                            if (v.fromCatalog) " · tải lại được" else " · giọng bạn tự nhập",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { confirmVoice = v }) { Text("Xoá") }
            }
        }
    }
    if (confirmBooks) {
        AlertDialog(
            onDismissRequest = { confirmBooks = false },
            title = { Text("Xoá ${s.selected.size} sách?") },
            text = {
                Text(
                    "Mất cả vị trí đọc, dấu trang và từ điển riêng của các sách này. Trích dẫn đã lưu vẫn còn.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmBooks = false
                    viewModel.deleteSelectedBooks()
                }) { Text("Xoá") }
            },
            dismissButton = { TextButton(onClick = { confirmBooks = false }) { Text("Huỷ") } },
        )
    }
    if (confirmCache) {
        AlertDialog(
            onDismissRequest = { confirmCache = false },
            title = { Text("Xoá audio đã lưu?") },
            text = { Text("Giải phóng ${mb(s.cacheBytes)}. Câu nào nghe lại sẽ phải tạo lại audio.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmCache = false
                    viewModel.clearCache()
                }) { Text("Xoá") }
            },
            dismissButton = { TextButton(onClick = { confirmCache = false }) { Text("Huỷ") } },
        )
    }
    confirmVoice?.let { v ->
        AlertDialog(
            onDismissRequest = { confirmVoice = null },
            title = { Text("Xoá giọng ${v.name}?") },
            text = {
                val again =
                    if (v.fromCatalog) {
                        "Muốn dùng lại thì tải lại trong Quản lý giọng đọc."
                    } else {
                        "Giọng này bạn tự nhập: xoá rồi phải nhập lại file zip."
                    }
                Text("Giải phóng ${mb(v.sizeBytes)}. $again")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmVoice = null
                    viewModel.deleteVoice(v)
                }) { Text("Xoá") }
            },
            dismissButton = { TextButton(onClick = { confirmVoice = null }) { Text("Huỷ") } },
        )
    }
}

private fun mb(bytes: Long): String =
    if (bytes >=
        GB
    ) {
        String.format(Locale.US, "%.1f GB", bytes / GB.toDouble())
    } else {
        String.format(
            Locale.US,
            "%.0f MB",
            bytes / MB.toDouble(),
        )
    }

private const val MB = 1024L * 1024
private const val GB = 1024L * MB
