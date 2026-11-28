package app.sachnoi.feature.player

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.core.data.SentenceRepository
import app.sachnoi.tts.system.SystemTtsEngine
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

    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = TtsPlayer(this, library, sentences, settings) { SystemTtsEngine(this) }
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
        session = builder.build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
