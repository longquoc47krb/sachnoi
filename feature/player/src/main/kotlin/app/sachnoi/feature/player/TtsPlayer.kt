package app.sachnoi.feature.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import app.sachnoi.audio.cache.AudioCache
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.data.ListeningStats
import app.sachnoi.core.data.PerformanceSettings
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.core.data.PronunciationRepository
import app.sachnoi.core.data.SentenceRepository
import app.sachnoi.core.data.voices.VoiceUsage
import app.sachnoi.core.model.CheckpointReason
import app.sachnoi.core.model.PlaybackPrefs
import app.sachnoi.core.model.ReadingPosition
import app.sachnoi.text.normalizer.PauseKind
import app.sachnoi.text.normalizer.PronunciationDictionary
import app.sachnoi.text.normalizer.RepeatedHeadings
import app.sachnoi.tts.onnx.SherpaPiperEngine
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Media3 player that reads a playlist of sentences through the app's own [SpeechPipeline]
 * (engine → PCM → AudioTrack).
 *
 * - Each [MediaItem] is one sentence (`<bookId>/<chapter>/<sentence>`, text in the title), so
 *   controllers get sentence-level highlight and next/previous.
 * - When a book chapter ends it loads the next chapter itself and saves the reading
 *   position, so reading continues with the screen off or the app closed.
 * - Handles audio focus (calls, other apps) and headphones being unplugged.
 * - Voice, speed and pitch come from [PlaybackSettingsRepository]; changing them restarts the
 *   current sentence.
 */
@UnstableApi
class TtsPlayer(
    private val context: Context,
    private val library: LibraryRepository,
    private val sentenceRepository: SentenceRepository,
    private val settings: PlaybackSettingsRepository,
    private val pronunciations: PronunciationRepository,
    cache: AudioCache,
    /** Listening time for Cá nhân › Thống kê. */
    private val stats: ListeningStats? = null,
    /** How hard the app works on this phone: look-ahead, threads, inner pauses, expressiveness. */
    private val performance: PerformanceSettings? = null,
    /** Remembers when each voice was used (for "Dọn dung lượng"). */
    private val voiceUsage: VoiceUsage? = null,
) : SimpleBasePlayer(Looper.getMainLooper()) {
    /** When the time listened was last counted; null while not playing. */
    private var listenMark: Long? = null

    /** Adds the time played since the last mark; [playing] says whether to keep counting. */
    private fun countListening(playing: Boolean) {
        val now = System.currentTimeMillis()
        listenMark?.let { stats?.add((now - it) / MS_PER_SECOND) }
        listenMark = if (playing) now else null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Piper's noise scales for the current expressiveness level; a change reloads the engine. */
    @Volatile private var tuning = PiperTuning.DEFAULT
    private val engines =
        EngineHolder(
            { voiceId -> Engines.create(context, voiceId, tuning, performance?.current?.threads ?: 2) },
            Engines::engineIdOf,
        )

    // User pronunciations: the global ones, and each book's own (which win for that book). Edits
    // take effect from the next sentence synthesized.
    @Volatile private var globalEntries: Map<String, String> = emptyMap()

    @Volatile private var bookEntries: Map<String, Map<String, String>> = emptyMap()

    /** Book being read, for its own dictionary (set from the playlist). */
    @Volatile private var dictionaryBook: String? = null

    @Volatile private var dictionaryCache: Pair<String?, PronunciationDictionary>? = null

    private val dictionary: PronunciationDictionary
        get() {
            val book = dictionaryBook
            dictionaryCache?.takeIf { it.first == book }?.let { return it.second }
            val merged = PronunciationDictionary(globalEntries + (book?.let { bookEntries[it] }.orEmpty()))
            dictionaryCache = book to merged
            return merged
        }
    private val pipeline =
        SpeechPipeline(
            scope,
            engines,
            PipelineListener(),
            plan =
                SpeechText.planner(
                    { dictionary },
                    vietnamizeEnglish = { prefs.vietnamizeEnglish },
                    englishPhonemes = { prefs.englishPhonemes },
                    normalize = { prefs.normalizeText },
                ),
            cache = cache,
            innerPauses = {
                prefs.pauses
                    .takeIf { it.innerPauses && performance?.current?.innerPauses != false }
                    ?.let { p -> { kind: PauseKind -> ReadingGaps.msFor(p, kind) } }
            },
            prefetch = { performance?.current?.prefetch ?: SpeechPipeline.PREFETCH },
        )
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val wakeLock =
        context
            .getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SachNoi:reading")
            .apply { setReferenceCounted(false) }

    private var items: List<MediaItem> = emptyList()
    private var index = 0
    private var playWhenReady = false
    private var playWhenReadyReason = Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
    private var playbackState = Player.STATE_IDLE
    private var prefs = PlaybackPrefs()
    private var lastSaved: SentenceId? = null

    // ---------------------------------------------------------------- sleep timer

    private var sleep = SleepTimer.State()
    private var sleepJob: kotlinx.coroutines.Job? = null

    /** Called whenever the sleep timer changes (the service mirrors it into session extras). */
    var onSleepTimerChanged: ((SleepTimer.State) -> Unit)? = null

    /** [minutes] > 0: pause after that long; [SleepTimer.END_OF_CHAPTER]; [SleepTimer.OFF]. */
    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        sleep =
            when {
                minutes == SleepTimer.END_OF_CHAPTER -> SleepTimer.State(atChapterEnd = true)
                minutes > 0 -> SleepTimer.State(endsAtMillis = System.currentTimeMillis() + minutes * MINUTE_MS)
                else -> SleepTimer.State()
            }
        sleep.endsAtMillis?.let { endsAt ->
            sleepJob =
                scope.launch {
                    kotlinx.coroutines.delay((endsAt - System.currentTimeMillis()).coerceAtLeast(0))
                    sleepNow()
                }
        }
        onSleepTimerChanged?.invoke(sleep)
    }

    private fun sleepNow() {
        if (playWhenReady) checkpoint(CheckpointReason.SLEEP)
        if (playWhenReady) pause(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        setSleepTimer(SleepTimer.OFF)
        invalidateState()
    }

    init {
        scope.launch {
            pronunciations.entries.collect { list ->
                globalEntries = list.associate { it.term to it.spoken }
                dictionaryCache = null
            }
        }
        scope.launch {
            pronunciations.allBooks.collect {
                bookEntries = it
                dictionaryCache = null
            }
        }
        scope.launch {
            settings.prefs.collect { p ->
                val changed = p != prefs
                prefs = p
                val newTuning = Expressiveness.piperTuning(p.expressiveness)
                if (newTuning != tuning) {
                    tuning = newTuning
                    pipeline.cacheTag = newTuning.cacheTag
                    engines.reset()
                }
                if (changed && playWhenReady && pipeline.isRunning) startPipeline()
                invalidateState()
            }
        }
    }

    // ---------------------------------------------------------------- state

    override fun getState(): State {
        val playlist =
            items.mapIndexed { i, item ->
                MediaItemData
                    .Builder("$i:${item.mediaId}")
                    .setMediaItem(item)
                    .build()
            }
        val state = if (items.isEmpty() && playbackState == Player.STATE_READY) Player.STATE_ENDED else playbackState
        return State
            .Builder()
            .setAvailableCommands(COMMANDS)
            .setPlayWhenReady(playWhenReady, playWhenReadyReason)
            .setPlaybackState(state)
            .setPlaylist(playlist)
            .setCurrentMediaItemIndex(if (items.isEmpty()) 0 else index.coerceIn(0, items.lastIndex))
            .setPlaybackParameters(PlaybackParameters(prefs.speedFor(currentBookId()), prefs.pitch))
            .build()
    }

    // ---------------------------------------------------------------- commands

    override fun handlePrepare(): ListenableFuture<*> {
        if (playbackState == Player.STATE_IDLE) playbackState = Player.STATE_READY
        return Futures.immediateVoidFuture()
    }

    override fun handleSetMediaItems(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<*> {
        items = mediaItems
        index = if (startIndex in mediaItems.indices) startIndex else 0
        if (playbackState == Player.STATE_ENDED) playbackState = Player.STATE_READY
        restartOrStop()
        return Futures.immediateVoidFuture()
    }

    override fun handleAddMediaItems(
        index: Int,
        mediaItems: List<MediaItem>,
    ): ListenableFuture<*> {
        val wasEmpty = items.isEmpty()
        items = items.toMutableList().apply { addAll(index.coerceIn(0, size), mediaItems) }
        if (!wasEmpty && index <= this.index) this.index += mediaItems.size
        return Futures.immediateVoidFuture()
    }

    override fun handleRemoveMediaItems(
        fromIndex: Int,
        toIndex: Int,
    ): ListenableFuture<*> {
        val removedCurrent = index in fromIndex until toIndex
        items = items.toMutableList().apply { subList(fromIndex, toIndex).clear() }
        when {
            items.isEmpty() -> {
                pipeline.stop()
                index = 0
                if (playbackState != Player.STATE_IDLE) playbackState = Player.STATE_ENDED
            }
            removedCurrent -> {
                index = fromIndex.coerceAtMost(items.lastIndex)
                restartOrStop()
            }
            index >= toIndex -> index -= toIndex - fromIndex
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleMoveMediaItems(
        fromIndex: Int,
        toIndex: Int,
        newIndex: Int,
    ): ListenableFuture<*> {
        val current = items.getOrNull(index)
        val list = items.toMutableList()
        val moved = list.subList(fromIndex, toIndex).toList()
        list.subList(fromIndex, toIndex).clear()
        list.addAll(newIndex.coerceIn(0, list.size), moved)
        items = list
        if (current != null) index = items.indexOf(current).coerceAtLeast(0)
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) {
            play(
                Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,
            )
        } else {
            pause(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: Int,
    ): ListenableFuture<*> {
        if (mediaItemIndex in items.indices) index = mediaItemIndex
        if (playbackState == Player.STATE_ENDED) playbackState = Player.STATE_READY
        restartOrStop()
        savePosition()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        // Persisted; the settings flow applies it (and restarts the sentence) here and in the UI.
        val bookId = currentBookId()
        scope.launch {
            settings.setSpeedFor(bookId, playbackParameters.speed)
            settings.setPitch(playbackParameters.pitch)
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        pause(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        pipeline.stop()
        playbackState = Player.STATE_IDLE
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        countListening(playing = false)
        lastSaved = null
        savePosition()
        checkpoint(CheckpointReason.STOP)
        pipeline.stop()
        abandonFocus()
        unregisterNoisy()
        wakeLock.release()
        engines.release()
        sleepJob?.cancel()
        scope.cancel()
        return Futures.immediateVoidFuture()
    }

    // ---------------------------------------------------------------- playback control

    private fun play(reason: Int) {
        if (items.isEmpty()) return
        if (!requestFocus()) {
            Log.w(TAG, "audio focus denied")
            return
        }
        playWhenReady = true
        playWhenReadyReason = reason
        if (playbackState == Player.STATE_ENDED) {
            index = 0
            playbackState = Player.STATE_READY
        }
        if (playbackState == Player.STATE_IDLE) playbackState = Player.STATE_READY
        if (pipeline.isRunning) pipeline.resume() else startPipeline()
        countListening(playing = true)
        registerNoisy()
        wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS)
    }

    private fun pause(
        reason: Int,
        keepFocus: Boolean = false,
    ) {
        if (playWhenReady) checkpoint(CheckpointReason.PAUSE)
        countListening(playing = false)
        playWhenReady = false
        playWhenReadyReason = reason
        pipeline.pause()
        if (!keepFocus) abandonFocus()
        unregisterNoisy()
        wakeLock.release()
    }

    private fun restartOrStop() {
        if (playWhenReady && playbackState == Player.STATE_READY) startPipeline() else pipeline.stop()
    }

    private fun startPipeline() {
        if (items.isEmpty()) return
        val texts =
            items.map {
                it.mediaMetadata.title
                    ?.toString()
                    .orEmpty()
            }
        val first = SentenceId.parse(items.first().mediaId)
        dictionaryBook = first?.bookId
        val paragraphStarts = items.indices.filter { i -> i == 0 || ChapterQueue.isParagraphStart(items[i]) }
        val topic = { i: Int -> items.getOrNull(i)?.let(ChapterQueue::isTopicHeading) == true }
        val paragraphStart = { i: Int -> items.getOrNull(i)?.let(ChapterQueue::isParagraphStart) == true }
        val bilingual = BilingualPlan.of(texts, paragraphStarts, first?.bookId?.let { prefs.bilingual[it] })
        val gaps =
            ReadingGaps
                .of(
                    texts,
                    paragraphStart,
                    prefs.pauses,
                    chapterEnd = bilingual.order == null,
                    topicHeading = topic,
                ).toMutableList()
        // Read in another order: the chapter pause goes after the sentence read last.
        bilingual.order?.lastOrNull()?.let { last ->
            gaps[last] = maxOf(gaps[last], prefs.pauses[app.sachnoi.core.model.PauseType.CHAPTER])
        }
        val headings =
            if (prefs.skipRepeatedHeadings) {
                val bookTitle =
                    items
                        .first()
                        .mediaMetadata.artist
                        ?.toString()
                RepeatedHeadings.skipped(texts, bookTitle, firstChapter = first?.chapter == 0)
            } else {
                emptySet()
            }
        // The sentence the listener chose is always read, even a repeated heading or the other language.
        val skip = headings + bilingual.skip - index
        if (prefs.voiceId.startsWith(SherpaPiperEngine.VOICE_PREFIX)) {
            voiceUsage?.touch(SherpaPiperEngine.dirOf(prefs.voiceId))
        }
        pipeline.start(
            texts,
            index,
            prefs.voiceId,
            prefs.speedFor(first?.bookId),
            prefs.pitch,
            englishVoiceId = englishVoiceFor(prefs),
            expressiveness =
                Expressiveness.intensity(
                    prefs.expressiveness.coerceAtMost(performance?.current?.maxExpressiveness ?: Int.MAX_VALUE),
                ),
            gaps = gaps,
            skip = skip,
            volume = prefs.volume,
            order = bilingual.order,
            structure = ReadingGaps.headingStyles(texts, paragraphStart, topic),
        )
    }

    private fun currentBookId(): String? = SentenceId.parse(items.getOrNull(index)?.mediaId)?.bookId

    private inner class PipelineListener : SpeechPipeline.Listener {
        override fun onSentenceStart(index: Int) {
            if (playWhenReady) countListening(playing = true)
            this@TtsPlayer.index = index
            invalidateState()
            savePosition()
            val now = System.currentTimeMillis()
            if (now - lastPeriodicCheckpoint >= PERIODIC_CHECKPOINT_MS) {
                lastPeriodicCheckpoint = now
                checkpoint(CheckpointReason.PERIODIC)
            }
        }

        override fun onFinished() {
            if (sleep.atChapterEnd) {
                // Stop at the chapter end but queue the next chapter, so "play" goes on from there.
                continueWithNextChapter(autoPlay = false)
                pause(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                setSleepTimer(SleepTimer.OFF)
                invalidateState()
            } else if (!continueWithNextChapter()) {
                finishPlayback()
            }
        }

        override fun onSentenceFailed(
            index: Int,
            error: Throwable,
        ) {
            Log.w(TAG, "skipped sentence $index: ${error.message}")
        }
    }

    private fun finishPlayback() {
        countListening(playing = false)
        playWhenReady = false
        playWhenReadyReason = Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM
        playbackState = Player.STATE_ENDED
        abandonFocus()
        unregisterNoisy()
        wakeLock.release()
        invalidateState()
    }

    /** Loads the next non-empty chapter of the book being read. Returns false if there is none. */
    private fun continueWithNextChapter(autoPlay: Boolean = true): Boolean {
        val last = SentenceId.parse(items.lastOrNull()?.mediaId) ?: return false
        scope.launch {
            try {
                val book = library.book(last.bookId)
                val titles = library.chapterTitles(last.bookId)
                var next = last.chapter + 1
                while (book != null && next < book.chapterCount) {
                    val chapter = sentenceRepository.chapter(last.bookId, next)
                    if (chapter.sentences.isNotEmpty()) {
                        items =
                            ChapterQueue.items(
                                last.bookId,
                                next,
                                chapter.sentences,
                                book.title,
                                titles.getOrNull(next),
                                chapter.paragraphStarts,
                                chapter.headings,
                            )
                        index = 0
                        if (autoPlay && playWhenReady) startPipeline() else pipeline.stop()
                        invalidateState()
                        savePosition()
                        checkpoint(CheckpointReason.CHAPTER)
                        return@launch
                    }
                    next++
                }
                finishPlayback()
            } catch (e: Exception) {
                Log.e(TAG, "next chapter failed", e)
                finishPlayback()
            }
        }
        return true
    }

    private fun savePosition() {
        val id = SentenceId.parse(items.getOrNull(index)?.mediaId) ?: return
        if (id == lastSaved) return
        lastSaved = id
        // App scope: a write started here must finish even if the service is going away.
        library.savePositionDetached(id.bookId, ReadingPosition(id.chapter, id.sentence), (index + 1f) / items.size)
    }

    private var lastPeriodicCheckpoint = System.currentTimeMillis()

    /** Adds the sentence being read to the book's reading history. */
    private fun checkpoint(reason: CheckpointReason) {
        val item = items.getOrNull(index) ?: return
        val id = SentenceId.parse(item.mediaId) ?: return
        library.checkpoint(
            id.bookId,
            ReadingPosition(id.chapter, id.sentence),
            item.mediaMetadata.title
                ?.toString()
                .orEmpty(),
            reason,
        )
    }

    // ---------------------------------------------------------------- audio focus & noisy

    private var resumeOnFocusGain = false

    private val focusRequest: AudioFocusRequest =
        AudioFocusRequest
            .Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes
                    .Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            // Speech is not ducked: half-volume narration under a navigation prompt is useless.
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener(::onFocusChange, Handler(Looper.getMainLooper()))
            .build()

    private fun requestFocus(): Boolean =
        audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

    private fun abandonFocus() {
        resumeOnFocusGain = false
        audioManager.abandonAudioFocusRequest(focusRequest)
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                if (playWhenReady) pause(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
                invalidateState()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                // A call, an alarm, a navigation prompt: pause and come back when it is over.
                if (playWhenReady) {
                    pause(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS, keepFocus = true)
                    resumeOnFocusGain = true
                    invalidateState()
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    play(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
                    invalidateState()
                }
            }
        }
    }

    private val noisyReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && playWhenReady) {
                    pause(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
                    invalidateState()
                }
            }
        }
    private var noisyRegistered = false

    private fun registerNoisy() {
        if (noisyRegistered) return
        ContextCompat.registerReceiver(
            context,
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        noisyRegistered = true
    }

    private fun unregisterNoisy() {
        if (!noisyRegistered) return
        runCatching { context.unregisterReceiver(noisyReceiver) }
        noisyRegistered = false
    }

    private companion object {
        const val PERIODIC_CHECKPOINT_MS = 5 * 60_000L
        const val TAG = "TtsPlayer"
        const val WAKE_LOCK_TIMEOUT_MS = 3 * 60 * 60 * 1000L
        const val MINUTE_MS = 60_000L
        const val MS_PER_SECOND = 1_000L
        val COMMANDS: Player.Commands =
            Player.Commands
                .Builder()
                .addAll(
                    Player.COMMAND_PLAY_PAUSE,
                    Player.COMMAND_PREPARE,
                    Player.COMMAND_STOP,
                    Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
                    Player.COMMAND_SEEK_TO_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    Player.COMMAND_SET_SPEED_AND_PITCH,
                    Player.COMMAND_SET_MEDIA_ITEM,
                    Player.COMMAND_CHANGE_MEDIA_ITEMS,
                    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_GET_TIMELINE,
                    Player.COMMAND_GET_METADATA,
                    Player.COMMAND_RELEASE,
                ).build()
    }
}

/** The English voice to switch to, or null when English is read by the main voice (off, or Piper "Việt hoá"). */
internal fun englishVoiceFor(prefs: PlaybackPrefs): String? =
    when {
        !prefs.autoLanguage -> null
        prefs.vietnamizeEnglish && prefs.voiceId.startsWith(app.sachnoi.tts.onnx.SherpaPiperEngine.VOICE_PREFIX) -> null
        else -> prefs.englishVoiceId
    }
