package app.sachnoi.feature.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import app.sachnoi.tts.system.SystemTts
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Media3 player that reads a playlist of sentences with Android TTS.
 *
 * Each [MediaItem] is one sentence; its text is [MediaItem.mediaMetadata] title.
 * The current media item index is the sentence being spoken, so controllers (UI,
 * notification, headset buttons) get sentence-level highlight and next/previous.
 */
@UnstableApi
class TtsPlayer(
    context: Context,
) : SimpleBasePlayer(Looper.getMainLooper()) {
    private val tts = SystemTts(context)
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val wakeLock =
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SachNoi:tts")
            .apply { setReferenceCounted(false) }

    private var items: List<MediaItem> = emptyList()
    private var index = 0
    private var playWhenReady = false
    private var playbackState = Player.STATE_IDLE
    private var speed = 1f

    /** Bumped on every (re)queue so callbacks from flushed utterances are ignored. */
    private var generation = 0

    init {
        tts.listener =
            object : SystemTts.Listener {
                override fun onStart(utteranceId: String) = post(utteranceId) { i -> index = i }

                override fun onDone(utteranceId: String) =
                    post(utteranceId) { i ->
                        if (i == items.lastIndex) {
                            playWhenReady = false
                            playbackState = Player.STATE_ENDED
                            wakeLock.release()
                        }
                    }

                override fun onError(
                    utteranceId: String,
                    errorCode: Int,
                ) {
                    Log.w(TAG, "TTS error $errorCode for $utteranceId")
                    onDone(utteranceId)
                }
            }
    }

    private fun post(
        utteranceId: String,
        block: (Int) -> Unit,
    ) {
        val (gen, i) = utteranceId.split(':').map { it.toInt() }
        main.post {
            if (gen == generation) {
                block(i)
                invalidateState()
            }
        }
    }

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
            .setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(state)
            .setPlaylist(playlist)
            .setCurrentMediaItemIndex(if (items.isEmpty()) 0 else index.coerceIn(0, items.lastIndex))
            .setPlaybackParameters(PlaybackParameters(speed))
            .build()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        val done = SettableFuture.create<Unit>()
        scope.launch {
            val ok = tts.init()
            tts.setSpeechRate(speed)
            playbackState = if (ok) Player.STATE_READY else Player.STATE_IDLE
            if (!ok) Log.e(TAG, "TextToSpeech init failed")
            Log.i(TAG, "engine=${tts.enginePackage} vi=${tts.vietnameseSupport()} voice=${tts.currentVoiceName()}")
            if (playWhenReady) speakFromCurrent()
            done.set(Unit)
        }
        return done
    }

    override fun handleSetMediaItems(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<*> {
        items = mediaItems
        index = if (startIndex in mediaItems.indices) startIndex else 0
        if (playbackState == Player.STATE_ENDED) playbackState = Player.STATE_READY
        restartIfPlaying()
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
                silence()
                index = 0
                playbackState = if (playbackState == Player.STATE_IDLE) Player.STATE_IDLE else Player.STATE_ENDED
            }
            removedCurrent -> {
                index = fromIndex.coerceAtMost(items.lastIndex)
                restartIfPlaying()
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
        this.playWhenReady = playWhenReady
        if (playWhenReady) {
            if (playbackState == Player.STATE_ENDED) {
                index = 0
                playbackState = Player.STATE_READY
            }
            if (playbackState == Player.STATE_READY) speakFromCurrent()
        } else {
            silence()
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
        restartIfPlaying()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        speed = playbackParameters.speed
        tts.setSpeechRate(speed)
        restartIfPlaying()
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        playWhenReady = false
        silence()
        playbackState = Player.STATE_IDLE
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        silence()
        tts.shutdown()
        scope.cancel()
        return Futures.immediateVoidFuture()
    }

    private fun restartIfPlaying() {
        if (playWhenReady && playbackState == Player.STATE_READY) speakFromCurrent() else silence()
    }

    private fun speakFromCurrent() {
        if (items.isEmpty()) return
        generation++
        val queue = (index..items.lastIndex).map { i -> "$generation:$i" to items[i].mediaMetadata.title.toString() }
        tts.speak(queue, flush = true)
        wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS)
    }

    private fun silence() {
        generation++
        tts.stop()
        wakeLock.release()
    }

    private companion object {
        const val TAG = "TtsPlayer"
        const val WAKE_LOCK_TIMEOUT_MS = 3 * 60 * 60 * 1000L
        val COMMANDS =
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
