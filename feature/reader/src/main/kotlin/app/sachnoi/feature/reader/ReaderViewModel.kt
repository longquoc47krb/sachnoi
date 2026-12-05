package app.sachnoi.feature.reader

import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.sachnoi.audio.cache.AudioCache
import app.sachnoi.core.data.ImageAnchors
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.data.PdfChapterPages
import app.sachnoi.core.data.PerformanceSettings
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.core.data.QuoteRepository
import app.sachnoi.core.data.ReaderSettingsRepository
import app.sachnoi.core.data.SentenceRepository
import app.sachnoi.core.data.StoredImage
import app.sachnoi.core.data.ai.AiActivity
import app.sachnoi.core.data.ai.AiErrors
import app.sachnoi.core.data.ai.AiTask
import app.sachnoi.core.data.ai.ChapterTranslator
import app.sachnoi.core.data.ai.OpenRouterClient
import app.sachnoi.core.data.ai.TranslationPlan
import app.sachnoi.core.data.ocr.Ocr
import app.sachnoi.core.data.ocr.OcrStatus
import app.sachnoi.core.data.search.BookSearcher
import app.sachnoi.core.data.search.SearchHit
import app.sachnoi.core.data.spellcheck.SpellChecker
import app.sachnoi.core.data.spellcheck.SpellFix
import app.sachnoi.core.data.spellcheck.SpellFixes
import app.sachnoi.core.model.BilingualMode
import app.sachnoi.core.model.BookFormat
import app.sachnoi.core.model.Bookmark
import app.sachnoi.core.model.CheckpointReason
import app.sachnoi.core.model.ReaderPrefs
import app.sachnoi.core.model.ReadingCheckpoint
import app.sachnoi.core.model.ReadingMode
import app.sachnoi.core.model.ReadingPosition
import app.sachnoi.core.model.TocEntry
import app.sachnoi.feature.player.BilingualPlan
import app.sachnoi.feature.player.ChapterQueue
import app.sachnoi.feature.player.PlaybackService
import app.sachnoi.feature.player.Prerender
import app.sachnoi.feature.player.PrerenderStatus
import app.sachnoi.feature.player.SentenceId
import app.sachnoi.feature.player.SleepTimer
import app.sachnoi.feature.reader.quote.QuoteDraft
import app.sachnoi.feature.reader.quote.toQuote
import app.sachnoi.ocr.OcrLanguageData
import app.sachnoi.ocr.OcrModel
import app.sachnoi.text.normalizer.Bilingual
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/** Search inside the book (see [ReaderViewModel.search]). */
data class BookSearchState(
    val query: String = "",
    val matchAccents: Boolean = false,
    val running: Boolean = false,
    val progress: Float = 0f,
    val hits: List<SearchHit> = emptyList(),
    /** A search finished (or was stopped) for [query]; before that an empty list means "not searched". */
    val searched: Boolean = false,
    /** Stopped at the limit: more matches exist. */
    val capped: Boolean = false,
)

/** Translation of a chapter's foreign paragraphs into Vietnamese (see [ReaderViewModel.translateChapter]). */
data class TranslateState(
    val running: Boolean = false,
    val progress: Float = 0f,
    val configured: Boolean = false,
    /** Outcome or reason for stopping, shown under the button. */
    val message: String? = null,
    val isError: Boolean = false,
)

/** AI (OpenRouter) spelling check of the current chapter (see [ReaderViewModel.startSpellCheck]). */
data class SpellCheckState(
    val running: Boolean = false,
    val progress: Float = 0f,
    /** Suggestions found, or null before a check finished. */
    val fixes: List<SpellFix>? = null,
    /** Indexes into [fixes] the user accepts. */
    val selected: Set<Int> = emptySet(),
    /** The chapter's paragraphs the suggestions refer to. */
    val paragraphs: List<String> = emptyList(),
    val error: String? = null,
    val configured: Boolean = false,
    val model: String = OpenRouterClient.DEFAULT_MODEL,
    val freeModels: List<String> = emptyList(),
    /** E.g. a fallback model was used because the chosen one was busy. */
    val note: String? = null,
    /** Number of fixes applied by the last "Áp dụng". */
    val applied: Int? = null,
    /** Paragraphs of the chapter checked so far (also by an earlier, interrupted check), of [total]. */
    val checked: Int = 0,
    val total: Int = 0,
    /** The chapter the check is about. */
    val chapter: Int = -1,
) {
    /** Part of the chapter is checked: "Soát tiếp" goes on from there. */
    val canContinue: Boolean get() = checked in 1 until total
}

data class ReaderUiState(
    val bookTitle: String = "",
    val bookAuthor: String = "",
    val chapterTitles: List<String> = emptyList(),
    val chapterIndex: Int = 0,
    val sentences: List<String> = emptyList(),
    /** First sentence index of each paragraph. */
    val paragraphStarts: List<Int> = emptyList(),
    /** Sentences of topic headings (shown in bold, read with a heading's pause). */
    val topicHeadings: Set<Int> = emptySet(),
    /** Paragraph at the top of the screen (for "12 / 86"). */
    val viewedParagraph: Int = 0,
    /** Chapter heading to display, or null when the book gives none (never invented). */
    val heading: ChapterHeading? = null,
    val readerPrefs: ReaderPrefs = ReaderPrefs(),
    /** How this book is shown. Only the display differs: sentences, position and playback are shared. */
    val readingMode: ReadingMode = ReadingMode.DEFAULT,
    /**
     * Images of the current chapter by the paragraph they follow (-1: before the first). Empty in the
     * audio mode and for books without images; the images themselves stay on disk either way.
     */
    val images: Map<Int, List<StoredImage>> = emptyMap(),
    /** The PDF file, for the page view of normal reading. */
    val pdfFile: java.io.File? = null,
    /** The current PDF chapter's pages and the sentence each starts at; null until known (and in the audio mode). */
    val pdfPages: PdfChapterPages? = null,
    val currentSentence: Int = -1,
    val isPlaying: Boolean = false,
    val speed: Float = 1f,
    /** The book has its own speed (not the default one). */
    val ownSpeed: Boolean = false,
    /** This chapter holds two languages (a bilingual book). */
    val bilingualDetected: Boolean = false,
    /** How this book is read when bilingual; null until the user chooses. */
    val bilingualMode: BilingualMode? = null,
    /** Paragraphs the player skips (the other language), dimmed on screen. */
    val skippedParagraphs: Set<Int> = emptySet(),
    val loading: Boolean = true,
    /** The chapter has no text to read (an image page, a scanned PDF not yet read by OCR). */
    val noText: Boolean = false,
    val message: String? = null,
    /** The book's own table of contents (may be nested); falls back to chapter titles when empty. */
    val toc: List<TocEntry> = emptyList(),
    val bookmarks: List<Bookmark> = emptyList(),
    /** Automatic reading history, newest first. */
    val checkpoints: List<ReadingCheckpoint> = emptyList(),
    val sleep: SleepTimer.State = SleepTimer.State(),
    /** Pre-rendering requested for this book, or null. */
    val prerender: PrerenderStatus? = null,
    /** False on devices that cannot store audio (no Opus encoder before Android 10). */
    val prerenderSupported: Boolean = true,
    /** The performance mode allows pre-rendering (it needs a lot of storage). */
    val prerenderAllowed: Boolean = true,
    val isPdf: Boolean = false,
    /** A PDF made of page images: it needs OCR before it can be read. */
    val scanned: Boolean = false,
    /** Pages recognised so far. */
    val ocrPages: Int = 0,
    val ocr: OcrStatus? = null,
    /** The current chapter shows the user's corrected text. */
    val chapterEdited: Boolean = false,
    /** The larger, more accurate Vietnamese OCR data is installed. */
    val ocrAccurateInstalled: Boolean = false,
    /** 0..1 while that data downloads. */
    val ocrModelDownload: Float? = null,
    val ocrModelError: String? = null,
)

/**
 * Shows one library book and controls [PlaybackService]. The service reads, moves to the next
 * chapter and saves the position on its own; this screen follows whatever it is playing.
 */
@UnstableApi
@HiltViewModel
class ReaderViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val repository: LibraryRepository,
        private val quotes: QuoteRepository,
        private val sentenceRepository: SentenceRepository,
        private val settings: PlaybackSettingsRepository,
        private val readerSettings: ReaderSettingsRepository,
        private val audioCache: AudioCache,
        private val spellChecker: SpellChecker,
        private val translator: ChapterTranslator,
        private val searcher: BookSearcher,
        private val performance: PerformanceSettings,
        private val ai: OpenRouterClient,
        aiActivity: AiActivity,
        private val foreignScanner: BookForeignScanner,
        savedState: SavedStateHandle,
    ) : ViewModel() {
        val bookId: String = checkNotNull(savedState["bookId"]) { "bookId missing" }

        /** Where a saved quote sends the reader (its chapter and sentence), else null. */
        private val requestedStart: ReadingPosition? =
            (savedState.get<Int>("chapter") ?: -1).takeIf { it >= 0 }?.let {
                ReadingPosition(it, savedState.get<Int>("sentence") ?: 0)
            }

        private val _state = MutableStateFlow(ReaderUiState())
        val state: StateFlow<ReaderUiState> = _state.asStateFlow()

        private var chapterCount = 0
        private var controller: MediaController? = null
        private val controllerReady = CompletableDeferred<MediaController?>()

        /** Until the opening chapter is shown, the player must not move the view (see [follow]). */
        private var restored = false
        private var loadJob: Job? = null

        /** First sentence of the paragraph at the top of the screen, while not listening. */
        private var viewedSentence: Int? = null

        init {
            viewModelScope.launch {
                try {
                    val meta = checkNotNull(repository.book(bookId)) { "Sách không còn trong thư viện" }
                    repository.markOpened(bookId)
                    // First opening: list the book's foreign words for its dictionary (no AI: the reader
                    // starts the transliteration with ✦; until then the default readings are used).
                    if (performance.current.backgroundScans && !foreignScanner.hasScan(bookId)) {
                        viewModelScope.launch { runCatching { foreignScanner.scan(bookId) } }
                    }
                    chapterCount = meta.chapterCount
                    _state.update {
                        it.copy(
                            bookTitle = meta.title,
                            bookAuthor = meta.authors.joinToString(", "),
                            chapterTitles = repository.chapterTitles(bookId),
                            toc = repository.toc(bookId),
                        )
                    }
                    val start = requestedStart ?: restorePosition()
                    loadChapter(start.chapterIndex, highlight = start.sentenceIndex, stopPlayback = false).join()
                    restored = true
                    controller?.let(::follow)
                } catch (e: Exception) {
                    Log.e(TAG, "open failed", e)
                    _state.update { it.copy(loading = false, message = "Không mở được sách: ${e.message}") }
                }
            }
            viewModelScope.launch {
                settings.prefs.collect { p ->
                    _state.update {
                        withBilingual(
                            it.copy(
                                speed = p.speedFor(bookId),
                                ownSpeed = bookId in p.bookSpeeds,
                                bilingualMode = p.bilingual[bookId],
                            ),
                        )
                    }
                }
            }
            viewModelScope.launch { readerSettings.prefs.collect { p -> _state.update { it.copy(readerPrefs = p) } } }
            viewModelScope.launch {
                readerSettings.readingModes.collect { modes ->
                    val mode = modes[bookId] ?: ReadingMode.DEFAULT
                    if (mode == _state.value.readingMode && restored) return@collect
                    _state.update { it.copy(readingMode = mode) }
                    refreshImages()
                    refreshPdfPages()
                }
            }
            viewModelScope.launch {
                repository.observeBookmarks(bookId).collect { b ->
                    _state.update { it.copy(bookmarks = b) }
                }
            }
            viewModelScope.launch {
                repository.observeCheckpoints(bookId).collect { c -> _state.update { it.copy(checkpoints = c) } }
            }
            viewModelScope.launch { connect() }
            viewModelScope.launch {
                Prerender.observe(context, bookId).collect { p -> _state.update { it.copy(prerender = p) } }
            }
            _state.update { it.copy(prerenderSupported = audioCache.enabled) }
            viewModelScope.launch {
                performance.profile.collect { p -> _state.update { it.copy(prerenderAllowed = p.prerender) } }
            }
            viewModelScope.launch {
                val pdf = repository.book(bookId)?.format == BookFormat.PDF
                _state.update {
                    it.copy(
                        isPdf = pdf,
                        pdfFile = if (pdf) repository.bookFile(bookId) else null,
                        ocrPages = repository.ocrPageCount(bookId),
                        ocrAccurateInstalled = ocrData.isInstalled(OcrModel.ACCURATE),
                    )
                }
                if (!pdf) return@launch
                // The chapter may have loaded before we knew this is a PDF.
                refreshPdfPages()
                launch { Ocr.observe(context, bookId).collect { o -> _state.update { it.copy(ocr = o) } } }
                val scanned = runCatching { repository.isScanned(bookId) }.getOrDefault(false)
                _state.update { it.copy(scanned = scanned) }
            }
            viewModelScope.launch {
                // OCR progress or an edit changed the text: show it without stopping playback.
                repository.textChanged.filter { it == bookId }.collect {
                    sentenceRepository.invalidate(bookId)
                    _state.update { s -> s.copy(ocrPages = repository.ocrPageCount(bookId)) }
                    val s = _state.value
                    loadChapter(s.chapterIndex, highlight = s.currentSentence, stopPlayback = false)
                }
            }
        }

        /** Recognises scanned pages; [allPages] also replaces an existing (poor) text layer. */
        fun startOcr(allPages: Boolean) = Ocr.start(context, bookId, allPages)

        fun cancelOcr() = Ocr.cancel(context, bookId)

        private val ocrData = OcrLanguageData(context)

        /** Downloads the accurate OCR model (tessdata_best, 12 MB); OCR uses it from then on. */
        fun downloadAccurateOcr() {
            if (_state.value.ocrModelDownload != null) return
            viewModelScope.launch {
                _state.update { it.copy(ocrModelDownload = 0f, ocrModelError = null) }
                try {
                    ocrData.download(OcrModel.ACCURATE) { p -> _state.update { it.copy(ocrModelDownload = p) } }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    _state.update { it.copy(ocrModelError = "Tải không được: ${e.message}") }
                } finally {
                    _state.update {
                        it.copy(
                            ocrModelDownload = null,
                            ocrAccurateInstalled = ocrData.isInstalled(OcrModel.ACCURATE),
                        )
                    }
                }
            }
        }

        /** The current chapter's text as it is read (one paragraph per line), for editing. */
        suspend fun chapterTextForEdit(): String = repository.chapterText(bookId, _state.value.chapterIndex)

        fun saveEdit(text: String) =
            viewModelScope.launch { repository.saveEdit(bookId, _state.value.chapterIndex, text) }

        fun revertEdit() = viewModelScope.launch { repository.revertEdit(bookId, _state.value.chapterIndex) }

        /** AI work running now (spelling check, transliteration), for the progress bar. */
        val aiTask: StateFlow<AiTask?> = aiActivity.current

        private val _searchState = MutableStateFlow(BookSearchState())
        val searchState: StateFlow<BookSearchState> = _searchState.asStateFlow()
        private var searchJob: Job? = null

        /** Looks for [query] in every chapter; matches appear as chapters are done. */
        fun search(
            query: String,
            matchAccents: Boolean,
        ) {
            searchJob?.cancel()
            val q = query.trim()
            if (q.isEmpty()) {
                _searchState.value = BookSearchState(query = query, matchAccents = matchAccents)
                return
            }
            _searchState.value = BookSearchState(query = query, matchAccents = matchAccents, running = true)
            searchJob =
                viewModelScope.launch {
                    try {
                        searcher.search(
                            bookId,
                            chapterCount,
                            q,
                            matchAccents,
                            onProgress = { p -> _searchState.update { it.copy(progress = p) } },
                        ) { found -> _searchState.update { it.copy(hits = it.hits + found) } }
                        _searchState.update {
                            it.copy(running = false, searched = true, capped = it.hits.size >= BookSearcher.MAX_HITS)
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        _searchState.update { it.copy(running = false, searched = true) }
                        throw e
                    }
                }
        }

        fun stopSearch() {
            searchJob?.cancel()
        }

        /** Shows the chapter of [hit] at its sentence and reads from there. */
        fun playHit(hit: SearchHit) {
            viewModelScope.launch {
                loadChapter(hit.chapter, highlight = hit.sentence).join()
                playFrom(hit.sentence)
            }
        }

        private val _translate = MutableStateFlow(TranslateState())
        val translate: StateFlow<TranslateState> = _translate.asStateFlow()
        private var translateJob: Job? = null

        /** Opens the bilingual sheet: whether a key is set, and clears the last message. */
        fun openTranslate() {
            if (!_translate.value.running) _translate.value = TranslateState(configured = ai.settings.value.configured)
        }

        /**
         * Translates the chapter's foreign paragraphs into Vietnamese with AI and puts each translation
         * right after its paragraph (the chapter's edited text; "Khôi phục chữ gốc" undoes it). Then
         * "Chỉ đọc tiếng Việt" reads the translation and "Đọc xen kẽ" reads both.
         */
        fun translateChapter() {
            if (_translate.value.running) return
            val chapter = _state.value.chapterIndex
            translateJob =
                viewModelScope.launch {
                    _translate.value = TranslateState(running = true, configured = ai.settings.value.configured)
                    try {
                        val paragraphs = repository.chapterText(bookId, chapter).lines()
                        val targets = TranslationPlan.targets(paragraphs)
                        if (targets.isEmpty()) {
                            _translate.update {
                                it.copy(
                                    running = false,
                                    message = "Chương này không có đoạn tiếng nước ngoài nào cần dịch.",
                                )
                            }
                            return@launch
                        }
                        val result =
                            translator.translate(
                                paragraphs,
                                targets,
                            ) { p -> _translate.update { it.copy(progress = p) } }
                        if (result.translations.isNotEmpty()) {
                            repository.saveEdit(
                                bookId,
                                chapter,
                                TranslationPlan.merge(paragraphs, result.translations).joinToString("\n"),
                            )
                        }
                        val done = "Đã dịch ${result.translations.size}/${result.total} đoạn."
                        _translate.update {
                            it.copy(
                                running = false,
                                isError = result.error != null,
                                message =
                                    if (result.error != null) {
                                        "${result.error} $done Bản dịch đã dịch được vẫn được giữ."
                                    } else {
                                        "$done Chọn “Chỉ đọc tiếng Việt” để nghe bản dịch. " +
                                            "Muốn bỏ bản dịch: ⋮ › Sửa chữ › Khôi phục chữ gốc."
                                    },
                            )
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        _translate.update { it.copy(running = false, message = "Đã dừng dịch.") }
                        throw e
                    } catch (e: Exception) {
                        _translate.update {
                            it.copy(running = false, isError = true, message = e.message ?: e.javaClass.simpleName)
                        }
                    }
                }
        }

        fun cancelTranslate() {
            translateJob?.cancel()
        }

        private val _spell = MutableStateFlow(SpellCheckState())
        val spell: StateFlow<SpellCheckState> = _spell.asStateFlow()
        private var spellJob: Job? = null

        /** Opens the spelling check: shows whether an OpenRouter key is set, without sending anything yet. */
        fun openSpellCheck() {
            if (_spell.value.running) return
            val s = ai.settings.value
            _spell.value =
                SpellCheckState(
                    configured = s.configured,
                    model = s.model,
                    freeModels = ai.freeModels.value,
                    chapter = _state.value.chapterIndex,
                    // Known before sending anything: the daily free quota is used up.
                    error =
                        ai.quotaUntil()?.let {
                            "Đã hết lượt dùng AI miễn phí hôm nay. Dùng lại được lúc ${AiErrors.clock(
                                it,
                            )}."
                        },
                )
            viewModelScope.launch { showSavedSpell() }
            viewModelScope.launch {
                ai.refreshFreeModels()
                _spell.update { it.copy(freeModels = ai.freeModels.value) }
            }
        }

        /** Shows how far an earlier check of this chapter got, and the suggestions it left. */
        private suspend fun showSavedSpell() {
            val chapter = _spell.value.chapter.takeIf { it >= 0 } ?: return
            val paragraphs = repository.chapterText(bookId, chapter).lines()
            val saved = spellChecker.saved(bookId, chapter, paragraphs)
            _spell.update {
                it.copy(
                    checked = saved?.checked ?: 0,
                    total = paragraphs.size,
                    paragraphs = paragraphs,
                    fixes = saved?.fixes?.takeIf { f -> f.isNotEmpty() },
                    selected =
                        saved
                            ?.fixes
                            ?.indices
                            ?.toSet()
                            .orEmpty(),
                )
            }
        }

        fun saveAiSettings(
            apiKey: String,
            model: String,
        ) {
            ai.save(apiKey, model)
            val s = ai.settings.value
            _spell.update { it.copy(configured = s.configured, model = s.model, error = null) }
        }

        /**
         * Sends the chapter to the AI model and lists its suggestions, all selected. Goes on from where
         * an earlier check stopped (keeping its suggestions) unless [restart].
         */
        fun startSpellCheck(restart: Boolean = false) {
            spellJob?.cancel()
            val chapter = _spell.value.chapter.takeIf { it >= 0 } ?: _state.value.chapterIndex
            spellJob =
                viewModelScope.launch {
                    _spell.update {
                        it.copy(
                            running = true,
                            progress = 0f,
                            fixes = null,
                            error = null,
                            note = null,
                            applied = null,
                            chapter = chapter,
                        )
                    }
                    try {
                        val paragraphs = repository.chapterText(bookId, chapter).lines()
                        val result =
                            spellChecker.check(bookId, chapter, paragraphs, restart) { p ->
                                _spell.update { it.copy(progress = p) }
                            }
                        val partial =
                            result.error?.let { e ->
                                "$e Đã soát ${result.checked}/${result.total} đoạn; dưới đây là lỗi tìm được tới đó. " +
                                    "Bấm “Soát tiếp” để soát phần còn lại."
                            }
                        _spell.update {
                            it.copy(
                                running = false,
                                fixes = result.fixes,
                                paragraphs = paragraphs,
                                selected = result.fixes.indices.toSet(),
                                error = partial,
                                note = result.note,
                                checked = result.checked,
                                total = result.total,
                            )
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        _spell.update { it.copy(running = false) }
                        throw e
                    } catch (e: Exception) {
                        _spell.update { it.copy(running = false, error = e.message ?: e.javaClass.simpleName) }
                    }
                }
        }

        /** Stops the check; what was checked so far is kept for "Soát tiếp". */
        fun cancelSpellCheck() {
            spellJob?.cancel()
            _spell.update { it.copy(running = false) }
            viewModelScope.launch { showSavedSpell() }
        }

        fun toggleFix(index: Int) =
            _spell.update { s ->
                s.copy(
                    selected =
                        if (index in
                            s.selected
                        ) {
                            s.selected - index
                        } else {
                            s.selected + index
                        },
                )
            }

        fun selectAllFixes(all: Boolean) =
            _spell.update { s ->
                s.copy(
                    selected =
                        if (all) {
                            s.fixes
                                .orEmpty()
                                .indices
                                .toSet()
                        } else {
                            emptySet()
                        },
                )
            }

        /** Applies the accepted suggestions as a correction of this chapter (undo: "Sửa chữ chương này" › khôi phục). */
        fun applyFixes() {
            val s = _spell.value
            val fixes = s.fixes ?: return
            val accepted = fixes.filterIndexed { i, _ -> i in s.selected }
            if (accepted.isEmpty()) return
            viewModelScope.launch {
                val chapter = s.chapter.takeIf { it >= 0 } ?: _state.value.chapterIndex
                if (repository.chapterText(bookId, chapter).lines() != s.paragraphs) {
                    _spell.update { it.copy(error = "Chữ của chương đã đổi từ lúc kiểm tra. Hãy kiểm tra lại.") }
                    return@launch
                }
                repository.saveEdit(bookId, chapter, SpellFixes.apply(s.paragraphs, accepted).joinToString("\n"))
                repository.markSpellChecked(bookId, chapter)
                // The checked part stays checked, so "Soát tiếp" goes on with the rest.
                val now = repository.chapterText(bookId, chapter).lines()
                spellChecker.applied(bookId, chapter, s.checked, now)
                _spell.update {
                    it.copy(
                        fixes = null,
                        selected = emptySet(),
                        applied = accepted.size,
                        paragraphs = now,
                        total = now.size,
                        checked = s.checked.coerceAtMost(now.size),
                    )
                }
            }
        }

        /** Renders this chapter, or from it to the end of the book, the next time the phone charges. */
        fun prerender(wholeBook: Boolean) {
            val from = _state.value.chapterIndex
            Prerender.enqueue(context, bookId, from, if (wholeBook) chapterCount - 1 else from)
        }

        fun cancelPrerender() = Prerender.cancel(context, bookId)

        private suspend fun connect() {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            val c =
                MediaController
                    .Builder(context, token)
                    .setListener(
                        object : MediaController.Listener {
                            override fun onExtrasChanged(
                                controller: MediaController,
                                extras: android.os.Bundle,
                            ) {
                                _state.update { it.copy(sleep = SleepTimer.State.fromExtras(extras)) }
                            }
                        },
                    ).buildAsync()
                    .await()
            _state.update { it.copy(sleep = SleepTimer.State.fromExtras(c.sessionExtras)) }
            controller = c
            c.addListener(
                object : Player.Listener {
                    override fun onEvents(
                        player: Player,
                        events: Player.Events,
                    ) = follow(player)
                },
            )
            controllerReady.complete(c)
            follow(c)
        }

        /**
         * Where to open: the sentence the player is reading now if it is reading this book (the
         * saved position may lag a sentence behind), otherwise the saved position.
         */
        private suspend fun restorePosition(): ReadingPosition {
            val c = withTimeoutOrNull(CONTROLLER_WAIT_MS) { controllerReady.await() }
            val live = c?.let { SentenceId.parse(it.currentMediaItem?.mediaId) }?.takeIf { it.bookId == bookId }
            if (live != null && c.playWhenReady) return ReadingPosition(live.chapter, live.sentence)
            return repository.position(bookId) ?: ReadingPosition(firstChapterWithText(), 0)
        }

        private fun playingThisBook(): Boolean =
            controller?.let { c ->
                c.playWhenReady && SentenceId.parse(c.currentMediaItem?.mediaId)?.bookId == bookId
            } ==
                true

        /** The screen scrolled to paragraph [paragraph] of the current chapter. */
        fun onViewedParagraph(paragraph: Int) {
            if (!restored || playingThisBook()) return
            viewedSentence = _state.value.paragraphStarts.getOrNull(paragraph)
            if (_state.value.viewedParagraph != paragraph) _state.update { it.copy(viewedParagraph = paragraph) }
        }

        /** How far into the loaded chapter [sentence] is (counts the sentence as read). */
        private fun chapterFraction(sentence: Int): Float? =
            _state.value.sentences.size
                .takeIf { it > 0 }
                ?.let { (sentence + 1f) / it }

        /** Leaving the reader: remember where the reader was looking, unless the player is reading this book. */
        fun onLeave() {
            if (!restored || playingThisBook()) return
            val here = currentSpot() ?: return
            val (position, excerpt) = here
            repository.savePositionDetached(bookId, position, chapterFraction(position.sentenceIndex))
            repository.checkpoint(bookId, position, excerpt, CheckpointReason.LEAVE)
        }

        /** Where the reader is now: the sentence read or highlighted, else the paragraph at the top of the screen. */
        private fun currentSpot(): Pair<ReadingPosition, String>? {
            val s = _state.value
            if (s.sentences.isEmpty()) return null
            val sentence =
                (viewedSentence ?: s.currentSentence.takeIf { it >= 0 } ?: 0).coerceIn(
                    0,
                    s.sentences.lastIndex,
                )
            return ReadingPosition(s.chapterIndex, sentence) to s.sentences[sentence]
        }

        /** Mirrors the service: highlight, play state, and the chapter it moved on to. */
        private fun follow(player: Player) {
            val id = SentenceId.parse(player.currentMediaItem?.mediaId)
            if (id == null || id.bookId != bookId) {
                _state.update { it.copy(isPlaying = false) }
                return
            }
            val playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            if (playing) viewedSentence = null
            if (restored && playing && id.chapter != _state.value.chapterIndex && !_state.value.loading) {
                loadChapter(id.chapter, highlight = id.sentence, stopPlayback = false)
            }
            _state.update {
                it.copy(
                    isPlaying = playing,
                    currentSentence =
                        if (id.chapter ==
                            it.chapterIndex
                        ) {
                            id.sentence
                        } else {
                            it.currentSentence
                        },
                )
            }
        }

        private suspend fun firstChapterWithText(): Int =
            (0 until minOf(chapterCount, MAX_FRONT_MATTER)).firstOrNull {
                repository.chapterText(bookId, it).length > MIN_CHAPTER_CHARS
            } ?: 0

        /**
         * Shows [index]. When the user changes chapter by hand ([stopPlayback]), reading of this
         * book stops so the queue never disagrees with what is on screen.
         */
        fun loadChapter(
            index: Int,
            highlight: Int = -1,
            stopPlayback: Boolean = true,
        ): Job {
            if (index !in 0 until chapterCount) return Job().apply { complete() }
            // Only the newest request may change the screen: two loads finishing out of order showed the wrong chapter.
            // Jumping away by hand (TOC, bookmark, history, chapter buttons): keep the way back.
            if (stopPlayback && restored) {
                currentSpot()?.let { (position, excerpt) ->
                    if (position.chapterIndex != index || position.sentenceIndex != highlight.coerceAtLeast(0)) {
                        repository.checkpoint(bookId, position, excerpt, CheckpointReason.BEFORE_JUMP)
                    }
                }
            }
            loadJob?.cancel()
            viewedSentence = null
            return viewModelScope
                .launch {
                    _state.update { it.copy(loading = true) }
                    val chapter =
                        try {
                            sentenceRepository.chapter(bookId, index)
                        } catch (e: Exception) {
                            Log.e(TAG, "chapter $index failed", e)
                            null
                        }
                    val sentences = chapter?.sentences.orEmpty()
                    if (stopPlayback) {
                        controller?.takeIf { SentenceId.parse(it.currentMediaItem?.mediaId)?.bookId == bookId }?.run {
                            stop()
                            clearMediaItems()
                        }
                    }
                    val current = highlight.takeIf { it in sentences.indices } ?: -1
                    _state.update {
                        withBilingual(
                            it.copy(
                                chapterIndex = index,
                                sentences = sentences,
                                paragraphStarts = chapter?.paragraphStarts.orEmpty(),
                                topicHeadings = chapter?.headings.orEmpty(),
                                images = emptyMap(),
                                pdfPages = null,
                                heading = chapter?.let { c -> headingOf(index, c.sentences, c.paragraphStarts) },
                                currentSentence = current,
                                loading = false,
                                noText = sentences.isEmpty() && !it.scanned,
                                message = null,
                                chapterEdited = repository.hasEdit(bookId, index),
                            ),
                        )
                    }
                    if (stopPlayback) {
                        val sentence = current.coerceAtLeast(0)
                        repository.savePosition(bookId, ReadingPosition(index, sentence), chapterFraction(sentence))
                    }
                    refreshImages()
                    refreshPdfPages()
                }.also { loadJob = it }
        }

        private var imagesJob: Job? = null

        /**
         * Puts the current chapter's images among its paragraphs, or none in the audio mode. Runs apart
         * from the text so a chapter shows at once; the sentences, position and playback are untouched.
         */
        private fun refreshImages() {
            imagesJob?.cancel()
            val s = _state.value
            if (s.readingMode != ReadingMode.STANDARD || s.loading) {
                if (s.images.isNotEmpty()) _state.update { it.copy(images = emptyMap()) }
                return
            }
            val chapter = s.chapterIndex
            imagesJob =
                viewModelScope.launch {
                    val stored = repository.chapterImages(bookId, chapter)
                    val paragraphs =
                        s.paragraphStarts.mapIndexed { p, start ->
                            val end = s.paragraphStarts.getOrNull(p + 1) ?: s.sentences.size
                            s.sentences.subList(start, end).joinToString(" ")
                        }
                    val placed = ImageAnchors.resolve(stored, paragraphs)
                    _state.update { if (it.chapterIndex == chapter) it.copy(images = placed) else it }
                }
        }

        private var pdfJob: Job? = null

        /**
         * For a PDF read normally: which pages the chapter covers and where each starts in the sentences,
         * so the page view can follow the narration. Apart from the text, like the images.
         */
        private fun refreshPdfPages() {
            pdfJob?.cancel()
            val s = _state.value
            if (!s.isPdf || s.readingMode != ReadingMode.STANDARD || s.loading) {
                if (s.pdfPages != null) _state.update { it.copy(pdfPages = null) }
                return
            }
            val chapter = s.chapterIndex
            pdfJob =
                viewModelScope.launch {
                    val pages =
                        runCatching { repository.pdfChapterPages(bookId, chapter, s.sentences, s.paragraphStarts) }
                            .onFailure { Log.w(TAG, "pdf pages of chapter $chapter failed", it) }
                            .getOrNull()
                    _state.update { if (it.chapterIndex == chapter) it.copy(pdfPages = pages) else it }
                }
        }

        /** The page view was scrolled by hand to [sentence] (the first of the page at the top). */
        fun onViewedSentence(sentence: Int) {
            if (!restored || playingThisBook()) return
            val paragraph = _state.value.paragraphStarts.indexOfLast { it <= sentence }.coerceAtLeast(0)
            viewedSentence = sentence
            if (_state.value.viewedParagraph != paragraph) _state.update { it.copy(viewedParagraph = paragraph) }
        }

        /** Switches between the audio and the standard view of this book; playback is not touched. */
        fun setReadingMode(mode: ReadingMode) {
            viewModelScope.launch { readerSettings.setReadingMode(bookId, mode) }
        }

        private fun headingOf(
            chapter: Int,
            sentences: List<String>,
            starts: List<Int>,
        ): ChapterHeading? {
            val tocTitle =
                _state.value.toc
                    .firstOrNull { it.chapterIndex == chapter }
                    ?.title
            val firstParagraph =
                starts.firstOrNull()?.let { start ->
                    val end = starts.getOrNull(1) ?: sentences.size
                    sentences.subList(start, end).joinToString(" ")
                }
            return ChapterHeadings.detect(tocTitle, firstParagraph)
        }

        fun playFrom(sentenceIndex: Int) {
            val c = controller ?: return
            val s = _state.value
            if (s.sentences.isEmpty()) return
            val playingThisChapter =
                SentenceId
                    .parse(
                        c.currentMediaItem?.mediaId,
                    )?.let { it.bookId == bookId && it.chapter == s.chapterIndex } ==
                    true &&
                    c.mediaItemCount == s.sentences.size
            if (playingThisChapter) {
                c.seekTo(sentenceIndex, 0)
            } else {
                val items =
                    ChapterQueue.items(
                        bookId,
                        s.chapterIndex,
                        s.sentences,
                        s.bookTitle,
                        s.chapterTitles.getOrNull(s.chapterIndex),
                        s.paragraphStarts,
                        s.topicHeadings,
                    )
                c.setMediaItems(items, sentenceIndex, 0)
            }
            c.prepare()
            c.play()
        }

        /** Pauses the book (before a preview reads something else aloud). */
        fun pausePlayback() {
            controller?.pause()
        }

        fun togglePlay() {
            val c = controller ?: return
            val ours = SentenceId.parse(c.currentMediaItem?.mediaId)?.bookId == bookId
            when {
                ours && c.playWhenReady -> c.pause()
                ours &&
                    c.playbackState != Player.STATE_ENDED &&
                    SentenceId.parse(c.currentMediaItem?.mediaId)?.chapter == _state.value.chapterIndex -> c.play()
                else -> playFrom(_state.value.currentSentence.coerceAtLeast(0))
            }
        }

        fun next() = controller?.seekToNextMediaItem()

        fun previous() = controller?.seekToPreviousMediaItem()

        /** Cycles through common speeds; the service restarts the current sentence. */
        fun cycleSpeed() {
            val speeds = QUICK_SPEEDS
            val next = speeds.firstOrNull { it > _state.value.speed + EPSILON } ?: speeds.first()
            viewModelScope.launch { settings.setSpeedFor(bookId, next) }
        }

        /** How this bilingual book is read; the player picks it up from the next sentence. */
        fun setBilingual(mode: BilingualMode) = viewModelScope.launch { settings.setBilingual(bookId, mode) }

        /** [s] with the chapter's bilingual detection and the paragraphs the chosen mode skips. */
        private fun withBilingual(s: ReaderUiState): ReaderUiState {
            if (s.sentences.isEmpty()) return s.copy(bilingualDetected = false, skippedParagraphs = emptySet())
            val starts = s.paragraphStarts.ifEmpty { listOf(0) }
            val paragraphs =
                starts.indices.map { p ->
                    s.sentences.subList(starts[p], starts.getOrNull(p + 1) ?: s.sentences.size).joinToString(" ")
                }
            return s.copy(
                bilingualDetected = Bilingual.isBilingual(Bilingual.classify(paragraphs)),
                skippedParagraphs = BilingualPlan.of(s.sentences, s.paragraphStarts, s.bilingualMode).skippedParagraphs,
            )
        }

        /** Gives this book its own speed (starting from the current one), or back to the default speed. */
        fun toggleOwnSpeed() {
            val s = _state.value
            viewModelScope.launch { settings.setBookSpeed(bookId, if (s.ownSpeed) null else s.speed) }
        }

        /** The progress bar was dragged to [paragraph]: read from there if playing, else show it. */
        fun seekParagraph(paragraph: Int) {
            val start = _state.value.paragraphStarts.getOrNull(paragraph) ?: return
            if (playingThisBook()) {
                playFrom(start)
            } else {
                viewedSentence = start
                _state.update { it.copy(currentSentence = start, viewedParagraph = paragraph) }
            }
        }

        /** Jumps to the start of the next paragraph. */
        fun nextParagraph() = jumpParagraph(+1)

        /** Jumps to the start of this paragraph, or of the previous one when already at its start. */
        fun previousParagraph() = jumpParagraph(-1)

        private fun jumpParagraph(direction: Int) {
            val s = _state.value
            if (s.paragraphStarts.isEmpty()) return
            val here = s.currentSentence.coerceAtLeast(0)
            val p = s.paragraphStarts.indexOfLast { it <= here }.coerceAtLeast(0)
            val target =
                if (direction > 0) {
                    s.paragraphStarts.getOrNull(p + 1) ?: return
                } else if (here > s.paragraphStarts[p]) {
                    s.paragraphStarts[p]
                } else {
                    s.paragraphStarts.getOrNull(p - 1) ?: s.paragraphStarts[0]
                }
            playFrom(target)
        }

        /** Bookmarks the sentence being read (or the first one shown). */
        fun addBookmark() {
            val s = _state.value
            if (s.sentences.isEmpty()) return
            val sentence = s.currentSentence.coerceAtLeast(0)
            viewModelScope.launch {
                repository.addBookmark(bookId, ReadingPosition(s.chapterIndex, sentence), s.sentences[sentence])
            }
        }

        /** Bookmarks one chosen sentence of the chapter on screen. */
        fun addBookmarkAt(sentence: Int) {
            val s = _state.value
            val text = s.sentences.getOrNull(sentence) ?: return
            viewModelScope.launch {
                repository.addBookmark(bookId, ReadingPosition(s.chapterIndex, sentence), text)
            }
        }

        /** Saves (or updates) a quote card made in the editor. */
        fun saveQuote(draft: QuoteDraft) {
            viewModelScope.launch { quotes.save(draft.toQuote()) }
        }

        fun deleteBookmark(id: Long) {
            viewModelScope.launch { repository.deleteBookmark(id) }
        }

        /** Shows [position] (from a bookmark or the TOC); reading starts when the user taps play. */
        fun jumpTo(position: ReadingPosition) = loadChapter(position.chapterIndex, highlight = position.sentenceIndex)

        /** [minutes] > 0, [SleepTimer.END_OF_CHAPTER] or [SleepTimer.OFF]. */
        fun setSleepTimer(minutes: Int) {
            controller?.sendCustomCommand(SleepTimer.sessionCommand, SleepTimer.args(minutes))
        }

        fun updateReaderPrefs(transform: (ReaderPrefs) -> ReaderPrefs) {
            viewModelScope.launch { readerSettings.update(transform) }
        }

        override fun onCleared() {
            controller?.release()
        }

        private companion object {
            const val TAG = "Reader"
            const val MIN_CHAPTER_CHARS = 200
            const val MAX_FRONT_MATTER = 5
            const val EPSILON = 0.01f
            val QUICK_SPEEDS = listOf(0.8f, 1f, 1.2f, 1.5f, 2f, 2.5f, 3f)
            const val CONTROLLER_WAIT_MS = 2_000L
        }
    }
