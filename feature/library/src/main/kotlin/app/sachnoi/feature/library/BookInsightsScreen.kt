package app.sachnoi.feature.library

import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.core.data.PronunciationRepository
import app.sachnoi.core.data.ai.AiErrors
import app.sachnoi.core.data.ai.BookInsights
import app.sachnoi.core.data.ai.BookOverview
import app.sachnoi.core.data.ai.ChapterInsight
import app.sachnoi.core.data.ai.InsightCharacter
import app.sachnoi.core.data.ai.InsightRun
import app.sachnoi.core.data.ai.OpenRouterClient
import app.sachnoi.core.designsystem.SoftCard
import app.sachnoi.feature.player.VoicePreview
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject

data class InsightChapter(
    val index: Int,
    val title: String,
    val insight: ChapterInsight?,
)

data class BookInsightsState(
    val loading: Boolean = true,
    val title: String = "",
    val authors: List<String> = emptyList(),
    val chapters: List<InsightChapter> = emptyList(),
    val overview: BookOverview? = null,
    val run: InsightRun? = null,
    val configured: Boolean = false,
    /** When the daily free AI quota resets, while it is used up. */
    val quotaUntil: Long? = null,
    val overviewRunning: Boolean = false,
    val overviewError: String? = null,
    /** What the voice is reading now ("overview" or "chapter/part"), or null. */
    val speaking: String? = null,
    val speakError: String? = null,
) {
    val analyzed: Int get() = chapters.count { it.insight != null }

    /** Chapters without an analysis, or whose analysis no longer fits their text. */
    val todo: List<Int> get() = chapters.filter { it.insight == null || it.insight.stale }.map { it.index }
}

/** "Phân tích sách bằng AI" of one book (see [BookInsights]). */
@HiltViewModel
class BookInsightsViewModel
    @Inject
    constructor(
        private val library: LibraryRepository,
        private val insights: BookInsights,
        private val ai: OpenRouterClient,
        private val settings: PlaybackSettingsRepository,
        private val pronunciations: PronunciationRepository,
        @param:ApplicationContext private val context: Context,
        savedState: SavedStateHandle,
    ) : ViewModel() {
        private var speech: Job? = null

        val bookId: String = checkNotNull(savedState["bookId"]) { "bookId missing" }
        private val _state = MutableStateFlow(BookInsightsState())
        val state: StateFlow<BookInsightsState> = _state.asStateFlow()

        init {
            viewModelScope.launch { insights.changed.collect { reload() } }
            viewModelScope.launch { insights.runs.collect { r -> _state.update { it.copy(run = r[bookId]) } } }
            viewModelScope.launch { ai.settings.collect { s -> _state.update { it.copy(configured = s.configured) } } }
        }

        /** Reads the book and every saved analysis (from the phone; nothing is sent). */
        fun reload() {
            viewModelScope.launch {
                val book = library.book(bookId) ?: return@launch
                val titles = library.chapterTitles(bookId)
                val chapters =
                    (0 until book.chapterCount).map { c ->
                        InsightChapter(
                            c,
                            titles.getOrNull(c)?.takeIf { it.isNotBlank() } ?: "Chương ${c + 1}",
                            insights.saved(bookId, c),
                        )
                    }
                _state.update {
                    it.copy(
                        loading = false,
                        title = book.title,
                        authors = book.authors,
                        chapters = chapters,
                        overview = insights.overview(bookId),
                        quotaUntil = ai.quotaUntil(),
                    )
                }
            }
        }

        /** Reads [text] with the voice the reader uses for books; pressing the same [key] again stops it. */
        fun speak(
            key: String,
            text: String,
        ) {
            val wasThis = _state.value.speaking == key
            speech?.cancel()
            if (wasThis || text.isBlank()) {
                _state.update { it.copy(speaking = null) }
                return
            }
            speech =
                viewModelScope.launch {
                    _state.update { it.copy(speaking = key, speakError = null) }
                    try {
                        val p = settings.prefs.first()
                        VoicePreview.play(
                            context,
                            p.voiceId,
                            p.speed,
                            p.pitch,
                            text,
                            pronunciations.dictionaryFor(bookId).first(),
                            expressiveness = p.expressiveness,
                            vietnamizeEnglish = p.vietnamizeEnglish,
                            englishPhonemes = p.englishPhonemes,
                            volume = p.volume,
                            pauses = p.pauses,
                            normalize = p.normalizeText,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        _state.update { it.copy(speakError = "Không đọc được: ${e.message ?: e.javaClass.simpleName}") }
                    } finally {
                        _state.update { if (it.speaking == key) it.copy(speaking = null) else it }
                    }
                }
        }

        fun analyze(chapter: Int) = insights.analyzeAll(bookId, listOf(chapter))

        fun analyzeRemaining() = insights.analyzeAll(bookId, _state.value.todo)

        fun stop() = insights.stop(bookId)

        fun summarizeBook() {
            if (_state.value.overviewRunning) return
            viewModelScope.launch {
                _state.update { it.copy(overviewRunning = true, overviewError = null) }
                try {
                    insights.summarizeBook(bookId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _state.update { it.copy(overviewError = e.message ?: e.javaClass.simpleName) }
                } finally {
                    _state.update { it.copy(overviewRunning = false, quotaUntil = ai.quotaUntil()) }
                }
            }
        }
    }

@Composable
fun BookInsightsScreen(
    onOpenAiSettings: () -> Unit,
    onRead: (bookId: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BookInsightsViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.reload() }
    val run = s.run
    val busy = run?.running == true || s.overviewRunning
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(s.title, style = MaterialTheme.typography.titleLarge)
                if (s.authors.isNotEmpty()) {
                    Text(
                        s.authors.joinToString(", "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "AI đọc từng chương rồi viết tóm tắt, phân tích và cảm nghĩ. Chữ của chương được gửi tới " +
                        "model miễn phí qua OpenRouter (cần mạng và khoá API). Kết quả lưu trên máy, xem lại không tốn lượt.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                TextButton(onClick = { onRead(viewModel.bookId) }) { Text("Mở sách để đọc") }
            }
        }
        if (!s.configured) {
            item {
                SoftCard(padding = 16.dp) {
                    Text("Chưa có khoá OpenRouter. Nhập khoá và chọn model miễn phí trong Cài đặt AI.")
                    Button(
                        onClick = onOpenAiSettings,
                        modifier = Modifier.padding(top = 8.dp),
                    ) { Text("Mở cài đặt AI") }
                }
            }
        }
        item {
            RunPanel(s, busy, viewModel)
        }
        item {
            OverviewCard(s, busy, viewModel)
        }
        if (!s.loading && s.chapters.isEmpty()) {
            item { Text("Sách chưa có chương nào để phân tích.") }
        }
        items(s.chapters, key = { it.index }) { c ->
            ChapterCard(
                c,
                speaking = s.speaking,
                onSpeak = viewModel::speak,
                enabled = s.configured && !busy,
                onAnalyze = { viewModel.analyze(c.index) },
                running =
                    run?.chapter == c.index,
            )
        }
    }
}

@Composable
private fun RunPanel(
    s: BookInsightsState,
    busy: Boolean,
    viewModel: BookInsightsViewModel,
) {
    val run = s.run
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Đã phân tích ${s.analyzed}/${s.chapters.size} chương.",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (run?.running == true) {
            val progress = if (run.total > 0) run.done.toFloat() / run.total else 0f
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            Text(
                "Đang phân tích ${run.chapter?.let { "chương ${it + 1}" } ?: ""} (${run.done}/${run.total}). " +
                    "Có thể rời màn hình này; app vẫn chạy tiếp.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = viewModel::stop) { Text("Dừng") }
        } else {
            val todo = s.todo.size
            if (todo > 0) {
                Button(onClick = viewModel::analyzeRemaining, enabled = s.configured && !busy) {
                    Text(if (s.analyzed == 0) "Phân tích cả sách ($todo chương)" else "Phân tích $todo chương còn lại")
                }
                Text(
                    "Mỗi chương tốn khoảng 1 lượt AI (chương rất dài tốn thêm). Hết lượt thì app dừng và giữ lại các chương đã xong.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val quota = s.quotaUntil
        val error = run?.error?.takeIf { run.running.not() }
        when {
            error != null ->
                Text(
                    error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            quota != null ->
                Text(
                    "Đã hết lượt dùng AI miễn phí hôm nay. Dùng lại được lúc ${AiErrors.clock(quota)}.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
        }
    }
}

@Composable
private fun OverviewCard(
    s: BookInsightsState,
    busy: Boolean,
    viewModel: BookInsightsViewModel,
) {
    SoftCard(padding = 16.dp) {
        Text("Tổng quan cả sách", style = MaterialTheme.typography.titleMedium)
        val o = s.overview
        if (o != null) {
            Text(
                "Từ tóm tắt của ${o.chapters}/${s.chapters.size} chương · ${date(o.createdAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Section("Nội dung", o.overview)
            Chips("Chủ đề", o.themes)
            People(o.characters)
            Section("Cảm nghĩ", o.reflection)
            SpeakButton(reading = s.speaking == "overview", label = "Nghe tổng quan") {
                viewModel.speak("overview", InsightSpeech.overview(o, s.title))
            }
        } else {
            Text(
                "Tổng hợp từ tóm tắt các chương đã phân tích (1 lượt AI).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (s.overviewRunning) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        } else {
            val newer = o != null && s.analyzed > o.chapters
            OutlinedButton(
                onClick = viewModel::summarizeBook,
                enabled = s.configured && !busy && s.analyzed > 0,
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Text(
                    when {
                        o == null -> "Tổng hợp cả sách"
                        newer -> "Tổng hợp lại (đã có thêm chương)"
                        else -> "Tổng hợp lại"
                    },
                )
            }
        }
        s.speakError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        s.overviewError?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ChapterCard(
    c: InsightChapter,
    speaking: String?,
    onSpeak: (key: String, text: String) -> Unit,
    enabled: Boolean,
    running: Boolean,
    onAnalyze: () -> Unit,
) {
    var open by rememberSaveable(c.index) { mutableStateOf(false) }
    val insight = c.insight
    SoftCard(Modifier.animateContentSize(), padding = 14.dp) {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = insight != null) { open = !open },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(c.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    when {
                        running -> "Đang phân tích…"
                        insight == null -> "Chưa phân tích"
                        insight.stale -> "Chữ của chương đã đổi từ lúc phân tích"
                        else -> "Đã phân tích · ${date(insight.createdAt)}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color =
                        if (insight?.stale ==
                            true
                        ) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                )
            }
            if (insight != null) Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
        }
        if (insight != null && open) InsightTabs(c, insight, speaking, onSpeak)
        if (insight == null || open || insight.stale) {
            TextButton(onClick = onAnalyze, enabled = enabled && !running) {
                Text(if (insight == null) "Phân tích chương này" else "Phân tích lại (1 lượt AI)")
            }
        }
    }
}

@Composable
private fun InsightTabs(
    c: InsightChapter,
    i: ChapterInsight,
    speaking: String?,
    onSpeak: (key: String, text: String) -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
        SecondaryTabRow(selectedTabIndex = tab) {
            listOf("Tóm tắt", "Phân tích", "Cảm nghĩ").forEachIndexed { n, label ->
                Tab(selected = tab == n, onClick = { tab = n }, text = { Text(label) })
            }
        }
        val part = InsightSpeech.Part.entries[tab.coerceIn(0, 2)]
        SpeakButton(
            reading = speaking == "${c.index}/${part.name}",
            label = "Nghe phần này",
        ) { onSpeak("${c.index}/${part.name}", InsightSpeech.chapter(c.title, i, part)) }
        when (tab) {
            0 -> {
                Section(null, i.summary)
                if (i.keyPoints.isNotEmpty()) {
                    Text("Ý chính", style = MaterialTheme.typography.labelLarge)
                    i.keyPoints.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                }
            }
            1 -> {
                Chips("Chủ đề", i.themes)
                People(i.characters)
                Section("Nhận xét", i.analysis)
            }
            else -> {
                Section(null, i.reflection)
                Text(
                    "Cảm nghĩ do AI viết${i.model?.let { " ($it)" }.orEmpty()}, chỉ để tham khảo.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Section(
    title: String?,
    text: String,
) {
    if (text.isBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(top = 6.dp)) {
        title?.let { Text(it, style = MaterialTheme.typography.labelLarge) }
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Chips(
    title: String,
    items: List<String>,
) {
    if (items.isEmpty()) return
    Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { AssistChip(onClick = {}, label = { Text(it) }) }
    }
}

@Composable
private fun People(characters: List<InsightCharacter>) {
    if (characters.isEmpty()) return
    Text("Nhân vật", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
    characters.forEach { c ->
        Text(
            if (c.role.isBlank()) "• ${c.name}" else "• ${c.name}: ${c.role}",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private fun date(millis: Long): String =
    if (millis <= 0) "" else DateFormat.getDateInstance(DateFormat.SHORT).format(Date(millis))

/** "Nghe" while idle, "Dừng đọc" while the voice is reading this part. */
@Composable
private fun SpeakButton(
    reading: Boolean,
    label: String,
    onClick: () -> Unit,
) {
    TextButton(onClick = onClick) {
        Icon(if (reading) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp, null)
        Text(if (reading) "Dừng đọc" else label, modifier = Modifier.padding(start = 6.dp))
    }
}
