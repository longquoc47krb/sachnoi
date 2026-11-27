package app.sachnoi.feature.voices

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import app.sachnoi.tts.api.PcmAudio

/** Plays float PCM chunks back to back through one streaming [AudioTrack]. */
class PcmStreamPlayer(
    private val sampleRate: Int,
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
            .also { it.play() }

    /** Blocks until the chunk is queued; call from a background thread. */
    fun write(audio: PcmAudio) {
        require(audio.sampleRate == sampleRate) { "sample rate changed: ${audio.sampleRate} != $sampleRate" }
        var offset = 0
        while (offset < audio.samples.size) {
            val n = track.write(audio.samples, offset, audio.samples.size - offset, AudioTrack.WRITE_BLOCKING)
            if (n <= 0) return // track stopped/released
            offset += n
        }
    }

    fun writeSilence(ms: Int) = write(PcmAudio(FloatArray(sampleRate * ms / 1000), sampleRate))

    fun release() {
        runCatching { track.pause() }
        runCatching { track.flush() }
        track.release()
    }
}
