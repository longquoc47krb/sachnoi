package app.sachnoi.feature.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import app.sachnoi.tts.api.PcmAudio
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Speeds speech up without raising the pitch (Sonic, the time-stretcher inside Media3), for
 * speeds the engine cannot produce naturally (Piper above 2×).
 */
@androidx.annotation.OptIn(UnstableApi::class)
object TimeStretch {
    fun apply(
        pcm: PcmAudio,
        factor: Float,
    ): PcmAudio {
        if (factor <= 1.01f || pcm.samples.isEmpty()) return pcm
        val sonic = SonicAudioProcessor()
        sonic.setSpeed(factor)
        sonic.configure(AudioProcessor.AudioFormat(pcm.sampleRate, 1, C.ENCODING_PCM_16BIT))
        sonic.flush(AudioProcessor.StreamMetadata.DEFAULT)

        val input = ByteBuffer.allocateDirect(pcm.samples.size * 2).order(ByteOrder.nativeOrder())
        for (s in pcm.samples) input.putShort((s.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort())
        input.flip()

        val out = ArrayList<Short>((pcm.samples.size / factor).toInt() + 1024)

        fun drain() {
            val buf = sonic.output.order(ByteOrder.nativeOrder())
            while (buf.remaining() >= 2) out += buf.short
        }
        while (input.hasRemaining()) {
            sonic.queueInput(input)
            drain()
        }
        sonic.queueEndOfStream()
        while (!sonic.isEnded) drain()
        sonic.reset()
        return PcmAudio(FloatArray(out.size) { out[it] / SHORT_SCALE }, pcm.sampleRate)
    }

    private const val SHORT_SCALE = 32768f
}
