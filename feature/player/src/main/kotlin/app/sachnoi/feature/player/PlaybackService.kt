package app.sachnoi.feature.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import app.sachnoi.audio.cache.AudioCache
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.data.ListeningStats
import app.sachnoi.core.data.PerformanceSettings
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.core.data.PronunciationRepository
import app.sachnoi.core.data.SentenceRepository
import app.sachnoi.core.data.voices.VoiceUsage
import app.sachnoi.feature.player.music.BackgroundMusic
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Foreground media service: keeps reading with the screen off; notification + headset controls. */
@UnstableApi
@AndroidEntryPoint
class PlaybackService : MediaSessionService() {
    @Inject lateinit var library: LibraryRepository

    @Inject lateinit var sentences: SentenceRepository

    @Inject lateinit var settings: PlaybackSettingsRepository

    @Inject lateinit var pronunciations: PronunciationRepository

    @Inject lateinit var audioCache: AudioCache

    @Inject lateinit var listeningStats: ListeningStats

    @Inject lateinit var music: BackgroundMusic

    @Inject lateinit var performance: PerformanceSettings

    @Inject lateinit var voiceUsage: VoiceUsage

    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        // The audio cache gets the size of the performance level once per level (not on every start).
        performance.consumeLevelChange()?.let { audioCache.limitBytes = it.audioCacheBytes }
        val player =
            TtsPlayer(
                this,
                library,
                sentences,
                settings,
                pronunciations,
                audioCache,
                listeningStats,
                performance,
                voiceUsage,
            )
        // Background music plays while reading does, and stops with it.
        player.addListener(
            object : Player.Listener {
                override fun onEvents(
                    player: Player,
                    events: Player.Events,
                ) = music.setReading(player.playWhenReady && player.playbackState == Player.STATE_READY)
            },
        )
        val builder =
            MediaSession
                .Builder(this, player)
                .setCallback(
                    object : MediaSession.Callback {
                        // Sentences carry their text in metadata, no URI: accept them as they are.
                        override fun onAddMediaItems(
                            mediaSession: MediaSession,
                            controller: MediaSession.ControllerInfo,
                            mediaItems: MutableList<MediaItem>,
                        ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(mediaItems)

                        override fun onConnect(
                            session: MediaSession,
                            controller: MediaSession.ControllerInfo,
                        ): MediaSession.ConnectionResult =
                            MediaSession.ConnectionResult
                                .AcceptedResultBuilder(session)
                                .setAvailableSessionCommands(
                                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                                        .buildUpon()
                                        .add(SleepTimer.sessionCommand)
                                        .build(),
                                ).build()

                        override fun onCustomCommand(
                            session: MediaSession,
                            controller: MediaSession.ControllerInfo,
                            customCommand: SessionCommand,
                            args: Bundle,
                        ): ListenableFuture<SessionResult> {
                            if (customCommand.customAction != SleepTimer.COMMAND) {
                                return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
                            }
                            player.setSleepTimer(args.getInt(SleepTimer.ARG_MINUTES, SleepTimer.OFF))
                            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                        }
                    },
                )
        packageManager.getLaunchIntentForPackage(packageName)?.let { launch ->
            builder.setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    0,
                    launch.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        }
        val built = builder.build()
        session = built
        player.onSleepTimerChanged = { state -> built.setSessionExtras(state.toExtras()) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        music.release()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
