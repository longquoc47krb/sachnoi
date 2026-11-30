package app.sachnoi.feature.reader

import android.content.ComponentName
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.core.data.SentenceRepository
import app.sachnoi.core.model.ReadingPosition
import app.sachnoi.feature.player.ChapterQueue
import app.sachnoi.feature.player.PlaybackService
import app.sachnoi.feature.player.SentenceId
import app.sachnoi.feature.player.SleepTimer
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What is loaded in the player, for the mini player and the listening screen. */
data class NowPlayingState(
    val bookId: String? = null,
    val title: String = "",
    val author: String = "",
    val coverPath: String? = null,
    val chapterIndex: Int = 0,
    val chapterCount: Int = 0,
    val chapterTitle: String = "",
    val chapterTitles: List<String> = emptyList(),
    val sentence: Int = 0,
    val sentenceCount: Int = 0,
    val isPlaying: Boolean = false,
    val speed: Float = 1f,
    /** Estimated time into the chapter and its length, in seconds (speech has no fixed duration). */
    val elapsedSeconds: Int = 0,
    val totalSeconds: Int = 0,
    val sleep: SleepTimer.State = SleepTimer.State(),
) {
    val active: Boolean get() = bookId != null && sentenceCount > 0
}

/**
 * The player as the whole app sees it (mini player, listening screen, "Tiếp tục nghe"). Times are
 * estimated from the text: about [CHARS_PER_SECOND] characters a second at 1×, plus the pauses;
 * seeking by seconds moves by whole sentences.
 */
@HiltViewModel
class NowPlayingViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val library: LibraryRepository,
        private val sentences: SentenceRepository,
        private val settings: PlaybackSettingsRepository,
    ) : ViewModel() {
        private val _state = MutableStateFlow(NowPlayingState())
        val state: StateFlow<NowPlayingState> = _state.asStateFlow()

        private var controller: MediaController? = null
        private val ready = CompletableDeferred<MediaController>()

        /** Estimated seconds of each sentence of the loaded chapter at 1×. */
        private var durations: DoubleArray = DoubleArray(0)
        private var loadedChapterKey: String? = null
        private var bookJob: Job? = null

        init {
            viewModelScope.launch { connect() }
            viewModelScope.launch {
                settings.prefs.collect { p ->
                    _state.update { it.copy(speed = p.speedFor(it.bookId)) }
                    updateTimes()
                }
            }
        }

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
                            ) = _state.update { it.copy(sleep = SleepTimer.State.fromExtras(extras)) }
                        },
                    ).buildAsync()
                    .await()
            controller = c
            _state.update { it.copy(sleep = SleepTimer.State.fromExtras(c.sessionExtras)) }
            c.addListener(
                object : Player.Listener {
                    override fun onEvents(
                        player: Player,
                        events: Player.Events,
                    ) = follow(player)
                },
            )
            ready.complete(c)
            follow(c)
        }

        private fun follow(p: Player) {
            val id = SentenceId.parse(p.currentMediaItem?.mediaId)
            if (id == null) {
                _state.update { NowPlayingState(speed = it.speed, sleep = it.sleep) }
                loadedChapterKey = null
                return
            }
            val key = "${id.bookId}/${id.chapter}/${p.mediaItemCount}"
            if (key != loadedChapterKey) {
                loadedChapterKey = key
                durations =
                    DoubleArray(p.mediaItemCount) { i ->
                        val text =
                            p
                                .getMediaItemAt(i)
                                .mediaMetadata.title
                                ?.length ?: 0
                        text / CHARS_PER_SECOND + PAUSE_SECONDS
                    }
            }
            val bookChanged = _state.value.bookId != id.bookId
            _state.update {
                it.copy(
                    bookId = id.bookId,
                    chapterIndex = id.chapter,
                    chapterTitle =
                        p.currentMediaItem
                            ?.mediaMetadata
                            ?.albumTitle
                            ?.toString()
                            .orEmpty(),
                    sentence = id.sentence,
                    sentenceCount = p.mediaItemCount,
                    isPlaying = p.playWhenReady,
                )
            }
            if (bookChanged) loadBook(id.bookId)
            updateTimes()
        }

        private fun loadBook(bookId: String) {
            bookJob?.cancel()
            bookJob =
                viewModelScope.launch {
                    val titles = library.chapterTitles(bookId)
                    val speed = settings.prefs.first().speedFor(bookId)
                    library.observeBook(bookId).collect { book ->
                        _state.update {
                            it.copy(
                                title = book?.title.orEmpty(),
                                author = book?.authors?.firstOrNull().orEmpty(),
                                coverPath = book?.coverPath,
                                chapterCount = book?.chapterCount ?: titles.size,
                                chapterTitles = titles,
                                speed = speed,
                            )
                        }
                    }
                }
        }

        private fun updateTimes() {
            val s = _state.value
            val speed = s.speed.coerceAtLeast(MIN_SPEED)
            val before = durations.take(s.sentence.coerceAtMost(durations.size)).sum()
            _state.update {
                it.copy(elapsedSeconds = (before / speed).toInt(), totalSeconds = (durations.sum() / speed).toInt())
            }
        }

        fun togglePlay() {
            val c = controller ?: return
            if (c.playWhenReady) c.pause() else c.play()
        }

        /** Moves by about [seconds] (negative: back), sentence by sentence. */
        fun skipSeconds(seconds: Int) {
            val c = controller ?: return
            if (durations.isEmpty()) return
            val speed = _state.value.speed.coerceAtLeast(MIN_SPEED)
            var i = c.currentMediaItemIndex
            var moved = 0.0
            if (seconds < 0) {
                while (i > 0 && moved < -seconds) moved += durations[--i] / speed
            } else {
                while (i < durations.lastIndex && moved < seconds) moved += durations[i++] / speed
            }
            c.seekTo(i, 0)
        }

        /** Jumps to [fraction] (0..1) of the chapter's estimated length. */
        fun seekTo(fraction: Float) {
            val c = controller ?: return
            if (durations.isEmpty()) return
            val target = durations.sum() * fraction.coerceIn(0f, 1f)
            var acc = 0.0
            var i = 0
            while (i < durations.lastIndex && acc + durations[i] <= target) acc += durations[i++]
            c.seekTo(i, 0)
        }

        fun setSpeed(speed: Float) = viewModelScope.launch { settings.setSpeedFor(_state.value.bookId, speed) }

        /** [minutes] > 0, [SleepTimer.END_OF_CHAPTER] or [SleepTimer.OFF]. */
        fun setSleepTimer(minutes: Int) {
            controller?.sendCustomCommand(SleepTimer.sessionCommand, SleepTimer.args(minutes))
        }

        /** Plays [chapter] of the loaded book from its start. */
        fun playChapter(chapter: Int) {
            val bookId = _state.value.bookId ?: return
            viewModelScope.launch { play(bookId, ReadingPosition(chapter, 0)) }
        }

        /**
         * "Tiếp tục nghe": plays [bookId] from where it was left (or from the sentence being read if
         * it is already loaded).
         */
        fun resume(bookId: String) {
            viewModelScope.launch {
                val c = ready.await()
                if (SentenceId.parse(c.currentMediaItem?.mediaId)?.bookId == bookId) {
                    c.play()
                    return@launch
                }
                val position = library.position(bookId) ?: ReadingPosition(0, 0)
                library.markOpened(bookId)
                play(bookId, position)
            }
        }

        private suspend fun play(
            bookId: String,
            position: ReadingPosition,
        ) {
            val c = ready.await()
            val book = library.book(bookId) ?: return
            var chapterIndex = position.chapterIndex.coerceIn(0, (book.chapterCount - 1).coerceAtLeast(0))
            var chapter = sentences.chapter(bookId, chapterIndex)
            var sentence = position.sentenceIndex
            // An empty chapter (an image page): go on to the next one with text.
            while (chapter.sentences.isEmpty() && chapterIndex < book.chapterCount - 1) {
                chapter = sentences.chapter(bookId, ++chapterIndex)
                sentence = 0
            }
            if (chapter.sentences.isEmpty()) return
            val items =
                ChapterQueue.items(
                    bookId,
                    chapterIndex,
                    chapter.sentences,
                    book.title,
                    library.chapterTitles(bookId).getOrNull(chapterIndex),
                    chapter.paragraphStarts,
                    chapter.headings,
                )
            c.setMediaItems(items, sentence.coerceIn(0, items.lastIndex), 0)
            c.prepare()
            c.play()
        }

        override fun onCleared() {
            controller?.release()
        }

        companion object {
            /** Average Vietnamese speech at 1× (syllables are short words): about 15 characters a second. */
            const val CHARS_PER_SECOND = 15.0
            private const val PAUSE_SECONDS = 0.35
            private const val MIN_SPEED = 0.25f
            val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
        }
    }

/** "12:35" or "1:02:05". */
fun formatDuration(seconds: Int): String {
    val s = seconds.coerceAtLeast(0)
    val h = s / 3600
    val m = s % 3600 / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
