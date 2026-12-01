package app.sachnoi.feature.reader

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.sachnoi.core.data.HeadingReviewItem
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.core.data.PronunciationRepository
import app.sachnoi.feature.player.VoicePreview
import app.sachnoi.text.normalizer.HeadingConfidence
import app.sachnoi.text.normalizer.HeadingDecision
import app.sachnoi.text.normalizer.HeadingLayout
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
import javax.inject.Inject

data class HeadingReviewState(
    val loading: Boolean = false,
    val items: List<HeadingReviewItem> = emptyList(),
    /** The item being read aloud ("Nghe thử"). */
    val previewing: HeadingReviewItem? = null,
    val message: String? = null,
)

/** "Kiểm tra tiêu đề": every capital heading the app was unsure about, and the reader's decisions. */
@HiltViewModel
class HeadingReviewViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val library: LibraryRepository,
        private val settings: PlaybackSettingsRepository,
        private val pronunciations: PronunciationRepository,
        savedState: SavedStateHandle,
    ) : ViewModel() {
        private val bookId: String = checkNotNull(savedState["bookId"]) { "bookId missing" }
        private val _state = MutableStateFlow(HeadingReviewState())
        val state: StateFlow<HeadingReviewState> = _state.asStateFlow()
        private var preview: Job? = null

        fun load() {
            viewModelScope.launch {
                _state.update { it.copy(loading = true, message = null) }
                val items =
                    try {
                        library.headingReview(bookId)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        _state.update { it.copy(message = "Không quét được sách: ${e.message}") }
                        emptyList()
                    }
                _state.update { it.copy(loading = false, items = items) }
            }
        }

        /** Saves [decision] for [item] (null: back to automatic); the chapter is laid out again. */
        fun decide(
            item: HeadingReviewItem,
            decision: HeadingDecision?,
        ) {
            _state.update { s -> s.copy(items = s.items.map { if (it === item) it.copy(decision = decision) else it }) }
            viewModelScope.launch { library.setHeadingDecision(bookId, item.chapter, item.line, decision) }
        }

        /** Reads [item] as it would be read with [decision] (or as it is now). */
        fun preview(
            item: HeadingReviewItem,
            decision: HeadingDecision? = item.decision,
        ) {
            preview?.cancel()
            preview =
                viewModelScope.launch {
                    _state.update { it.copy(previewing = item) }
                    try {
                        val pieces = previewPieces(item, decision)
                        val p = settings.prefs.first()
                        VoicePreview.play(
                            context,
                            p.voiceId,
                            p.speedFor(bookId),
                            p.pitch,
                            pieces.joinToString("\n") { it.first },
                            pronunciations.dictionary.first(),
                            expressiveness = p.expressiveness,
                            vietnamizeEnglish = p.vietnamizeEnglish,
                            englishPhonemes = p.englishPhonemes,
                            volume = p.volume,
                            pauses = p.pauses,
                            normalize = p.normalizeText,
                            headingLines = pieces.indices.filter { pieces[it].second }.toSet(),
                        )
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        _state.update { it.copy(message = "Không đọc thử được: ${e.message}") }
                    } finally {
                        _state.update { it.copy(previewing = null) }
                    }
                }
        }

        fun stopPreview() {
            preview?.cancel()
            _state.update { it.copy(previewing = null) }
        }

        override fun onCleared() {
            preview?.cancel()
        }

        /** The line as it would be laid out, its paragraph cut after its first sentences (enough to hear). */
        private fun previewPieces(
            item: HeadingReviewItem,
            decision: HeadingDecision?,
        ): List<Pair<String, Boolean>> =
            HeadingLayout
                .piecesOf(item.line, autoSplit = !item.edited, decision = decision ?: proposal(item))
                .map { (text, heading) -> (if (heading) text else firstSentences(text)) to heading }
    }

/** What "Là tiêu đề" saves for [item]: the heading the app found (or the whole line). */
internal fun proposal(item: HeadingReviewItem): HeadingDecision {
    val m = item.match
    return if (m != null &&
        m.glued
    ) {
        HeadingDecision(0, m.headEnd, heading = true)
    } else {
        HeadingDecision(0, item.line.length, true)
    }
}

private const val PREVIEW_CHARS = 160

private fun firstSentences(text: String): String {
    if (text.length <= PREVIEW_CHARS) return text
    val end = Regex("""[.!?…](\s|$)""").find(text, PREVIEW_CHARS / 2)?.range?.first ?: return text.take(PREVIEW_CHARS)
    return text.substring(0, end + 1)
}

private enum class ReviewFilter(
    val label: String,
) {
    CHECK("Cần xem"),
    AUTO("Đã tự tách"),
    DECIDED("Đã quyết định"),
}

private fun filterOf(item: HeadingReviewItem): ReviewFilter =
    when {
        item.decision != null -> ReviewFilter.DECIDED
        item.applied -> ReviewFilter.AUTO
        else -> ReviewFilter.CHECK
    }

/**
 * The review sheet. [onBeforePreview] pauses the book so the two voices do not overlap.
 */
@Composable
internal fun HeadingReviewSheet(
    chapterTitles: List<String>,
    onBeforePreview: () -> Unit,
    viewModel: HeadingReviewViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.load() }
    var filter by remember { mutableStateOf(ReviewFilter.CHECK) }
    var editing by remember { mutableStateOf<HeadingReviewItem?>(null) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        Text("Kiểm tra tiêu đề", style = MaterialTheme.typography.titleLarge)
        Text(
            "Tiêu đề viết hoa được tách khỏi đoạn văn và đọc với khoảng nghỉ riêng. Chỉ những chỗ chắc chắn mới " +
                "tự tách; chỗ chưa chắc ở mục \"Cần xem\". Không chữ nào bị thêm, bớt hay sửa.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.padding(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReviewFilter.entries.forEach { f ->
                val count = s.items.count { filterOf(it) == f }
                FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text("${f.label} ($count)") })
            }
        }
        if (s.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
        s.message?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
        val shown = s.items.filter { filterOf(it) == filter }
        if (!s.loading && shown.isEmpty()) {
            Text(
                when (filter) {
                    ReviewFilter.CHECK -> "Không có tiêu đề nào cần xem."
                    ReviewFilter.AUTO -> "Chưa có tiêu đề nào được tự tách."
                    ReviewFilter.DECIDED -> "Bạn chưa quyết định tiêu đề nào."
                },
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        }
        LazyColumn(Modifier.heightIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(shown, key = { "${it.chapter}:${it.line.hashCode()}:${it.line.length}" }) { item ->
                ReviewCard(
                    item = item,
                    chapterTitle = chapterTitles.getOrNull(item.chapter),
                    previewing = s.previewing === item,
                    onDecide = { viewModel.decide(item, it) },
                    onEdit = { editing = item },
                    onPreview = {
                        if (s.previewing === item) {
                            viewModel.stopPreview()
                        } else {
                            onBeforePreview()
                            viewModel.preview(item)
                        }
                    },
                )
                HorizontalDivider()
            }
        }
    }
    editing?.let { item ->
        RangeEditor(
            item = item,
            onDismiss = { editing = null },
            onPreview = { d ->
                onBeforePreview()
                viewModel.preview(item, d)
            },
            onSave = { d ->
                viewModel.decide(item, d)
                editing = null
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewCard(
    item: HeadingReviewItem,
    chapterTitle: String?,
    previewing: Boolean,
    onDecide: (HeadingDecision?) -> Unit,
    onEdit: () -> Unit,
    onPreview: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val glued = item.match?.glued != false
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Chương ${item.chapter + 1}" + (chapterTitle?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            item.match?.let { ConfidenceTag(it.confidence) }
        }
        Text(statusOf(item), style = MaterialTheme.typography.labelSmall, color = colors.primary)
        Spacer(Modifier.padding(2.dp))
        LayoutPreview(item, item.decision ?: if (item.applied) null else proposal(item))
        item.match
            ?.reasons
            ?.takeIf { it.isNotEmpty() && item.decision == null }
            ?.let {
                Text(
                    "Chưa chắc vì: " + it.joinToString("; "),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
            if (!item.applied) TextButton(onClick = { onDecide(proposal(item)) }) { Text("Là tiêu đề") }
            if (item.applied) {
                TextButton(onClick = { onDecide(HeadingDecision.NONE) }) {
                    Text(if (glued) "Gộp lại một đoạn" else "Không phải tiêu đề")
                }
            }
            TextButton(onClick = onEdit) { Text("Chỉnh…") }
            TextButton(onClick = onPreview) { Text(if (previewing) "Dừng" else "Nghe thử") }
            if (item.decision != null) TextButton(onClick = { onDecide(null) }) { Text("Để tự động") }
        }
    }
}

private fun statusOf(item: HeadingReviewItem): String =
    when {
        item.decision?.heading == true -> "Bạn đã xác nhận là tiêu đề"
        item.decision != null -> "Bạn đã giữ nguyên thành một đoạn"
        item.applied -> "Đã tự tách (độ tin cậy cao)"
        item.edited && item.match?.confidence == HeadingConfidence.HIGH ->
            "Đề xuất (chương đã sửa tay nên không tự tách)"
        else -> "Đề xuất — văn bản đang được giữ nguyên"
    }

@Composable
private fun ConfidenceTag(confidence: HeadingConfidence) {
    val (label, color) =
        when (confidence) {
            HeadingConfidence.HIGH -> "Tin cậy cao" to Color(0xFF2E7D32)
            HeadingConfidence.MEDIUM -> "Trung bình" to Color(0xFFB26A00)
            HeadingConfidence.LOW -> "Thấp" to Color(0xFF9E9E9E)
        }
    Text(
        label,
        style = MaterialTheme.typography.labelSmall,
        color = Color.White,
        modifier =
            Modifier
                .clip(
                    RoundedCornerShape(6.dp),
                ).background(color)
                .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** The line laid out with [decision] (null: as it is now): headings bold on their own lines. */
@Composable
private fun LayoutPreview(
    item: HeadingReviewItem,
    decision: HeadingDecision?,
) {
    val pieces = HeadingLayout.piecesOf(item.line, autoSplit = !item.edited, decision = decision)
    val accent = MaterialTheme.colorScheme.primary
    Text(
        buildAnnotatedString {
            pieces.forEachIndexed { i, (text, heading) ->
                if (i > 0) append("\n")
                if (heading) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accent)) { append(text) }
                } else {
                    append(text.take(PREVIEW_CHARS) + if (text.length > PREVIEW_CHARS) "…" else "")
                }
            }
        },
        style = MaterialTheme.typography.bodyMedium,
    )
}

/**
 * "Chỉnh…": tap the first and the last word of the heading; the line is cut around them (on the
 * spaces between words only), or kept as one paragraph.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RangeEditor(
    item: HeadingReviewItem,
    onDismiss: () -> Unit,
    onPreview: (HeadingDecision) -> Unit,
    onSave: (HeadingDecision?) -> Unit,
) {
    val words = remember(item.line) { Regex("""\S+""").findAll(item.line).map { it.range }.toList() }
    val initial = item.decision?.takeIf { it.heading } ?: proposal(item)
    var first by remember { mutableStateOf(words.indexOfFirst { it.first >= initial.start }.coerceAtLeast(0)) }
    var last by remember { mutableStateOf(words.indexOfLast { it.last < initial.end }.coerceAtLeast(first)) }
    var picking by remember { mutableStateOf(false) }
    val decision = HeadingDecision(words[first].first, words[last].last + 1, heading = true)
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chỉnh tiêu đề") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    if (picking) "Chạm vào từ CUỐI của tiêu đề." else "Chạm vào từ ĐẦU của tiêu đề, rồi từ cuối.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                Spacer(Modifier.padding(4.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    words.forEachIndexed { i, range ->
                        val selected = i in first..last
                        Text(
                            item.line.substring(range),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (selected) colors.onPrimary else colors.onSurface,
                            modifier =
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (selected) colors.primary else colors.surfaceVariant)
                                    .clickable {
                                        if (!picking) {
                                            first = i
                                            last = i
                                            picking = true
                                        } else {
                                            if (i < first) first = i else last = i
                                            picking = false
                                        }
                                    }.padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                }
                Spacer(Modifier.padding(6.dp))
                Text("Sẽ đọc thành:", style = MaterialTheme.typography.labelMedium)
                LayoutPreview(item, decision)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(decision) }) { Text("Lưu") } },
        dismissButton = {
            Row {
                TextButton(onClick = { onSave(HeadingDecision.NONE) }) { Text("Gộp một đoạn") }
                TextButton(onClick = { onPreview(decision) }) { Text("Nghe") }
                Spacer(Modifier.width(4.dp))
                TextButton(onClick = onDismiss) { Text("Huỷ") }
            }
        },
    )
}
