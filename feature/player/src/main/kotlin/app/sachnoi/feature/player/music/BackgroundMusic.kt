package app.sachnoi.feature.player.music

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import app.sachnoi.core.data.BackgroundMusicPrefs
import app.sachnoi.core.data.BackgroundMusicSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** What the music is doing, for the "Nhạc nền" sheet. */
data class MusicStatus(
    val loading: Boolean = false,
    val playing: Boolean = false,
    val error: String? = null,
)

/**
 * The background music: a YouTube video's audio, looped, playing exactly while a book is read
 * ([setReading], driven by the reading player). It never takes audio focus: the reading player
 * holds it, and pausing reading (a call, unplugged headphones…) pauses the music with it.
 *
 * Stream URLs expire after a few hours; a playback error re-opens the link once.
 */
@UnstableApi
@Singleton
class BackgroundMusic
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val settings: BackgroundMusicSettings,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val _status = MutableStateFlow(MusicStatus())
        val status: StateFlow<MusicStatus> = _status.asStateFlow()

        private var prefs = BackgroundMusicPrefs()
        private var reading = false
        private var player: ExoPlayer? = null

        /** The link whose audio is loaded in [player]. */
        private var loadedLink: String? = null
        private var loadJob: Job? = null
        private var loadingLink: String? = null
        private var loadedAt = 0L

        /** The last link opened, kept so the sheet's check and the player share one lookup. */
        private var resolved: AudioSource? = null
        private var resolvedAt = 0L

        init {
            scope.launch {
                settings.prefs.collect { p ->
                    val old = prefs
                    prefs = p
                    player?.volume = p.volume
                    if (p.link != old.link) unload()
                    update()
                }
            }
        }

        /** Called by the reading player: true while it is reading (or about to). */
        fun setReading(on: Boolean) {
            if (on == reading) return
            reading = on
            update()
        }

        /**
         * Opens [link] and returns its title (the sheet calls this when a link is pasted).
         * @throws MusicException
         */
        suspend fun lookUp(link: String): String = source(link).title

        /** Frees the player (the reading service is going away). */
        fun release() {
            reading = false
            unload()
        }

        private fun update() {
            val wanted = reading && prefs.active
            if (!wanted) {
                loadJob?.cancel()
                player?.pause()
                _status.update { it.copy(playing = false, loading = false) }
                return
            }
            val p = player
            if (p != null && loadedLink == prefs.link) {
                p.play()
                _status.update { it.copy(playing = true, error = null) }
            } else {
                load(prefs.link)
            }
        }

        private fun load(link: String) {
            if (loadJob?.isActive == true && loadingLink == link) return
            loadJob?.cancel()
            loadingLink = link
            _status.update { it.copy(loading = true, error = null) }
            loadJob =
                scope.launch {
                    try {
                        val source = source(link)
                        if (link != prefs.link) return@launch
                        settings.setTitle(link, source.title)
                        val p = player ?: createPlayer().also { player = it }
                        p.setMediaSource(mediaSource(source))
                        p.prepare()
                        loadedLink = link
                        loadedAt = System.currentTimeMillis()
                        _status.update { it.copy(loading = false) }
                        update()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "background music failed", e)
                        _status.update {
                            MusicStatus(
                                error = (e as? MusicException)?.message ?: "Không phát được nhạc.",
                            )
                        }
                    }
                }
        }

        private suspend fun source(link: String): AudioSource {
            val trimmed = link.trim()
            resolved
                ?.takeIf {
                    it.link == trimmed && System.currentTimeMillis() - resolvedAt < FRESH_MS
                }?.let { return it }
            return withContext(Dispatchers.IO) { YoutubeAudio.resolve(trimmed) }.also {
                resolved = it
                resolvedAt = System.currentTimeMillis()
            }
        }

        private fun unload() {
            loadJob?.cancel()
            loadedLink = null
            player?.release()
            player = null
            _status.value = MusicStatus()
        }

        private fun createPlayer(): ExoPlayer =
            ExoPlayer
                .Builder(context)
                .setAudioAttributes(
                    AudioAttributes
                        .Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    // The reading player holds the focus; the music follows it.
                    false,
                ).setHandleAudioBecomingNoisy(false)
                // Streams over the network with the screen off.
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .build()
                .apply {
                    repeatMode = Player.REPEAT_MODE_ONE
                    volume = prefs.volume
                    addListener(
                        object : Player.Listener {
                            override fun onPlayerError(error: PlaybackException) = onError(error)
                        },
                    )
                }

        private fun onError(error: PlaybackException) {
            Log.w(TAG, "music playback error", error)
            if (System.currentTimeMillis() - loadedAt > RETRY_AFTER_MS) {
                // Most likely the stream URL expired: look the link up again.
                resolved = null
                loadedLink = null
                update()
            } else {
                // Tried again the next time reading starts (not in a loop).
                loadedLink = null
                _status.update { MusicStatus(error = "YouTube không cho tải âm thanh của video này.") }
            }
        }

        private fun mediaSource(source: AudioSource): ProgressiveMediaSource {
            val http =
                DefaultHttpDataSource
                    .Factory()
                    .setUserAgent(source.userAgent)
                    .setAllowCrossProtocolRedirects(true)
            val factory = if (source.web) ResolvingDataSource.Factory(http, ::asWebPlayer) else http
            return ProgressiveMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(source.url))
        }

        /**
         * A "web" stream is fetched the way YouTube's web player does (as NewPipe does): the byte
         * range goes in the query, the request is a POST with a tiny body, and it comes from youtube.com.
         */
        private fun asWebPlayer(spec: DataSpec): DataSpec {
            val uri = spec.uri.buildUpon()
            if (spec.position != 0L || spec.length != C.LENGTH_UNSET.toLong()) {
                val end =
                    if (spec.length ==
                        C.LENGTH_UNSET.toLong()
                    ) {
                        ""
                    } else {
                        (spec.position + spec.length - 1).toString()
                    }
                uri.appendQueryParameter("range", "${spec.position}-$end")
            }
            return spec
                .buildUpon()
                .setUri(uri.build() as Uri)
                .setPosition(0)
                .setLength(C.LENGTH_UNSET.toLong())
                .setHttpMethod(DataSpec.HTTP_METHOD_POST)
                .setHttpBody(byteArrayOf(0x78, 0))
                .setHttpRequestHeaders(
                    spec.httpRequestHeaders + mapOf("Origin" to YOUTUBE, "Referer" to "$YOUTUBE/"),
                ).build()
        }

        companion object {
            /** youtube.com/watch, youtu.be, music.youtube.com, shorts… (no network). */
            fun isYoutubeLink(text: String): Boolean = YoutubeAudio.isYoutubeLink(text)

            private const val TAG = "BackgroundMusic"
            private const val YOUTUBE = "https://www.youtube.com"

            /** A looked-up stream is reused this long (YouTube's URLs last about six hours). */
            private const val FRESH_MS = 60 * 60_000L

            /** An error this long after loading is taken for an expired URL and retried. */
            private const val RETRY_AFTER_MS = 60_000L
        }
    }
