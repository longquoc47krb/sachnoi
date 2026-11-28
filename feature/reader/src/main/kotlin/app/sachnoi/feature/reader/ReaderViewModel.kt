package app.sachnoi.feature.reader

import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.model.ReadingPosition
import app.sachnoi.feature.player.PlaybackService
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
import javax.inject.Inject

data class ReaderUiState(
    val bookTitle: String = "",
    val chapterTitles: List<String> = emptyList(),
    val chapterIndex: Int = 0,
    val sentences: List<String> = emptyList(),
    val currentSentence: Int = -1,
    val isPlaying: Boolean = false,
    val loading: Boolean = true,
    val message: String? = null,
)

/**
 * Reads one library book: chapter text → sentences → TTS queue in [PlaybackService].
 * The position (chapter, sentence) is saved on every sentence change and restored on open.
 */
@UnstableApi
@HiltViewModel
class ReaderViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val repository: LibraryRepository,
        savedState: SavedStateHandle,
    ) : ViewModel() {
        val bookId: String = checkNotNull(savedState["bookId"]) { "bookId missing" }

        private val _state = MutableStateFlow(ReaderUiState())
        val state: StateFlow<ReaderUiState> = _state.asStateFlow()

        private val splitter = SentenceSplitter()
        private var chapterCount = 0
        private var controller: MediaController? = null
        private var lastSaved: ReadingPosition? = null

        init {
            viewModelScope.launch {
                try {
                    val meta = checkNotNull(repository.book(bookId)) { "Sách không còn trong thư viện" }
                    repository.markOpened(bookId)
                    chapterCount = meta.chapterCount
                    val titles = repository.chapterTitles(bookId)
                    _state.update { it.copy(bookTitle = meta.title, chapterTitles = titles) }
                    val saved = repository.position(bookId)
                    val start = saved ?: ReadingPosition(firstChapterWithText(), 0)
                    loadChapter(start.chapterIndex, highlight = start.sentenceIndex)
                } catch (e: Exception) {
                    Log.e(TAG, "open failed", e)
                    _state.update { it.copy(loading = false, message = "Không mở được sách: ${e.message}") }
                }
            }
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
                        val ours = player.currentMediaItem?.mediaId?.startsWith("$bookId/") == true
                        if (!ours) {
                            _state.update { it.copy(isPlaying = false) }
                            return
                        }
                        val index = player.currentMediaItemIndex
                        _state.update {
                            it.copy(
                                isPlaying = player.playWhenReady && player.playbackState != Player.STATE_ENDED,
                                currentSentence = index,
                            )
                        }
                        savePosition(_state.value.chapterIndex, index)
                        if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) &&
                            player.playbackState == Player.STATE_ENDED
                        ) {
                            onChapterFinished()
                        }
                    }
                },
            )
        }

        private suspend fun firstChapterWithText(): Int =
            (0 until minOf(chapterCount, MAX_FRONT_MATTER)).firstOrNull {
                repository.chapterText(bookId, it).length > MIN_CHAPTER_CHARS
            } ?: 0

        fun loadChapter(
            index: Int,
            highlight: Int = -1,
            autoPlay: Boolean = false,
        ) {
            if (index !in 0 until chapterCount) return
            viewModelScope.launch {
                _state.update { it.copy(loading = true) }
                val text =
                    try {
                        repository.chapterText(bookId, index)
                    } catch (e: Exception) {
                        Log.e(TAG, "chapter $index failed", e)
                        ""
                    }
                val sentences = withContext(Dispatchers.Default) { sentencesOf(text) }
                controller?.run {
                    if (currentMediaItem?.mediaId?.startsWith("$bookId/") == true) {
                        stop()
                        clearMediaItems()
                    }
                }
                val current = highlight.takeIf { it in sentences.indices } ?: -1
                _state.update {
                    it.copy(
                        chapterIndex = index,
                        sentences = sentences,
                        currentSentence = current,
                        loading = false,
                        message = if (sentences.isEmpty()) NO_TEXT_MESSAGE else null,
                    )
                }
                savePosition(index, current.coerceAtLeast(0))
                if (autoPlay && sentences.isNotEmpty()) playFrom(0)
            }
        }

        private fun onChapterFinished() {
            val s = _state.value
            if (s.chapterIndex < s.chapterTitles.lastIndex) loadChapter(s.chapterIndex + 1, autoPlay = true)
        }

        fun playFrom(sentenceIndex: Int) {
            val c = controller ?: return
            val s = _state.value
            if (s.sentences.isEmpty()) return
            val prefix = "$bookId/${s.chapterIndex}/"
            val sameQueue =
                c.mediaItemCount == s.sentences.size && c.currentMediaItem?.mediaId?.startsWith(prefix) == true
            if (!sameQueue) {
                val items =
                    s.sentences.mapIndexed { i, text ->
                        MediaItem
                            .Builder()
                            .setMediaId("$prefix$i")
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
            val ours = c.currentMediaItem?.mediaId?.startsWith("$bookId/") == true
            when {
                ours && c.playWhenReady -> c.pause()
                ours && c.playbackState != Player.STATE_ENDED -> c.play()
                else -> playFrom(_state.value.currentSentence.coerceAtLeast(0))
            }
        }

        fun next() = controller?.seekToNextMediaItem()

        fun previous() = controller?.seekToPreviousMediaItem()

        private fun savePosition(
            chapter: Int,
            sentence: Int,
        ) {
            val position = ReadingPosition(chapter, sentence)
            if (position == lastSaved) return
            lastSaved = position
            viewModelScope.launch { repository.savePosition(bookId, position) }
        }

        private fun sentencesOf(text: String): List<String> =
            text
                .lineSequence()
                .map { UnicodeNormalizer.normalize(it) }
                .flatMap { line -> splitter.split(line).map { it.text } }
                .toList()

        override fun onCleared() {
            controller?.release()
        }

        private companion object {
            const val TAG = "Reader"
            const val MIN_CHAPTER_CHARS = 200
            const val MAX_FRONT_MATTER = 5
            const val NO_TEXT_MESSAGE = "Chương này không có chữ để đọc (có thể là trang ảnh hoặc PDF scan)."
        }
    }
