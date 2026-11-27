package app.sachnoi.feature.reader

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.sachnoi.core.model.BookFormat
import app.sachnoi.feature.player.PlaybackService
import app.sachnoi.parser.api.BookParser
import app.sachnoi.parser.api.ParsedBook
import app.sachnoi.parser.epub.EpubParser
import app.sachnoi.parser.pdf.PdfParser
import app.sachnoi.text.normalizer.SentenceSplitter
import app.sachnoi.text.normalizer.UnicodeNormalizer
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import kotlin.system.measureTimeMillis

data class ReaderUiState(
    val bookTitle: String? = null,
    val chapterTitles: List<String> = emptyList(),
    val chapterIndex: Int = 0,
    val sentences: List<String> = emptyList(),
    val currentSentence: Int = -1,
    val isPlaying: Boolean = false,
    val loading: Boolean = false,
    val message: String? = null,
    val testFiles: List<File> = emptyList(),
    val report: String? = null,
)

/** Phase 0 PoC: open EPUB/PDF, split into sentences, read with Android TTS in the media service. */
@UnstableApi
@HiltViewModel
class ReaderViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : ViewModel() {
        private val _state = MutableStateFlow(ReaderUiState())
        val state: StateFlow<ReaderUiState> = _state.asStateFlow()

        private val splitter = SentenceSplitter()
        private var book: ParsedBook? = null
        private var controller: MediaController? = null

        /** adb push files here: /sdcard/Android/data/<app id>/files/books */
        val testDir: File? = context.getExternalFilesDir("books")

        init {
            refreshTestFiles()
            viewModelScope.launch { connect() }
        }

        private suspend fun connect() {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            val c = MediaController.Builder(context, token).buildAsync().await()
            controller = c
            c.addListener(
                object : Player.Listener {
                    override fun onEvents(
                        player: Player,
                        events: Player.Events,
                    ) {
                        _state.update {
                            it.copy(
                                isPlaying =
                                    player.isPlaying ||
                                        (player.playWhenReady && player.playbackState != Player.STATE_ENDED),
                                currentSentence = if (player.mediaItemCount > 0) player.currentMediaItemIndex else -1,
                            )
                        }
                    }
                },
            )
        }

        fun refreshTestFiles() {
            val files =
                testDir
                    ?.walkTopDown()
                    ?.filter { it.isFile && BookFormat.fromFileName(it.name) in SUPPORTED }
                    ?.sortedBy { it.path }
                    ?.toList()
                    .orEmpty()
            _state.update { it.copy(testFiles = files) }
        }

        fun openUri(uri: Uri) {
            viewModelScope.launch {
                val file =
                    withContext(Dispatchers.IO) {
                        val name = displayName(uri) ?: "book"
                        val dest = File(context.cacheDir, "opened/$name").apply { parentFile?.mkdirs() }
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            dest.outputStream().use { input.copyTo(it) }
                        }
                        dest
                    }
                openFile(file)
            }
        }

        fun openFile(file: File) {
            viewModelScope.launch {
                _state.update { it.copy(loading = true, message = null, report = null) }
                try {
                    val opened = withContext(Dispatchers.IO) { parserFor(file).open(file) }
                    book?.close()
                    book = opened
                    controller?.run {
                        stop()
                        clearMediaItems()
                    }
                    val titles =
                        List(opened.chapterCount) { i ->
                            opened.toc.firstOrNull { it.chapterIndex == i && it.title.isNotBlank() }?.title
                                ?: "Phần ${i + 1}"
                        }
                    _state.update { it.copy(bookTitle = opened.metadata.title, chapterTitles = titles) }
                    loadChapter(firstChapterWithText(opened))
                } catch (e: Exception) {
                    Log.e(TAG, "open failed", e)
                    _state.update { it.copy(loading = false, message = "Không mở được: ${e.message}") }
                }
            }
        }

        private suspend fun firstChapterWithText(b: ParsedBook): Int =
            withContext(Dispatchers.IO) {
                (0 until minOf(b.chapterCount, 5)).firstOrNull { b.chapterText(it).length > MIN_CHAPTER_CHARS } ?: 0
            }

        fun loadChapter(index: Int) {
            val b = book ?: return
            viewModelScope.launch {
                _state.update { it.copy(loading = true) }
                val sentences = withContext(Dispatchers.Default) { sentencesOf(b.chapterText(index)) }
                controller?.run {
                    stop()
                    clearMediaItems()
                }
                _state.update {
                    it.copy(
                        chapterIndex = index,
                        sentences = sentences,
                        currentSentence = -1,
                        loading = false,
                        message = if (sentences.isEmpty()) NO_TEXT_MESSAGE else null,
                    )
                }
            }
        }

        fun playFrom(sentenceIndex: Int) {
            val c = controller ?: return
            val s = _state.value
            if (s.sentences.isEmpty()) return
            val sameQueue = c.mediaItemCount == s.sentences.size
            if (!sameQueue) {
                val items =
                    s.sentences.mapIndexed { i, text ->
                        MediaItem
                            .Builder()
                            .setMediaId("c${s.chapterIndex}s$i")
                            .setMediaMetadata(
                                MediaMetadata
                                    .Builder()
                                    .setTitle(text)
                                    .setArtist(s.bookTitle)
                                    .setAlbumTitle(s.chapterTitles.getOrNull(s.chapterIndex))
                                    .build(),
                            ).build()
                    }
                c.setMediaItems(items, sentenceIndex, 0)
            } else {
                c.seekTo(sentenceIndex, 0)
            }
            c.prepare()
            c.play()
        }

        fun togglePlay() {
            val c = controller ?: return
            when {
                c.isPlaying || c.playWhenReady -> c.pause()
                c.mediaItemCount == 0 -> playFrom(0)
                else -> c.play()
            }
        }

        fun closeBook() {
            controller?.run {
                stop()
                clearMediaItems()
            }
            book?.close()
            book = null
            refreshTestFiles()
            _state.update { ReaderUiState(testFiles = it.testFiles, report = it.report) }
        }

        fun next() = controller?.seekToNextMediaItem()

        fun previous() = controller?.seekToPreviousMediaItem()

        /** Parses every chapter of every test file; logs a table to logcat (tag ReaderPoC). */
        fun scanTestFiles() {
            viewModelScope.launch {
                _state.update { it.copy(loading = true, report = null, message = null) }
                val lines = mutableListOf("%-38s %4s %8s %6s %6s".format("file", "chap", "chars", "sent", "ms"))
                withContext(Dispatchers.IO) {
                    for (file in _state.value.testFiles) {
                        var chapters = 0
                        var chars = 0
                        var sentences = 0
                        var error: String? = null
                        val ms =
                            measureTimeMillis {
                                try {
                                    parserFor(file).open(file).use { b ->
                                        chapters = b.chapterCount
                                        repeat(b.chapterCount) { i ->
                                            val text = b.chapterText(i)
                                            chars += text.length
                                            sentences += sentencesOf(text).size
                                        }
                                    }
                                } catch (e: Exception) {
                                    error = e.message
                                }
                            }
                        val line =
                            error?.let { "%-38s ERROR %s".format(file.name.take(38), it) }
                                ?: "%-38s %4d %8d %6d %6d".format(file.name.take(38), chapters, chars, sentences, ms)
                        Log.i(TAG, line)
                        lines += line
                    }
                }
                _state.update { it.copy(loading = false, report = lines.joinToString("\n")) }
            }
        }

        private fun sentencesOf(text: String): List<String> =
            text
                .lineSequence()
                .map { UnicodeNormalizer.normalize(it) }
                .flatMap { line -> splitter.split(line).map { it.text } }
                .toList()

        private fun parserFor(file: File): BookParser =
            when (BookFormat.fromFileName(file.name)) {
                BookFormat.EPUB -> EpubParser()
                BookFormat.PDF -> PdfParser(context)
                else -> throw IllegalArgumentException("Chưa hỗ trợ định dạng: ${file.extension}")
            }

        private fun displayName(uri: Uri): String? =
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }

        override fun onCleared() {
            controller?.release()
            book?.close()
        }

        private companion object {
            const val TAG = "ReaderPoC"
            const val MIN_CHAPTER_CHARS = 200
            const val NO_TEXT_MESSAGE = "Chương này không có text (PDF scan cần OCR — Phase 3)."
            val SUPPORTED = setOf(BookFormat.EPUB, BookFormat.PDF)
        }
    }
