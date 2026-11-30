package app.sachnoi.feature.player.music

import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException

/** One playable audio stream of a YouTube video. Its URL expires after a few hours. */
internal data class AudioSource(
    val link: String,
    val title: String,
    val url: String,
    val userAgent: String,
    /** A "web" client URL: YouTube wants it fetched like its web player does (POST, range in the query). */
    val web: Boolean,
)

/** Finds the audio of a YouTube link with NewPipeExtractor. Blocking: call it off the main thread. */
internal object YoutubeAudio {
    @Volatile private var initialized = false

    private fun init() {
        if (initialized) return
        synchronized(this) {
            if (!initialized) {
                NewPipe.init(NewPipeDownloader())
                initialized = true
            }
        }
    }

    /** youtube.com/watch, youtu.be, music.youtube.com, shorts… */
    fun isYoutubeLink(text: String): Boolean =
        runCatching { ServiceList.YouTube.streamLHFactory.acceptUrl(text.trim()) }.getOrDefault(false)

    /** @throws MusicException with a message for the listener. */
    fun resolve(link: String): AudioSource {
        val trimmed = link.trim()
        if (!isYoutubeLink(trimmed)) throw MusicException("Đây không phải link video YouTube.")
        init()
        val info =
            try {
                StreamInfo.getInfo(ServiceList.YouTube, trimmed)
            } catch (e: ReCaptchaException) {
                throw MusicException("YouTube đang chặn tạm thời, thử lại sau ít phút.", e)
            } catch (e: ContentNotAvailableException) {
                throw MusicException("Video không xem được (riêng tư, bị xoá hoặc giới hạn).", e)
            } catch (e: IOException) {
                throw MusicException("Không kết nối được YouTube. Kiểm tra mạng.", e)
            } catch (e: Exception) {
                throw MusicException("Không đọc được video này (${e.javaClass.simpleName}).", e)
            }
        val stream =
            pick(info.audioStreams)
                ?: throw MusicException("Video này không có luồng âm thanh phát được (video trực tiếp?).")
        val web = YoutubeParsingHelper.isWebStreamingUrl(stream.content)
        val userAgent =
            if (YoutubeParsingHelper.isVisionOsStreamingUrl(stream.content)) {
                YoutubeParsingHelper.getVisionOsUserAgent(NewPipe.getPreferredLocalization())
            } else {
                NewPipeDownloader.USER_AGENT
            }
        return AudioSource(trimmed, info.name, stream.content, userAgent, web)
    }

    /**
     * A plain-HTTP audio file in the video's own language: non-web URLs first (fetched with a plain
     * GET), then M4A (AAC plays everywhere), then the bitrate closest to [TARGET_KBPS].
     */
    fun pick(streams: List<AudioStream>): AudioStream? =
        streams
            .filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
            .filter { it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL }
            .ifEmpty { streams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP } }
            .minWithOrNull(
                compareBy<AudioStream>(
                    { YoutubeParsingHelper.isWebStreamingUrl(it.content) },
                    { it.format != MediaFormat.M4A },
                    { kotlin.math.abs(it.averageBitrate - TARGET_KBPS) },
                ),
            )

    /** Background music under speech: no need for more. */
    private const val TARGET_KBPS = 128
}

internal class MusicException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
