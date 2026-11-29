package app.sachnoi.feature.reader

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.sachnoi.core.data.ForeignTermStore
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.core.data.Pronunciation
import app.sachnoi.core.data.PronunciationRepository
import app.sachnoi.core.data.ai.AiActivity
import app.sachnoi.core.data.ai.AiSettings
import app.sachnoi.core.data.ai.AiTask
import app.sachnoi.core.data.ai.OpenRouterClient
import app.sachnoi.core.designsystem.SachNoiColors
import app.sachnoi.core.model.ForeignTerm
import app.sachnoi.feature.player.ForeignWords
import app.sachnoi.feature.player.VoicePreview
import app.sachnoi.text.normalizer.PronunciationDictionary
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Scans a whole book for its foreign words once (in the background when the book is first opened,
 * or on "Quét lại") and stores them, so the dictionary opens at once.
 */
@Singleton
class BookForeignScanner
    @Inject
    constructor(
        private val library: LibraryRepository,
        private val store: ForeignTermStore,
    ) {
        private val mutex = Mutex()

        fun hasScan(bookId: String): Boolean = store.has(bookId)

        fun stored(bookId: String): List<ForeignTerm> = store.read(bookId)

        /** Scans every chapter with text; [onProgress] gets 0..1. */
        suspend fun scan(
            bookId: String,
            onProgress: (Float) -> Unit = {},
        ): List<ForeignTerm> =
            mutex.withLock {
                val count = library.book(bookId)?.chapterCount ?: return emptyList()
                val texts = ArrayList<String>(count)
                for (i in 0 until count) {
                    texts += runCatching { library.chapterText(bookId, i) }.getOrDefault("")
                    onProgress((i + 1f) / count * SCAN_SHARE)
                }
                val terms = withContext(Dispatchers.Default) { ForeignWords.scan(texts.asSequence()) }
                withContext(Dispatchers.IO) { store.write(bookId, terms) }
                onProgress(1f)
                terms
            }

        private companion object {
            /** Reading the chapters is most of the work; finding the words the rest. */
            const val SCAN_SHARE = 0.9f
        }
    }

/** A foreign word found in the book, with how the app reads it now. */
data class FoundTerm(
    val term: ForeignTerm,
    val autoReading: String,
)

data class BookDictionaryState(
    val title: String = "",
    /** This book's own pronunciations. */
    val entries: List<Pronunciation> = emptyList(),
    val found: List<FoundTerm> = emptyList(),
    val scanned: Boolean = false,
    val scanning: Boolean = false,
    val progress: Float = 0f,
    val query: String = "",
    val previewing: Boolean = false,
    val message: String? = null,
    /** AI transliteration running, and its progress. */
    val transliterating: Boolean = false,
    val aiProgress: Float = 0f,
    val ai: AiSettings = AiSettings(),
    val freeModels: List<String> = emptyList(),
    val showAiForm: Boolean = false,
)

@HiltViewModel
class BookDictionaryViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val library: LibraryRepository,
        private val pronunciations: PronunciationRepository,
        private val settings: PlaybackSettingsRepository,
        private val scanner: BookForeignScanner,
        private val ai: OpenRouterClient,
        private val transliterator: BookTransliterator,
        aiActivity: AiActivity,
        savedState: SavedStateHandle,
    ) : ViewModel() {
        val bookId: String = checkNotNull(savedState["bookId"])

        /** AI work running now, for the progress bar at the top. */
        val aiTask: StateFlow<AiTask?> = aiActivity.current
        private val local = MutableStateFlow(BookDictionaryState())
        private var preview: Job? = null

        val state: StateFlow<BookDictionaryState> =
            combine(
                local,
                pronunciations.bookEntries(bookId),
                ai.settings,
                ai.freeModels,
            ) { s, entries, aiSettings, free ->
                s.copy(entries = entries, ai = aiSettings, freeModels = free)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), local.value)

        init {
            viewModelScope.launch {
                local.update { it.copy(title = library.book(bookId)?.title.orEmpty()) }
                if (scanner.hasScan(bookId)) show(withContext(Dispatchers.IO) { scanner.stored(bookId) }) else scan()
            }
        }

        fun scan() {
            if (local.value.scanning) return
            viewModelScope.launch {
                local.update { it.copy(scanning = true, progress = 0f) }
                val terms = scanner.scan(bookId) { p -> local.update { it.copy(progress = p) } }
                show(terms)
                local.update { it.copy(scanning = false) }
            }
        }

        private suspend fun show(terms: List<ForeignTerm>) {
            val found =
                withContext(Dispatchers.Default) { terms.map { FoundTerm(it, ForeignWords.autoReading(it.term)) } }
            local.update { it.copy(found = found, scanned = true) }
        }

        fun setQuery(q: String) = local.update { it.copy(query = q) }

        /** Asks the AI model how to say the words found that have no reading yet, and saves the answers. */
        fun transliterate() {
            if (!ai.settings.value.configured) {
                showAiForm(true)
                return
            }
            if (local.value.transliterating) return
            viewModelScope.launch {
                local.update { it.copy(transliterating = true, aiProgress = 0f, message = null) }
                val result =
                    runCatching {
                        transliterator.transliterate(bookId, local.value.found.map { it.term }) { p ->
                            local.update { it.copy(aiProgress = p) }
                        }
                    }
                local.update {
                    it.copy(
                        transliterating = false,
                        message =
                            result.fold(
                                { n ->
                                    if (n ==
                                        0
                                    ) {
                                        "Mọi từ đã có cách đọc."
                                    } else {
                                        "Đã phiên âm $n từ; bấm vào từ để sửa nếu chưa đúng."
                                    }
                                },
                                { e -> "Phiên âm lỗi: ${e.message}" },
                            ),
                    )
                }
            }
        }

        fun showAiForm(show: Boolean) {
            local.update { it.copy(showAiForm = show) }
            if (show) viewModelScope.launch { ai.refreshFreeModels() }
        }

        fun setAutoTransliterate(enabled: Boolean) = ai.setAutoTransliterate(enabled)

        fun save(
            term: String,
            spoken: String,
        ) = viewModelScope.launch {
            if (term.isBlank() || spoken.isBlank()) return@launch
            pronunciations.putForBook(bookId, term, spoken)
            local.update { it.copy(message = "Đã lưu: $term → $spoken") }
        }

        fun delete(term: String) = viewModelScope.launch { pronunciations.deleteForBook(bookId, term) }

        /** Reads [text] the way the book will be read (this book's dictionary included). */
        fun speak(text: String) {
            preview?.cancel()
            preview =
                viewModelScope.launch {
                    local.update { it.copy(previewing = true) }
                    try {
                        val p = settings.prefs.first()
                        VoicePreview.play(
                            context,
                            p.voiceId,
                            p.speedFor(bookId),
                            p.pitch,
                            text,
                            pronunciations.dictionaryFor(bookId).first(),
                            vietnamizeEnglish = p.vietnamizeEnglish,
                            volume = p.volume,
                            normalize = p.normalizeText,
                        )
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        local.update { it.copy(message = "Không đọc thử được: ${e.message}") }
                    } finally {
                        local.update { it.copy(previewing = false) }
                    }
                }
        }

        fun messageShown() = local.update { it.copy(message = null) }
    }

/** Từ điển của sách: the book's own pronunciations and the foreign words found in it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookDictionaryScreen(
    onBack: () -> Unit,
    onOpenAiSettings: () -> Unit = {},
    viewModel: BookDictionaryViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf<List<String>?>(null) } // term, spoken, example
    val defined = s.entries.associateBy { PronunciationDictionary.key(it.term) }
    val q = s.query.trim()
    val entries = s.entries.filter { q.isEmpty() || it.term.contains(q, true) || it.spoken.contains(q, true) }
    val found = s.found.filter { q.isEmpty() || it.term.term.contains(q, true) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Từ điển", style = MaterialTheme.typography.titleLarge)
                        Text(
                            s.title,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") }
                },
                actions = {
                    IconButton(
                        onClick = viewModel::transliterate,
                        enabled = !s.transliterating && s.found.isNotEmpty(),
                    ) {
                        Icon(Icons.Filled.AutoAwesome, "Phiên âm bằng AI")
                    }
                    IconButton(onClick = { editing = listOf("", "", "") }) { Icon(Icons.Filled.Add, "Thêm từ") }
                    IconButton(
                        onClick = viewModel::scan,
                        enabled = !s.scanning,
                    ) { Icon(Icons.Filled.Refresh, "Quét lại sách") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        val aiTask by viewModel.aiTask.collectAsStateWithLifecycle()
        Column(Modifier.padding(padding).fillMaxSize()) {
            aiTask?.let { AiProgressBar(it) }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item {
                    Text(
                        "Cách đọc đặt ở đây chỉ dùng cho cuốn sách này (tên nhân vật, địa danh, từ nước ngoài) " +
                            "và được ưu tiên hơn từ điển chung trong Cài đặt.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextField(
                        value = s.query,
                        onValueChange = viewModel::setQuery,
                        placeholder = { Text("Tìm từ…") },
                        leadingIcon = { Icon(Icons.Filled.Search, null) },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        colors =
                            TextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    )
                    s.message?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("Tự phiên âm sách mới bằng AI", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (s.ai.configured) {
                                    "Lần đầu mở sách, từ nước ngoài được gửi tới ${s.ai.model} để phiên âm. Bấm ✦ để phiên âm ngay."
                                } else {
                                    "Cần khoá API OpenRouter: Cá nhân › Trợ lý AI."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = s.ai.autoTransliterate, onCheckedChange = viewModel::setAutoTransliterate)
                    }
                }
                item { Section("Cách đọc riêng của sách (${s.entries.size})") }
                if (entries.isEmpty()) {
                    item {
                        Text(
                            "Chưa có. Chọn một từ ở danh sách bên dưới hoặc bấm + để thêm.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(entries, key = { "own-" + it.term }) { e ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                editing =
                                    listOf(
                                        e.term,
                                        e.spoken,
                                        "",
                                    )
                            }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(e.term, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                "→ ${e.spoken}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        IconButton(onClick = { viewModel.speak(e.term) }, enabled = !s.previewing) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, "Nghe")
                        }
                        TextButton(onClick = { viewModel.delete(e.term) }) { Text("Xoá") }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                item {
                    Section("Từ nước ngoài và chữ viết tắt" + if (s.scanned) " (${s.found.size})" else "")
                    if (s.scanning) {
                        LinearProgressIndicator(
                            progress = { s.progress },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        )
                        Text(
                            "Đang quét sách… ${(s.progress * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else if (s.scanned && s.found.isEmpty()) {
                        Text(
                            "Không thấy từ nước ngoài hay chữ viết tắt nào.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                items(found, key = { "found-" + it.term.term }) { f ->
                    val own = defined[PronunciationDictionary.key(f.term.term)]
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { editing = listOf(f.term.term, own?.spoken ?: f.autoReading, f.term.example) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    f.term.term,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    "  ×${f.term.count}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (own != null) {
                                    Icon(
                                        Icons.Filled.CheckCircle,
                                        "Đã đặt",
                                        tint = SachNoiColors.Done,
                                        modifier = Modifier.padding(start = 6.dp).size(16.dp),
                                    )
                                }
                            }
                            Text(
                                if (own != null) "đọc là: ${own.spoken}" else "app đọc: ${f.autoReading}",
                                style = MaterialTheme.typography.bodySmall,
                                color =
                                    if (own !=
                                        null
                                    ) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                            )
                        }
                        IconButton(onClick = { viewModel.speak(f.term.term) }, enabled = !s.previewing) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, "Nghe")
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }

    if (s.showAiForm) {
        AlertDialog(
            onDismissRequest = { viewModel.showAiForm(false) },
            title = { Text("Cần khoá OpenRouter") },
            text = {
                Text(
                    "Phiên âm bằng AI dùng model miễn phí của OpenRouter. Nhập khoá và chọn model trong Cài đặt AI.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.showAiForm(false)
                    onOpenAiSettings()
                }) { Text("Mở cài đặt AI") }
            },
            dismissButton = { TextButton(onClick = { viewModel.showAiForm(false) }) { Text("Huỷ") } },
        )
    }

    editing?.let { (term, spoken, example) ->
        EditTermDialog(
            initialTerm = term,
            initialSpoken = spoken,
            example = example,
            previewing = s.previewing,
            onPreview = viewModel::speak,
            onDismiss = { editing = null },
            onSave = { t, sp ->
                viewModel.save(t, sp)
                editing = null
            },
        )
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
}

@Composable
private fun EditTermDialog(
    initialTerm: String,
    initialSpoken: String,
    example: String,
    previewing: Boolean,
    onPreview: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var term by rememberSaveable { mutableStateOf(initialTerm) }
    var spoken by rememberSaveable { mutableStateOf(initialSpoken) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialTerm.isEmpty()) "Thêm từ" else "Cách đọc “$initialTerm”") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (initialTerm.isEmpty()) {
                    OutlinedTextField(term, { term = it }, label = { Text("Chữ trong sách") }, singleLine = true)
                }
                OutlinedTextField(
                    spoken,
                    { spoken = it },
                    label = { Text("Đọc là (viết như tiếng Việt)") },
                    singleLine = true,
                )
                if (example.isNotBlank()) {
                    Text(
                        "Ví dụ: “$example”",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = { onPreview(spoken) }, enabled = spoken.isNotBlank() && !previewing) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, null)
                    Text(" Nghe thử")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(term, spoken) },
                enabled =
                    term.isNotBlank() && spoken.isNotBlank(),
            ) { Text("Lưu") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } },
    )
}
