package app.sachnoi.feature.reader

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import app.sachnoi.core.data.ReaderSettingsRepository
import app.sachnoi.core.data.ocr.OcrStatus
import app.sachnoi.core.designsystem.BeVietnamPro
import app.sachnoi.core.designsystem.BookSerif
import app.sachnoi.core.designsystem.SachNoiColors
import app.sachnoi.core.model.BilingualMode
import app.sachnoi.core.model.CheckpointReason
import app.sachnoi.core.data.StoredImage
import app.sachnoi.core.model.ReaderPrefs
import app.sachnoi.core.model.ReadingMode
import app.sachnoi.core.model.ReaderTheme
import app.sachnoi.core.model.ReadingPosition
import app.sachnoi.core.model.TocEntry
import app.sachnoi.feature.player.PrerenderStatus
import app.sachnoi.feature.player.SleepTimer
import app.sachnoi.feature.reader.export.BookExportSheet
import app.sachnoi.feature.reader.quote.QuoteDraft
import app.sachnoi.feature.reader.quote.QuoteEditor
import app.sachnoi.feature.reader.quote.QuoteSource
import app.sachnoi.feature.reader.quote.newQuoteDraft
import app.sachnoi.feature.reader.search.BookSearchSheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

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
        // "Giấy ngà": ivory paper, brown ink.
        theme == ReaderTheme.SEPIA -> ReaderColors(Color(0xFFF3EAD7), Color(0xFF45372A), Color(0xFFE9D3AE))
        dark -> ReaderColors(SachNoiColors.Night, Color(0xFFE4DED5), Color(0xFF4A2D18))
        // "Sáng": the app's cream paper.
        else -> ReaderColors(SachNoiColors.Paper, SachNoiColors.Ink, SachNoiColors.AccentSoft)
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    onBack: () -> Unit,
    /** Opens this book's dictionary (⋮ › Từ điển). */
    onOpenDictionary: (bookId: String) -> Unit = {},
    /** Opens the OpenRouter settings (key, free model). */
    onOpenAiSettings: () -> Unit = {},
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
    var editing by rememberSaveable { mutableStateOf(false) }
    var quoteDraft by remember { mutableStateOf<QuoteDraft?>(null) }
    // Sentences picked for a quote: a long press starts, tapping another sentence stretches the range.
    var selectAnchor by remember { mutableStateOf<Int?>(null) }
    var selected by remember { mutableStateOf<IntRange?>(null) }
    LaunchedEffect(state.chapterIndex) { selected = null }

    fun startSelecting(sentence: Int) {
        if (sentence !in state.sentences.indices) return
        selectAnchor = sentence
        selected = sentence..sentence
    }

    fun tapSentence(sentence: Int) {
        val anchor = selectAnchor
        if (selected == null || anchor == null) {
            viewModel.playFrom(sentence)
        } else {
            selected = minOf(anchor, sentence)..maxOf(anchor, sentence)
        }
    }

    fun startQuote(range: IntRange) {
        if (range.first !in state.sentences.indices || range.last !in state.sentences.indices) return
        quoteDraft =
            newQuoteDraft(
                bookId = viewModel.bookId,
                source =
                    QuoteSource(
                        state.bookTitle,
                        state.bookAuthor,
                        state.chapterTitles.getOrNull(state.chapterIndex).orEmpty(),
                    ),
                chapterIndex = state.chapterIndex,
                sentences = state.sentences,
                range = range,
            )
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) viewModel.onLeave() }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val colors = readerColors(state.readerPrefs.theme)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // Bars hide while reading down the page and come back when scrolling up (or at a tap on a bar's spot).
    var chrome by rememberSaveable { mutableStateOf(true) }
    val hideOnScroll =
        remember {
            object : NestedScrollConnection {
                override fun onPreScroll(
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (available.y <
                        -SCROLL_HIDE_PX
                    ) {
                        chrome = false
                    } else if (available.y > SCROLL_HIDE_PX) {
                        chrome = true
                    }
                    return Offset.Zero
                }
            }
        }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            AnimatedVisibility(chrome, enter = expandVertically(), exit = shrinkVertically()) {
                TopAppBar(
                    title = {},
                    colors =
                        TopAppBarDefaults.topAppBarColors(
                            containerColor = colors.background,
                            navigationIconContentColor = colors.text,
                            actionIconContentColor = colors.text,
                        ),
                    navigationIcon = {
                        IconButton(
                            onClick = onBack,
                        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") }
                    },
                    actions = {
                        IconButton(
                            onClick = { sheet = Sheet.CHAPTERS },
                        ) { Icon(Icons.AutoMirrored.Filled.List, "Mục lục") }
                        IconButton(
                            onClick = {
                                viewModel.addBookmark()
                                scope.launch { snackbar.showSnackbar("Đã đánh dấu câu đang đọc") }
                            },
                            enabled = state.sentences.isNotEmpty(),
                        ) { Icon(Icons.Outlined.BookmarkBorder, "Đánh dấu") }
                        val otherMode =
                            if (state.readingMode == ReadingMode.AUDIO) ReadingMode.STANDARD else ReadingMode.AUDIO
                        IconButton(onClick = { viewModel.setReadingMode(otherMode) }) {
                            Icon(
                                if (state.readingMode == ReadingMode.AUDIO) {
                                    Icons.Filled.Headphones
                                } else {
                                    Icons.AutoMirrored.Filled.MenuBook
                                },
                                "Đang ở chế độ ${state.readingMode.label}. Chuyển sang ${otherMode.label}",
                            )
                        }
                        TextButton(onClick = { sheet = Sheet.DISPLAY }) {
                            Text("Aa", style = MaterialTheme.typography.titleMedium, color = colors.text)
                        }
                        Box {
                            var menu by remember { mutableStateOf(false) }
                            var textTools by remember { mutableStateOf(false) }
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Thêm") }
                            DropdownMenu(
                                expanded = menu,
                                onDismissRequest = {
                                    menu = false
                                    textTools = false
                                },
                            ) {
                                if (!textTools) {
                                    DropdownMenuItem(text = { Text("Tìm trong sách") }, onClick = {
                                        menu = false
                                        sheet = Sheet.SEARCH
                                    })
                                    DropdownMenuItem(text = { Text("Từ điển") }, onClick = {
                                        menu = false
                                        onOpenDictionary(viewModel.bookId)
                                    })
                                    DropdownMenuItem(text = { Text("Hẹn giờ ngủ") }, onClick = {
                                        menu = false
                                        sheet = Sheet.SLEEP
                                    })
                                    DropdownMenuItem(text = { Text("Kiểm tra tiêu đề") }, onClick = {
                                        menu = false
                                        sheet = Sheet.HEADINGS
                                    })
                                    DropdownMenuItem(text = { Text("Nhạc nền") }, onClick = {
                                        menu = false
                                        sheet = Sheet.MUSIC
                                    })
                                    DropdownMenuItem(text = { Text("Tải trước audio") }, onClick = {
                                        menu = false
                                        sheet = Sheet.PRERENDER
                                    })
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (state.ownSpeed) {
                                                    "Dùng tốc độ chung (đang riêng ${"%.1f".format(state.speed)}x)"
                                                } else {
                                                    "Tốc độ riêng cho sách này"
                                                },
                                            )
                                        },
                                        onClick = {
                                            menu = false
                                            viewModel.toggleOwnSpeed()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Sách song ngữ…") },
                                        onClick = {
                                            menu = false
                                            sheet = Sheet.BILINGUAL
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Tạo trích dẫn") },
                                        enabled = state.sentences.isNotEmpty(),
                                        onClick = {
                                            menu = false
                                            startSelecting(
                                                if (state.currentSentence >= 0) {
                                                    state.currentSentence
                                                } else {
                                                    state.paragraphStarts.getOrNull(state.viewedParagraph) ?: 0
                                                },
                                            )
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Xuất sách (EPUB, Word)") },
                                        onClick = {
                                            menu = false
                                            sheet = Sheet.EXPORT
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Xử lý chữ  ›") },
                                        onClick = { textTools = true },
                                    )
                                } else {
                                    DropdownMenuItem(
                                        text = { Text("‹  Xử lý chữ") },
                                        onClick = { textTools = false },
                                    )
                                    if (state.isPdf) {
                                        DropdownMenuItem(text = { Text("Nhận dạng chữ (OCR)") }, onClick = {
                                            menu = false
                                            textTools = false
                                            sheet = Sheet.OCR
                                        })
                                    }
                                    DropdownMenuItem(
                                        text = { Text("Soát chính tả (AI)") },
                                        enabled = !state.loading && state.sentences.isNotEmpty(),
                                        onClick = {
                                            menu = false
                                            textTools = false
                                            viewModel.openSpellCheck()
                                            sheet = Sheet.SPELL
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Sửa chữ chương này") },
                                        enabled = !state.loading,
                                        onClick = {
                                            menu = false
                                            textTools = false
                                            editing = true
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
            }
        },
        bottomBar = {
            val range = selected
            if (range != null) {
                SelectionBar(
                    count = range.last - range.first + 1,
                    colors = colors,
                    onQuote = {
                        startQuote(range)
                        selected = null
                    },
                    onBookmark = {
                        viewModel.addBookmarkAt(range.first)
                        scope.launch { snackbar.showSnackbar("Đã đánh dấu câu đầu của đoạn chọn") }
                        selected = null
                    },
                    onCancel = { selected = null },
                )
            }
            AnimatedVisibility(chrome && range == null, enter = expandVertically(), exit = shrinkVertically()) {
                PlayerBar(state, viewModel, colors, onBookmark = {
                    viewModel.addBookmark()
                    scope.launch { snackbar.showSnackbar("Đã đánh dấu câu đang đọc") }
                })
            }
        },
        containerColor = colors.background,
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .background(colors.background)
                .nestedScroll(hideOnScroll),
        ) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            val aiTask by viewModel.aiTask.collectAsStateWithLifecycle()
            aiTask?.let { AiProgressBar(it) }
            ChapterNav(state, viewModel, colors)
            OcrBanner(state, viewModel)
            if (state.bilingualDetected && state.bilingualMode == null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Text(
                        "Chương này có hai thứ tiếng.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { sheet = Sheet.BILINGUAL }) { Text("Chọn cách đọc") }
                }
            }
            if (state.chapterEdited) {
                Text(
                    "Chương này đang dùng chữ bạn đã sửa.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            state.message?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            }
            // In normal reading a chapter of pictures is fine as it is: the notice is for listening.
            if (state.noText && state.readingMode == ReadingMode.AUDIO) {
                Text(NO_TEXT_NOTICE, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            }
            ChapterText(
                state,
                colors,
                selection = selected,
                onTapSentence = ::tapSentence,
                onLongPressSentence = ::startSelecting,
                onViewedParagraph = viewModel::onViewedParagraph,
            )
        }
    }

    when (sheet) {
        Sheet.DISPLAY ->
            ModalBottomSheet(onDismissRequest = { sheet = Sheet.NONE }) {
                DisplaySettings(state.readerPrefs, state.readingMode, viewModel::setReadingMode, viewModel::updateReaderPrefs)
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
        Sheet.OCR ->
            ModalBottomSheet(onDismissRequest = { sheet = Sheet.NONE }) {
                OcrOptions(state, viewModel, onDone = { sheet = Sheet.NONE })
            }
        Sheet.PRERENDER ->
            ModalBottomSheet(onDismissRequest = { sheet = Sheet.NONE }) {
                PrerenderOptions(state, viewModel)
            }
        Sheet.SPELL ->
            ModalBottomSheet(onDismissRequest = { sheet = Sheet.NONE }) {
                val spell by viewModel.spell.collectAsStateWithLifecycle()
                SpellCheckSheet(spell, viewModel, onClose = { sheet = Sheet.NONE }, onOpenAiSettings = {
                    sheet = Sheet.NONE
                    onOpenAiSettings()
                })
            }
        Sheet.SEARCH ->
            ModalBottomSheet(onDismissRequest = {
                viewModel.stopSearch()
                sheet = Sheet.NONE
            }) {
                val found by viewModel.searchState.collectAsStateWithLifecycle()
                BookSearchSheet(
                    state = found,
                    chapterTitles = state.chapterTitles,
                    onSearch = viewModel::search,
                    onStop = viewModel::stopSearch,
                    onOpen = { hit ->
                        viewModel.stopSearch()
                        sheet = Sheet.NONE
                        viewModel.playHit(hit)
                    },
                )
            }
        Sheet.BILINGUAL ->
            ModalBottomSheet(onDismissRequest = { sheet = Sheet.NONE }) {
                val translate by viewModel.translate.collectAsStateWithLifecycle()
                LaunchedEffect(Unit) { viewModel.openTranslate() }
                BilingualOptions(
                    state,
                    translate,
                    onTranslate = viewModel::translateChapter,
                    onCancelTranslate = viewModel::cancelTranslate,
                    onOpenAiSettings = {
                        sheet = Sheet.NONE
                        onOpenAiSettings()
                    },
                ) {
                    viewModel.setBilingual(it)
                    sheet = Sheet.NONE
                }
            }
        Sheet.HEADINGS ->
            ModalBottomSheet(onDismissRequest = { sheet = Sheet.NONE }) {
                HeadingReviewSheet(state.chapterTitles, onBeforePreview = viewModel::pausePlayback)
            }
        Sheet.MUSIC ->
            ModalBottomSheet(onDismissRequest = { sheet = Sheet.NONE }) { BackgroundMusicSheet() }
        Sheet.EXPORT ->
            ModalBottomSheet(onDismissRequest = { sheet = Sheet.NONE }) { BookExportSheet() }
        Sheet.NONE -> Unit
    }
    if (editing) EditChapterDialog(state, viewModel, onClose = { editing = false })
    quoteDraft?.let { draft ->
        QuoteEditor(
            initial = draft,
            onSave = viewModel::saveQuote,
            onClose = { quoteDraft = null },
        )
    }
}

/** The sentence being read stays between this margin from the top and this fraction of the screen. */
private const val FOLLOW_MARGIN_DP = 48
private const val FOLLOW_BOTTOM_FRACTION = 0.75f

private enum class Sheet {
    NONE,
    SEARCH,
    DISPLAY,
    CHAPTERS,
    SLEEP,
    PRERENDER,
    OCR,
    SPELL,
    BILINGUAL,
    MUSIC,
    HEADINGS,
    EXPORT,
}

/** Scanned PDF: offer OCR, then show its progress until the pages are recognised. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun OcrBanner(
    state: ReaderUiState,
    viewModel: ReaderViewModel,
) {
    val ocr = state.ocr
    val running = ocr?.state == OcrStatus.State.RUNNING || ocr?.state == OcrStatus.State.QUEUED
    if (!running && !(state.scanned && state.ocrPages == 0 && ocr?.state != OcrStatus.State.DONE)) return
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (running && ocr != null) {
                Text(
                    "Đang nhận dạng chữ… ${(ocr.progress * 100).toInt()}%",
                    style = MaterialTheme.typography.titleSmall,
                )
                LinearProgressIndicator(progress = { ocr.progress }, modifier = Modifier.fillMaxWidth())
                Text(
                    "Chạy nền, có thể rời màn hình này. Các chương nhận dạng xong sẽ hiện chữ dần.",
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = viewModel::cancelOcr) { Text("Dừng") }
            } else {
                Text("Sách này là bản scan (ảnh chụp trang)", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Cần nhận dạng chữ (OCR) trước khi đọc. Chạy ngay trên máy, không cần mạng, " +
                        "khoảng 2 giây mỗi trang.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (ocr?.state == OcrStatus.State.FAILED) {
                    Text("Lần trước bị lỗi: ${ocr.message ?: "không rõ"}", color = MaterialTheme.colorScheme.error)
                }
                Button(onClick = { viewModel.startOcr(allPages = false) }) { Text("Nhận dạng chữ") }
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun OcrOptions(
    state: ReaderUiState,
    viewModel: ReaderViewModel,
    onDone: () -> Unit,
) {
    Column(
        Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Nhận dạng chữ (OCR)", style = MaterialTheme.typography.titleMedium)
        Text(
            "Đọc chữ từ ảnh trang PDF bằng Tesseract, chạy ngay trên máy. " +
                "Đã nhận dạng ${state.ocrPages} trang.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Button(
            onClick = {
                viewModel.startOcr(allPages = false)
                onDone()
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Nhận dạng các trang chưa có chữ") }
        OutlinedButton(
            onClick = {
                viewModel.startOcr(allPages = true)
                onDone()
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Nhận dạng lại toàn bộ sách") }
        Text(
            "Dùng “nhận dạng lại” khi chữ có sẵn trong PDF bị sai nhiều (PDF scan kèm lớp chữ kém). " +
                "Chữ bạn đã tự sửa trong các chương vẫn được giữ.",
            style = MaterialTheme.typography.bodySmall,
        )
        HorizontalDivider()
        if (state.ocrAccurateInstalled) {
            Text("Đang dùng dữ liệu nhận dạng chính xác.", style = MaterialTheme.typography.bodySmall)
        } else {
            Text(
                "Sách in cũ, scan mờ: tải dữ liệu nhận dạng chính xác (12 MB) để bớt lỗi, " +
                    "chậm hơn khoảng 2 lần. Sau khi tải, chọn “Nhận dạng lại toàn bộ sách”.",
                style = MaterialTheme.typography.bodySmall,
            )
            val progress = state.ocrModelDownload
            if (progress != null) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            } else {
                OutlinedButton(onClick = viewModel::downloadAccurateOcr) { Text("Tải dữ liệu chính xác (12 MB)") }
            }
            state.ocrModelError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

/** Full-screen editor for the current chapter's text (what is shown and read aloud). */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun EditChapterDialog(
    state: ReaderUiState,
    viewModel: ReaderViewModel,
    onClose: () -> Unit,
) {
    var text by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.chapterIndex) { text = viewModel.chapterTextForEdit() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Sửa chữ: ${state.chapterTitles.getOrNull(state.chapterIndex).orEmpty()}",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    "Mỗi dòng là một đoạn. Sửa lỗi nhận dạng hoặc chữ sai; file sách gốc không bị thay đổi. " +
                        "Vị trí đang nghe trong chương có thể lệch vài câu.",
                    style = MaterialTheme.typography.bodySmall,
                )
                val current = text
                if (current == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    OutlinedTextField(
                        value = current,
                        onValueChange = { text = it },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            text?.let(viewModel::saveEdit)
                            onClose()
                        },
                        enabled = !current.isNullOrBlank(),
                    ) { Text("Lưu") }
                    OutlinedButton(onClick = onClose) { Text("Huỷ") }
                    if (state.chapterEdited) {
                        TextButton(onClick = {
                            viewModel.revertEdit()
                            onClose()
                        }) { Text("Khôi phục chữ gốc") }
                    }
                }
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun PrerenderOptions(
    state: ReaderUiState,
    viewModel: ReaderViewModel,
) {
    Column(
        Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Chuẩn bị audio trước", style = MaterialTheme.typography.titleMedium)
        if (!state.prerenderSupported) {
            Text("Máy cần Android 10 trở lên để lưu audio đọc trước.", style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        if (!state.prerenderAllowed) {
            Text(
                "Chế độ hiệu năng “Nhẹ” tắt tải trước audio để tiết kiệm dung lượng. " +
                    "Muốn dùng, đổi sang “Cân bằng” hoặc “Đầy đủ” trong Cài đặt giọng đọc.",
                style = MaterialTheme.typography.bodyMedium,
            )
            return@Column
        }
        Text(
            "App đọc trước và lưu lại khi điện thoại đang sạc, để lúc nghe không phải tổng hợp nữa: " +
                "tiết kiệm pin và không bị ngắt quãng. Dùng giọng, tốc độ và từ điển phát âm hiện tại; " +
                "đổi giọng hoặc tốc độ sau đó thì phải chuẩn bị lại.",
            style = MaterialTheme.typography.bodyMedium,
        )
        val status = state.prerender
        when (status?.state) {
            PrerenderStatus.State.WAITING_FOR_CHARGER ->
                Text("Đang chờ cắm sạc… (${(status.progress * 100).toInt()}% đã xong)")
            PrerenderStatus.State.RUNNING -> {
                LinearProgressIndicator(progress = { status.progress }, modifier = Modifier.fillMaxWidth())
                Text("Đang chuẩn bị ${(status.progress * 100).toInt()}%")
            }
            PrerenderStatus.State.DONE -> Text("Đã chuẩn bị xong.", color = MaterialTheme.colorScheme.primary)
            PrerenderStatus.State.FULL ->
                Text(
                    "Dừng ở ${(status.progress * 100).toInt()}% vì bộ nhớ đệm đã đầy. Tăng giới hạn trong Cài đặt.",
                    color = MaterialTheme.colorScheme.error,
                )
            PrerenderStatus.State.FAILED ->
                Text("Không chuẩn bị được: ${status.message ?: "lỗi"}", color = MaterialTheme.colorScheme.error)
            null -> Unit
        }
        val active =
            status?.state == PrerenderStatus.State.RUNNING || status?.state == PrerenderStatus.State.WAITING_FOR_CHARGER
        if (active) {
            OutlinedButton(onClick = viewModel::cancelPrerender) { Text("Huỷ") }
        } else {
            Button(onClick = { viewModel.prerender(wholeBook = false) }, modifier = Modifier.fillMaxWidth()) {
                Text("Chương này")
            }
            Button(onClick = { viewModel.prerender(wholeBook = true) }, modifier = Modifier.fillMaxWidth()) {
                Text("Từ chương này đến hết sách")
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun ChapterNav(
    state: ReaderUiState,
    viewModel: ReaderViewModel,
    colors: ReaderColors,
) {
    // The chapter name is shown as the page heading, so the bar only says where we are.
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
        TextButton(
            onClick = { viewModel.loadChapter(state.chapterIndex - 1) },
            enabled = state.chapterIndex > 0,
        ) { Text("‹ Chương trước") }
        Text(
            if (state.chapterTitles.isEmpty()) "" else "${state.chapterIndex + 1} / ${state.chapterTitles.size}",
            color = colors.text.copy(alpha = 0.6f),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = { viewModel.loadChapter(state.chapterIndex + 1) },
            enabled = state.chapterIndex < state.chapterTitles.lastIndex,
        ) { Text("Chương sau ›") }
    }
}

/** Reading column and type scale for the current screen width (phone, small and large tablet). */
private data class PageLayout(
    val sidePadding: Dp,
    val fontScale: Float,
)

private fun pageLayout(width: Dp): PageLayout {
    val scale =
        when {
            width >= 840.dp -> 1.15f
            width >= 600.dp -> 1.08f
            else -> 1f
        }
    // Keep lines near 65–75 characters: cap the column and centre it on wide screens.
    val side = maxOf(20.dp, (width - MAX_COLUMN_WIDTH) / 2)
    return PageLayout(side, scale)
}

private val MAX_COLUMN_WIDTH = 680.dp

/**
 * The chapter as an e-book page: a centred heading (when the book has one), a blank line, then
 * justified paragraphs separated by space. Each sentence is a clickable span (tap to read from
 * it); the sentence being read is highlighted and kept in view while playing.
 *
 * A heading taken from the chapter's first paragraph keeps its sentences (spoken, highlighted,
 * counted); a heading that only comes from the table of contents is drawn but not read.
 */
@Composable
private fun ChapterText(
    state: ReaderUiState,
    colors: ReaderColors,
    selection: IntRange?,
    onTapSentence: (Int) -> Unit,
    onLongPressSentence: (Int) -> Unit,
    onViewedParagraph: (Int) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val layout = pageLayout(maxWidth)
        val latestTap by rememberUpdatedState(onTapSentence)
        val listState = rememberLazyListState()
        val audio = state.readingMode == ReadingMode.AUDIO
        val prefs = if (audio) audioPrefs(state.readerPrefs) else state.readerPrefs
        // Page turn when the chapter changes: the new page swings in around its binding, with a paper sound.
        val flip = remember { Animatable(0f) }
        var shownChapter by remember { mutableIntStateOf(state.chapterIndex) }
        var forward by remember { mutableStateOf(true) }
        val context = LocalContext.current
        val turnSound = remember { PageTurnSound(context) }
        DisposableEffect(Unit) { onDispose { turnSound.release() } }
        LaunchedEffect(state.chapterIndex) {
            if (state.chapterIndex == shownChapter) return@LaunchedEffect
            forward = state.chapterIndex > shownChapter
            shownChapter = state.chapterIndex
            if (audio || !prefs.pageTurn) return@LaunchedEffect
            turnSound.play()
            flip.snapTo(1f)
            flip.animateTo(0f, tween(PAGE_TURN_MS, easing = FastOutSlowInEasing))
        }
        // The picture opened full screen (tap on an illustration).
        var viewing by remember { mutableStateOf<StoredImage?>(null) }
        viewing?.let { ImageViewer(it) { viewing = null } }
        val starts = state.paragraphStarts
        val heading = state.heading
        // Images before the first paragraph form one item of their own (never in the audio mode).
        val leadImages = if (audio) emptyList() else state.images[IMAGES_FIRST].orEmpty()
        // A TOC-only heading and the leading images are extra items above paragraph 0.
        val tocHeadingItems = if (heading != null && !heading.fromContent) 1 else 0
        val itemOffset = tocHeadingItems + if (leadImages.isNotEmpty()) 1 else 0
        val currentParagraph =
            remember(state.currentSentence, starts) {
                if (state.currentSentence < 0) -1 else starts.indexOfLast { it <= state.currentSentence }
            }
        LaunchedEffect(listState, state.chapterIndex) {
            snapshotFlow { listState.firstVisibleItemIndex }
                .collect { onViewedParagraph((it - itemOffset).coerceAtLeast(0)) }
        }
        // Text layout of each visible paragraph, to find the line of the sentence being read.
        val layouts = remember(state.chapterIndex) { HashMap<Int, TextLayoutResult>() }
        val density = LocalDensity.current
        // Follow the sentence being read, not just its paragraph: a paragraph can be taller than
        // the screen (PDF, OCR), and the reader must turn the "page" inside it.
        LaunchedEffect(state.currentSentence, state.chapterIndex) {
            if (currentParagraph < 0 || listState.isScrollInProgress) return@LaunchedEffect
            val target = currentParagraph + itemOffset
            val info = listState.layoutInfo
            val viewport = info.viewportEndOffset - info.viewportStartOffset
            val start = starts[currentParagraph]
            val charOffset = (start until state.currentSentence).sumOf { state.sentences[it].length + 1 }
            val lineTop =
                layouts[currentParagraph]?.let { l ->
                    val textOffset = charOffset.coerceIn(0, (l.layoutInput.text.length - 1).coerceAtLeast(0))
                    l.getLineTop(l.getLineForOffset(textOffset)).toInt()
                } ?: 0
            val item = info.visibleItemsInfo.firstOrNull { it.index == target }
            val onScreen = item?.let { it.offset + lineTop }
            val margin = with(density) { FOLLOW_MARGIN_DP.dp.roundToPx() }
            val visible = onScreen != null && onScreen >= 0 && onScreen <= viewport * FOLLOW_BOTTOM_FRACTION
            if (!visible) {
                val scrollOffset = (lineTop - margin).coerceAtLeast(0)
                if (state.isPlaying && item != null) {
                    listState.animateScrollToItem(target, scrollOffset)
                } else {
                    listState.scrollToItem(target, scrollOffset)
                }
            }
        }
        val fontSize = prefs.fontSizeSp * layout.fontScale
        val family = if (prefs.serif) BookSerif else BeVietnamPro
        val bodyStyle =
            TextStyle(
                color = colors.text,
                fontSize = fontSize.sp,
                lineHeight = (fontSize * prefs.lineSpacing).sp,
                fontFamily = family,
                textAlign = if (prefs.justify) TextAlign.Justify else TextAlign.Start,
            )
        val headingStyle =
            TextStyle(
                color = colors.text,
                fontSize = (fontSize * HEADING_SCALE).sp,
                lineHeight = (fontSize * HEADING_SCALE * HEADING_LINE_HEIGHT).sp,
                fontFamily = family,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        val paragraphGap = (fontSize * prefs.paragraphSpacing).dp
        // At least one blank line between heading and text, more air above the heading.
        val headingTop = (fontSize * HEADING_TOP_EM).dp
        val headingBottom = (fontSize * prefs.lineSpacing * HEADING_BOTTOM_LINES).dp

        LazyColumn(
            state = listState,
            contentPadding =
                PaddingValues(
                    start = layout.sidePadding,
                    end = layout.sidePadding,
                    top = 8.dp,
                    bottom = 48.dp,
                ),
            modifier =
                Modifier.fillMaxSize().graphicsLayer {
                    // Going forward the page is hinged on the left, going back on the right.
                    cameraDistance = PAGE_TURN_CAMERA * this.density
                    transformOrigin = TransformOrigin(if (forward) 0f else 1f, 0.5f)
                    rotationY = (if (forward) 1f else -1f) * PAGE_TURN_DEGREES * flip.value
                    alpha = 1f - PAGE_TURN_FADE * flip.value
                },
        ) {
            if (heading != null && !heading.fromContent) {
                item(key = "${state.chapterIndex}/toc-heading") {
                    Column(Modifier.fillMaxWidth().padding(top = headingTop, bottom = headingBottom)) {
                        Text(heading.text, style = headingStyle, modifier = Modifier.fillMaxWidth())
                        Ornament(colors.text)
                    }
                }
            }
            if (leadImages.isNotEmpty()) {
                item(key = "${state.chapterIndex}/lead-images") {
                    Column(Modifier.fillMaxWidth()) {
                        leadImages.forEach { img -> ChapterImageView(img, colors) { viewing = img } }
                    }
                }
            }
            itemsIndexed(starts, key = { p, _ -> "${state.chapterIndex}/$p" }) { p, start ->
                val end = starts.getOrNull(p + 1) ?: state.sentences.size
                val highlighted = state.currentSentence.takeIf { it in start until end }
                val picked = selection?.takeIf { it.first < end && it.last >= start }
                val paragraph =
                    remember(state.sentences, start, end, highlighted, colors, picked) {
                        paragraphText(state.sentences, start, end, highlighted, picked, colors) { latestTap(it) }
                    }
                val isHeading = p == 0 && heading?.fromContent == true
                // A topic heading inside the chapter: bold, with a little air above it.
                val isTopic = !isHeading && start in state.topicHeadings
                Column(
                    Modifier
                        .fillMaxWidth()
                        // The other language of a bilingual page: shown, not read.
                        .alpha(if (p in state.skippedParagraphs) SKIPPED_ALPHA else 1f)
                        .padding(
                            top =
                                if (isHeading) {
                                    headingTop
                                } else if (isTopic && p > 0) {
                                    paragraphGap
                                } else {
                                    0.dp
                                },
                            bottom = if (isHeading) headingBottom else paragraphGap,
                        ),
                ) {
                    Text(
                        paragraph,
                        onTextLayout = { layouts[p] = it },
                        style =
                            when {
                                isHeading -> headingStyle
                                isTopic -> bodyStyle.copy(fontWeight = FontWeight.Bold, textAlign = TextAlign.Start)
                                else -> bodyStyle
                            },
                        modifier =
                            Modifier.fillMaxWidth().pointerInput(start, end, state.sentences) {
                                // Long press picks the sentence under the finger (quote, bookmark).
                                detectTapGestures(onLongPress = { at ->
                                    val layout = layouts[p] ?: return@detectTapGestures
                                    val offset = layout.getOffsetForPosition(at)
                                    var from = 0
                                    for (i in start until end) {
                                        val to = from + state.sentences[i].length
                                        if (offset <= to || i == end - 1) {
                                            onLongPressSentence(i)
                                            return@detectTapGestures
                                        }
                                        from = to + 1
                                    }
                                })
                            },
                    )
                    if (isHeading) Ornament(colors.text)
                    // Images that follow this paragraph live in its item, so item indexes stay paragraph indexes.
                    if (!audio) state.images[p]?.forEach { img -> ChapterImageView(img, colors) { viewing = img } }
                }
            }
        }
    }
}

/** Key of the images that come before the first paragraph. */
private const val IMAGES_FIRST = -1

/**
 * The audio mode lays the text out for listening whatever the reader chose for normal reading:
 * a readable minimum size, open line and paragraph spacing, ragged right edge.
 */
private fun audioPrefs(prefs: ReaderPrefs) =
    prefs.copy(
        fontSizeSp = maxOf(prefs.fontSizeSp, AUDIO_MIN_FONT_SP),
        lineSpacing = maxOf(prefs.lineSpacing, AUDIO_MIN_LINE_SPACING),
        paragraphSpacing = maxOf(prefs.paragraphSpacing, AUDIO_MIN_PARAGRAPH_SPACING),
        justify = false,
    )

private const val AUDIO_MIN_FONT_SP = 20
private const val AUDIO_MIN_LINE_SPACING = 1.7f
private const val AUDIO_MIN_PARAGRAPH_SPACING = 1.0f
private const val IMAGE_PLACEHOLDER_DP = 180

/** An illustration at the width of the page, decoded at about that size (never the full file). */
@Composable
private fun ChapterImageView(
    image: StoredImage,
    colors: ReaderColors,
    onOpen: () -> Unit,
) {
    val widthPx = LocalContext.current.resources.displayMetrics.widthPixels
    val density = LocalDensity.current
    val bitmap by produceState<android.graphics.Bitmap?>(null, image.file) {
        value = withContext(Dispatchers.IO) { decodeScaled(image.file, widthPx) }
    }
    val loaded = bitmap
    Box(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).clickable(onClick = onOpen),
        contentAlignment = Alignment.Center,
    ) {
        if (loaded == null) {
            Box(Modifier.fillMaxWidth().height(IMAGE_PLACEHOLDER_DP.dp).background(colors.text.copy(alpha = 0.06f)))
        } else {
            // Small pictures are not stretched past their own size.
            val natural = with(density) { loaded.width.toDp() }
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = image.alt.ifBlank { null },
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.widthIn(max = natural).fillMaxWidth(),
            )
        }
    }
}

/** The picture full screen: pinch to zoom, drag when zoomed, double tap to reset, tap outside to close. */
@Composable
private fun ImageViewer(
    image: StoredImage,
    onClose: () -> Unit,
) {
    val widthPx = LocalContext.current.resources.displayMetrics.widthPixels
    val bitmap by produceState<android.graphics.Bitmap?>(null, image.file) {
        value = withContext(Dispatchers.IO) { decodeScaled(image.file, widthPx * 2) }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, MAX_IMAGE_ZOOM)
                        offset = if (scale > 1f) offset + pan else Offset.Zero
                    }
                }.pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            scale = 1f
                            offset = Offset.Zero
                        },
                        onTap = { if (scale == 1f) onClose() },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            bitmap?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = image.alt.ifBlank { null },
                    contentScale = ContentScale.Fit,
                    modifier =
                        Modifier.fillMaxSize().graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                        ),
                )
            }
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding()) {
                Icon(Icons.Filled.Close, "Đóng", tint = Color.White)
            }
        }
    }
}

private const val PAGE_TURN_MS = 420
private const val PAGE_TURN_DEGREES = 70f
private const val PAGE_TURN_CAMERA = 14f
private const val PAGE_TURN_FADE = 0.55f
private const val MAX_IMAGE_ZOOM = 5f
private const val NO_TEXT_NOTICE = "Chương này không có chữ để đọc (có thể là trang ảnh hoặc PDF scan)."

private fun decodeScaled(
    file: java.io.File,
    targetWidthPx: Int,
): android.graphics.Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth <= 0) return null
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= targetWidthPx) sample *= 2
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
}

private const val SKIPPED_ALPHA = 0.45f
private const val SELECTED_ALPHA = 0.2f
private const val SCROLL_HIDE_PX = 6f

/** "──── ❦ ────" under a chapter title. */
@Composable
private fun Ornament(color: Color) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(Modifier.width(64.dp), color = color.copy(alpha = 0.45f))
        Text("❦", color = color.copy(alpha = 0.7f), modifier = Modifier.padding(horizontal = 10.dp))
        HorizontalDivider(Modifier.width(64.dp), color = color.copy(alpha = 0.45f))
    }
}

/** Ways to read a bilingual book (one page or column per language). */
@Composable
private fun BilingualOptions(
    state: ReaderUiState,
    translate: TranslateState,
    onTranslate: () -> Unit,
    onCancelTranslate: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onSelect: (BilingualMode) -> Unit,
) {
    Column(
        Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Sách song ngữ", style = MaterialTheme.typography.titleMedium)
        Text(
            if (state.bilingualDetected) {
                "Chương này có cả tiếng Việt và tiếng nước ngoài (trang chia đôi, hai cột hoặc đoạn xen kẽ)."
            } else {
                "Chương này không thấy hai thứ tiếng; cách đọc áp dụng cho các chương song ngữ của sách."
            },
            style = MaterialTheme.typography.bodySmall,
        )
        BilingualMode.entries.forEach { mode ->
            val selected = (state.bilingualMode ?: BilingualMode.ALL) == mode
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().selectable(selected = selected, onClick = { onSelect(mode) }),
            ) {
                RadioButton(selected = selected, onClick = { onSelect(mode) })
                Column {
                    Text(mode.label, style = MaterialTheme.typography.bodyLarge)
                    Text(mode.description, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text("Dịch sang tiếng Việt (AI)", style = MaterialTheme.typography.titleMedium)
        Text(
            "Dịch các đoạn tiếng nước ngoài của chương này bằng AI (OpenRouter, model miễn phí). " +
                "Bản dịch được đặt ngay dưới đoạn gốc; chữ gốc không mất. Nội dung chương được gửi lên dịch vụ AI.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (!translate.configured) {
            Text(
                "Cần nhập khoá API OpenRouter trước.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            OutlinedButton(onClick = onOpenAiSettings) { Text("Mở cài đặt AI") }
        } else if (translate.running) {
            LinearProgressIndicator(
                progress = { translate.progress },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(onClick = onCancelTranslate) { Text("Dừng dịch") }
        } else {
            Button(onClick = onTranslate, enabled = !state.loading && state.sentences.isNotEmpty()) {
                Text("Dịch chương này sang tiếng Việt")
            }
        }
        translate.message?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = if (translate.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

private const val HEADING_SCALE = 1.4f
private const val HEADING_LINE_HEIGHT = 1.3f
private const val HEADING_TOP_EM = 1.5f
private const val HEADING_BOTTOM_LINES = 1.2f

private fun paragraphText(
    sentences: List<String>,
    start: Int,
    end: Int,
    highlighted: Int?,
    selected: IntRange?,
    colors: ReaderColors,
    onTap: (Int) -> Unit,
): AnnotatedString =
    buildAnnotatedString {
        val plain = TextLinkStyles(style = SpanStyle(color = colors.text, textDecoration = TextDecoration.None))
        for (i in start until end) {
            if (i > start) append(' ')
            withLink(LinkAnnotation.Clickable(tag = "s$i", styles = plain) { onTap(i) }) {
                if (selected != null && i in selected) {
                    withStyle(SpanStyle(background = colors.text.copy(alpha = SELECTED_ALPHA))) { append(sentences[i]) }
                } else if (i == highlighted) {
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
    colors: ReaderColors,
    onBookmark: () -> Unit,
) {
    val count = state.paragraphStarts.size.coerceAtLeast(1)
    val current =
        if (state.currentSentence >= 0) {
            state.paragraphStarts.indexOfLast { it <= state.currentSentence }.coerceAtLeast(0)
        } else {
            state.viewedParagraph
        }
    var dragging by remember { mutableStateOf<Float?>(null) }
    Column(
        Modifier
            .fillMaxWidth()
            .background(
                colors.background,
            ).navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value = dragging ?: (current.toFloat() / (count - 1).coerceAtLeast(1)),
                onValueChange = { dragging = it },
                onValueChangeFinished = {
                    dragging?.let { viewModel.seekParagraph((it * (count - 1)).roundToInt()) }
                    dragging = null
                },
                colors =
                    SliderDefaults.colors(
                        thumbColor = SachNoiColors.Accent,
                        activeTrackColor = SachNoiColors.Accent,
                        inactiveTrackColor = colors.text.copy(alpha = 0.15f),
                    ),
                modifier = Modifier.weight(1f),
            )
            val shown = dragging?.let { (it * (count - 1)).roundToInt() } ?: current
            Text(
                "${shown + 1} / $count",
                style = MaterialTheme.typography.labelMedium,
                color = colors.text.copy(alpha = 0.7f),
                modifier = Modifier.padding(start = 10.dp),
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBookmark, enabled = state.sentences.isNotEmpty()) {
                Icon(Icons.Outlined.BookmarkBorder, "Đánh dấu", tint = colors.text)
            }
            IconButton(
                onClick = { viewModel.previous() },
            ) { Icon(Icons.Filled.SkipPrevious, "Câu trước", tint = colors.text) }
            Box(
                Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(SachNoiColors.Accent)
                    .clickable(enabled = state.sentences.isNotEmpty(), onClick = viewModel::togglePlay),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    if (state.isPlaying) "Tạm dừng" else "Đọc",
                    tint = Color.White,
                    modifier = Modifier.size(32.dp),
                )
            }
            IconButton(onClick = { viewModel.next() }) { Icon(Icons.Filled.SkipNext, "Câu sau", tint = colors.text) }
            TextButton(onClick = viewModel::cycleSpeed) {
                Text(
                    "%.2gx".format(state.speed) + if (state.ownSpeed) "•" else "",
                    color = colors.text,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        if (state.sleep.active) {
            Text(
                "⏾ " + sleepLabel(state.sleep),
                style = MaterialTheme.typography.labelSmall,
                color = colors.text.copy(alpha = 0.7f),
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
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
            Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Lịch sử") })
        }
        when (tab) {
            0 -> TocList(state, onJump)
            1 -> BookmarkList(state, onJump, onDeleteBookmark)
            else -> HistoryList(state, onJump)
        }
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

/** Reading history: the automatic checkpoints of this book, newest first; tap to go back there. */
@Composable
private fun HistoryList(
    state: ReaderUiState,
    onJump: (ReadingPosition) -> Unit,
) {
    if (state.checkpoints.isEmpty()) {
        Text(
            "Chưa có lịch sử. App tự ghi lại khi bạn tạm dừng, sang chương mới, rời màn đọc, " +
                "trước khi nhảy sang chỗ khác và mỗi 5 phút nghe.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(20.dp),
        )
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        itemsIndexed(state.checkpoints, key = { _, c -> c.id }) { _, c ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable { onJump(c.position) }
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                Text(
                    "${checkpointTime(c.createdAtMillis)} · ${checkpointLabel(c.reason)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    (state.chapterTitles.getOrNull(c.position.chapterIndex) ?: "Phần ${c.position.chapterIndex + 1}") +
                        " · câu ${c.position.sentenceIndex + 1}",
                    style = MaterialTheme.typography.labelSmall,
                )
                if (c.excerpt.isNotBlank()) {
                    Text(
                        c.excerpt,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun checkpointLabel(reason: CheckpointReason): String =
    when (reason) {
        CheckpointReason.PAUSE -> "Tạm dừng"
        CheckpointReason.CHAPTER -> "Sang chương mới"
        CheckpointReason.PERIODIC -> "Đang nghe"
        CheckpointReason.SLEEP -> "Hẹn giờ tắt"
        CheckpointReason.STOP -> "Dừng nghe"
        CheckpointReason.LEAVE -> "Rời màn đọc"
        CheckpointReason.BEFORE_JUMP -> "Trước khi chuyển chỗ"
    }

/** "Hôm nay 14:05", "Hôm qua 21:30", "27/11 08:10". */
private fun checkpointTime(millis: Long): String {
    val zone = java.time.ZoneId.systemDefault()
    val at =
        java.time.Instant
            .ofEpochMilli(millis)
            .atZone(zone)
    val today = java.time.LocalDate.now(zone)
    val time = "%02d:%02d".format(at.hour, at.minute)
    return when (at.toLocalDate()) {
        today -> "Hôm nay $time"
        today.minusDays(1) -> "Hôm qua $time"
        else -> "%02d/%02d %s".format(at.dayOfMonth, at.monthValue, time)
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
    mode: ReadingMode,
    onMode: (ReadingMode) -> Unit,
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
        ChipRow(
            "Chế độ đọc",
            listOf(ReadingMode.AUDIO to "Sách nói", ReadingMode.STANDARD to "Đọc bình thường"),
            mode,
            onMode,
        )
        if (mode == ReadingMode.STANDARD) {
            ChipRow("Lật trang", listOf(true to "Bật (có tiếng)", false to "Tắt"), prefs.pageTurn) { v ->
                update { it.copy(pageTurn = v) }
            }
        }
        Text(
            if (mode == ReadingMode.AUDIO) {
                "Chỉ hiện chữ, cỡ chữ và giãn dòng tối thiểu dễ nhìn khi nghe. Hình ảnh được ẩn, không bị xoá."
            } else {
                "Hiện chữ và hình ảnh của sách ở đúng vị trí. Vẫn nghe được như bình thường."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
            listOf(true to "Có chân (Noto Serif)", false to "Không chân (Be Vietnam Pro)"),
            prefs.serif,
        ) { v -> update { it.copy(serif = v) } }
        ChipRow("Giãn dòng", listOf(1.3f to "Hẹp", 1.5f to "Vừa", 1.8f to "Rộng"), prefs.lineSpacing) { v ->
            update { it.copy(lineSpacing = v) }
        }
        ChipRow(
            "Khoảng cách đoạn",
            listOf(0.4f to "Sát", 0.75f to "Vừa", 1.3f to "Thoáng"),
            prefs.paragraphSpacing,
        ) { v ->
            update { it.copy(paragraphSpacing = v) }
        }
        ChipRow("Căn lề", listOf(true to "Đều hai bên", false to "Trái"), prefs.justify) { v ->
            update {
                it.copy(justify = v)
            }
        }
        ChipRow(
            "Màu nền",
            listOf(
                ReaderTheme.SYSTEM to "Theo máy",
                ReaderTheme.LIGHT to "Sáng",
                ReaderTheme.SEPIA to "Giấy ngà",
                ReaderTheme.DARK to "Tối",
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

/** Shown while sentences are picked for a quote: how many, and what to do with them. */
@Composable
private fun SelectionBar(
    count: Int,
    colors: ReaderColors,
    onQuote: () -> Unit,
    onBookmark: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(colors.background)
            .navigationBarsPadding()
            .padding(12.dp),
    ) {
        Text(
            "Đã chọn $count câu. Chạm vào câu khác để chọn thêm hoặc bớt.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.text,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            var menu by remember { mutableStateOf(false) }
            Box {
                Button(onClick = { menu = true }) {
                    Text("Trích dẫn")
                    Icon(Icons.Filled.ArrowDropDown, null)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Tạo trích dẫn") }, onClick = {
                        menu = false
                        onQuote()
                    })
                    DropdownMenuItem(text = { Text("Đánh dấu") }, onClick = {
                        menu = false
                        onBookmark()
                    })
                }
            }
            TextButton(onClick = onCancel) { Text("Huỷ") }
        }
    }
}
