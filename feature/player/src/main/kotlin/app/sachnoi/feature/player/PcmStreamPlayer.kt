package app.sachnoi.feature.player

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import app.sachnoi.tts.api.PcmAudio

/**
 * Plays float PCM chunks back to back through one streaming [AudioTrack].
 * [write] blocks while paused, which naturally stops the synthesis producer too.
 */
class PcmStreamPlayer(
    val sampleRate: Int,
) {
    private val track: AudioTrack =
        AudioTrack
            .Builder()
            .setAudioAttributes(
                AudioAttributes
                    .Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            ).setAudioFormat(
                AudioFormat
                    .Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setSampleRate(sampleRate)
                    .build(),
            ).setBufferSizeInBytes(
                AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT) *
                    2,
            ).setTransferMode(AudioTrack.MODE_STREAM)
            .build()

    @Volatile private var released = false
    private var framesWritten = 0L

    init {
        track.play()
    }

    /** Blocks until the chunk is queued (longer while paused); call from a background thread. */
    fun write(audio: PcmAudio): Boolean {
        require(audio.sampleRate == sampleRate) { "sample rate changed: ${audio.sampleRate} != $sampleRate" }
        var offset = 0
        while (offset < audio.samples.size) {
            if (released) return false
            val n = track.write(audio.samples, offset, audio.samples.size - offset, AudioTrack.WRITE_BLOCKING)
            if (n <= 0) return false // track stopped/released
            offset += n
        }
        framesWritten += audio.samples.size
        return true
    }

    fun writeSilence(ms: Int) = write(PcmAudio(FloatArray(sampleRate * ms / 1000), sampleRate))

    fun pause() = runCatching { track.pause() }

    fun resume() = runCatching { track.play() }

    /** Waits (bounded) until everything written has been heard. */
    fun drain(timeoutMs: Long = DRAIN_TIMEOUT_MS) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!released && System.currentTimeMillis() < deadline) {
            val played = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
            if (played >= framesWritten || track.playState != AudioTrack.PLAYSTATE_PLAYING) break
            Thread.sleep(DRAIN_POLL_MS)
        }
    }

    fun release() {
        released = true
        runCatching { track.pause() }
        runCatching { track.flush() }
        track.release()
    }

    private companion object {
        const val DRAIN_TIMEOUT_MS = 5_000L
        const val DRAIN_POLL_MS = 20L
    }
}
