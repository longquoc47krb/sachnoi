package app.sachnoi.feature.reader

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import app.sachnoi.core.data.ReaderSettingsRepository
import app.sachnoi.core.model.ReaderPrefs
import app.sachnoi.core.model.ReaderTheme
import app.sachnoi.core.model.ReadingPosition
import app.sachnoi.core.model.TocEntry
import app.sachnoi.feature.player.SleepTimer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Colors of the reading area; independent of the app theme so Sepia works everywhere. */
private data class ReaderColors(
    val background: Color,
    val text: Color,
    val highlight: Color,
)

@Composable
private fun readerColors(theme: ReaderTheme): ReaderColors {
    val dark = theme == ReaderTheme.DARK || (theme == ReaderTheme.SYSTEM && isSystemInDarkTheme())
    return when {
        theme == ReaderTheme.SEPIA -> ReaderColors(Color(0xFFF4ECD8), Color(0xFF4A3B2A), Color(0xFFE6CF9C))
        dark -> ReaderColors(Color(0xFF121418), Color(0xFFDDE1E6), Color(0xFF2F4A6B))
        else -> ReaderColors(Color(0xFFFFFFFF), Color(0xFF1B1C1F), Color(0xFFDCE6FA))
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    var sheet by rememberSaveable { mutableStateOf(Sheet.NONE) }
    val colors = readerColors(state.readerPrefs.theme)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(state.bookTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹") } },
                actions = {
                    TextButton(onClick = { sheet = Sheet.CHAPTERS }) { Text("Mục lục") }
                    TextButton(
                        onClick = {
                            viewModel.addBookmark()
                            scope.launch { snackbar.showSnackbar("Đã đánh dấu câu đang đọc") }
                        },
                        enabled = state.sentences.isNotEmpty(),
                    ) { Text("Đánh dấu") }
                    TextButton(onClick = { sheet = Sheet.DISPLAY }) { Text("Aa") }
                },
            )
        },
        bottomBar = { PlayerBar(state, viewModel, onSleep = { sheet = Sheet.SLEEP }) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().background(colors.background)) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            ChapterNav(state, viewModel, colors)
            state.message?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            }
            ChapterText(state, colors, onTapSentence = viewModel::playFrom)
        }
    }

    when (sheet) {
        Sheet.DISPLAY ->
            ModalBottomSheet(onDismissRequest = { sheet = Sheet.NONE }) {
                DisplaySettings(state.readerPrefs, viewModel::updateReaderPrefs)
            }
        Sheet.CHAPTERS ->
            ModalBottomSheet(onDismissRequest = { sheet = Sheet.NONE }) {
                ContentsSheet(
                    state = state,
                    onJump = {
                        viewModel.jumpTo(it)
                        sheet = Sheet.NONE
                    },
                    onDeleteBookmark = viewModel::deleteBookmark,
                )
            }
        Sheet.SLEEP ->
            ModalBottomSheet(onDismissRequest = { sheet = Sheet.NONE }) {
                SleepOptions(state.sleep) {
                    viewModel.setSleepTimer(it)
                    sheet = Sheet.NONE
                }
            }
        Sheet.NONE -> Unit
    }
}

private enum class Sheet { NONE, DISPLAY, CHAPTERS, SLEEP }

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun ChapterNav(
    state: ReaderUiState,
    viewModel: ReaderViewModel,
    colors: ReaderColors,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
        TextButton(
            onClick = { viewModel.loadChapter(state.chapterIndex - 1) },
            enabled = state.chapterIndex > 0,
        ) { Text("◀") }
        Text(
            state.chapterTitles.getOrNull(state.chapterIndex).orEmpty(),
            color = colors.text,
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = { viewModel.loadChapter(state.chapterIndex + 1) },
            enabled = state.chapterIndex < state.chapterTitles.lastIndex,
        ) { Text("▶") }
    }
}

/**
 * The chapter as paragraphs. Each sentence is a clickable span (tap to read from it); the
 * sentence being read is highlighted and kept in view while playing.
 */
@Composable
private fun ChapterText(
    state: ReaderUiState,
    colors: ReaderColors,
    onTapSentence: (Int) -> Unit,
) {
    val listState = rememberLazyListState()
    val prefs = state.readerPrefs
    val starts = state.paragraphStarts
    val currentParagraph =
        remember(state.currentSentence, starts) {
            if (state.currentSentence < 0) -1 else starts.indexOfLast { it <= state.currentSentence }
        }
    LaunchedEffect(currentParagraph, state.chapterIndex) {
        if (currentParagraph < 0) return@LaunchedEffect
        val visible = listState.layoutInfo.visibleItemsInfo.map { it.index }
        val fullyVisible = visible.drop(1).dropLast(1)
        if (currentParagraph !in fullyVisible) {
            if (state.isPlaying ||
                visible.isEmpty()
            ) {
                listState.animateScrollToItem(currentParagraph)
            } else {
                listState.scrollToItem(currentParagraph)
            }
        }
    }
    val textStyle =
        TextStyle(
            color = colors.text,
            fontSize = prefs.fontSizeSp.sp,
            lineHeight = (prefs.fontSizeSp * prefs.lineSpacing).sp,
            fontFamily = if (prefs.serif) FontFamily.Serif else FontFamily.SansSerif,
        )
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy((prefs.fontSizeSp * 0.8f).dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(starts, key = { p, _ -> "${state.chapterIndex}/$p" }) { p, start ->
            val end = starts.getOrNull(p + 1) ?: state.sentences.size
            val highlighted = state.currentSentence.takeIf { it in start until end }
            val paragraph =
                remember(state.sentences, start, end, highlighted, colors) {
                    paragraphText(state.sentences, start, end, highlighted, colors, onTapSentence)
                }
            Text(paragraph, style = textStyle)
        }
    }
}

private fun paragraphText(
    sentences: List<String>,
    start: Int,
    end: Int,
    highlighted: Int?,
    colors: ReaderColors,
    onTap: (Int) -> Unit,
): AnnotatedString =
    buildAnnotatedString {
        val plain = TextLinkStyles(style = SpanStyle(color = colors.text, textDecoration = TextDecoration.None))
        for (i in start until end) {
            if (i > start) append(' ')
            withLink(LinkAnnotation.Clickable(tag = "s$i", styles = plain) { onTap(i) }) {
                if (i == highlighted) {
                    withStyle(SpanStyle(background = colors.highlight)) { append(sentences[i]) }
                } else {
                    append(sentences[i])
                }
            }
        }
    }

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun PlayerBar(
    state: ReaderUiState,
    viewModel: ReaderViewModel,
    onSleep: () -> Unit,
) {
    BottomAppBar {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        ) {
            OutlinedButton(onClick = { viewModel.previous() }) { Text("⏮") }
            Button(onClick = viewModel::togglePlay, enabled = state.sentences.isNotEmpty()) {
                Text(if (state.isPlaying) "Tạm dừng" else "Đọc")
            }
            OutlinedButton(onClick = { viewModel.next() }) { Text("⏭") }
            TextButton(onClick = viewModel::cycleSpeed) { Text("${"%.1f".format(state.speed)}x") }
            TextButton(onClick = onSleep, modifier = Modifier.weight(1f)) {
                Text(sleepLabel(state.sleep), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** "Hẹn giờ", "⏾ 23 phút" or "⏾ hết chương"; ticks every 15 s while a timer runs. */
@Composable
private fun sleepLabel(sleep: SleepTimer.State): String {
    val now by produceState(System.currentTimeMillis(), sleep) {
        while (sleep.endsAtMillis != null) {
            value = System.currentTimeMillis()
            delay(TICK_MS)
        }
    }
    val endsAt = sleep.endsAtMillis
    return when {
        sleep.atChapterEnd -> "⏾ hết chương"
        endsAt != null -> "⏾ ${((endsAt - now).coerceAtLeast(0) / MINUTE_MS + 1)} phút"
        else -> "Hẹn giờ"
    }
}

private const val TICK_MS = 15_000L
private const val MINUTE_MS = 60_000L

@Composable
private fun SleepOptions(
    current: SleepTimer.State,
    onSelect: (Int) -> Unit,
) {
    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
        Text("Hẹn giờ tắt", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
        val options =
            listOf(
                15 to "Sau 15 phút",
                30 to "Sau 30 phút",
                45 to "Sau 45 phút",
                60 to "Sau 1 giờ",
                SleepTimer.END_OF_CHAPTER to "Hết chương này",
            )
        options.forEach { (minutes, label) ->
            Text(label, modifier = Modifier.fillMaxWidth().clickable { onSelect(minutes) }.padding(vertical = 12.dp))
        }
        if (current.active) {
            TextButton(onClick = { onSelect(SleepTimer.OFF) }) { Text("Tắt hẹn giờ") }
        }
    }
}

@Composable
private fun ContentsSheet(
    state: ReaderUiState,
    onJump: (ReadingPosition) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(0) }
    Column {
        PrimaryTabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Mục lục") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Đánh dấu (${state.bookmarks.size})") })
        }
        if (tab == 0) TocList(state, onJump) else BookmarkList(state, onJump, onDeleteBookmark)
    }
}

@Composable
private fun TocList(
    state: ReaderUiState,
    onJump: (ReadingPosition) -> Unit,
) {
    // The book's TOC when it has one (nested); otherwise one row per chapter.
    val entries = state.toc.ifEmpty { state.chapterTitles.mapIndexed { i, t -> TocEntry(t, i) } }
    val current = entries.indexOfLast { it.chapterIndex <= state.chapterIndex }.coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (current - 3).coerceAtLeast(0))
    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
        itemsIndexed(entries) { i, entry ->
            Text(
                entry.title,
                style = if (i == current) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyLarge,
                color = if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable { onJump(ReadingPosition(entry.chapterIndex, 0)) }
                        .padding(start = (20 + 16 * entry.depth).dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
            )
        }
    }
}

@Composable
private fun BookmarkList(
    state: ReaderUiState,
    onJump: (ReadingPosition) -> Unit,
    onDelete: (Long) -> Unit,
) {
    if (state.bookmarks.isEmpty()) {
        Text(
            "Chưa có đánh dấu. Bấm “Đánh dấu” khi đang đọc để lưu câu hiện tại.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(20.dp),
        )
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        itemsIndexed(state.bookmarks, key = { _, b -> b.id }) { _, b ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            onJump(
                                b.position,
                            )
                        }.padding(start = 20.dp, top = 8.dp, bottom = 8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        state.chapterTitles.getOrNull(b.position.chapterIndex) ?: "Phần ${b.position.chapterIndex + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        b.excerpt,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(onClick = { onDelete(b.id) }) { Text("✕") }
            }
        }
    }
}

@Composable
private fun DisplaySettings(
    prefs: ReaderPrefs,
    update: ((ReaderPrefs) -> ReaderPrefs) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Hiển thị", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Cỡ chữ", modifier = Modifier.weight(1f))
            OutlinedButton(
                onClick = { update { it.copy(fontSizeSp = it.fontSizeSp - 1) } },
                enabled = prefs.fontSizeSp > ReaderSettingsRepository.MIN_FONT_SP,
            ) { Text("A−") }
            Text("${prefs.fontSizeSp}", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(
                onClick = { update { it.copy(fontSizeSp = it.fontSizeSp + 1) } },
                enabled = prefs.fontSizeSp < ReaderSettingsRepository.MAX_FONT_SP,
            ) { Text("A+") }
        }
        ChipRow(
            "Font",
            listOf(true to "Có chân", false to "Không chân"),
            prefs.serif,
        ) { v -> update { it.copy(serif = v) } }
        ChipRow("Giãn dòng", listOf(1.3f to "Hẹp", 1.5f to "Vừa", 1.8f to "Rộng"), prefs.lineSpacing) { v ->
            update { it.copy(lineSpacing = v) }
        }
        ChipRow(
            "Nền",
            listOf(
                ReaderTheme.SYSTEM to "Theo máy",
                ReaderTheme.LIGHT to "Sáng",
                ReaderTheme.DARK to "Tối",
                ReaderTheme.SEPIA to "Sepia",
            ),
            prefs.theme,
        ) { v -> update { it.copy(theme = v) } }
    }
}

@Composable
private fun <T> ChipRow(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, text) ->
                FilterChip(selected = value == selected, onClick = { onSelect(value) }, label = { Text(text) })
            }
        }
    }
}
