package app.sachnoi.feature.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import app.sachnoi.text.normalizer.ProsodyStyle
import app.sachnoi.tts.api.PcmAudio
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Speeds speech up without raising the pitch (Sonic, the time-stretcher inside Media3), for
 * speeds the engine cannot produce naturally (Piper above 2×), and shapes a sentence's prosody:
 * tempo, pitch and loudness in one pass.
 */
@androidx.annotation.OptIn(UnstableApi::class)
object TimeStretch {
    fun apply(
        pcm: PcmAudio,
        factor: Float,
    ): PcmAudio = process(pcm, tempo = factor, pitch = 1f, gain = 1f)

    /** [tempo] > 1 is faster (same pitch); [pitch] > 1 is higher (same tempo); [gain] scales loudness. */
    fun process(
        pcm: PcmAudio,
        tempo: Float,
        pitch: Float,
        gain: Float,
    ): PcmAudio {
        if (pcm.samples.isEmpty()) return pcm
        val needsSonic = abs(tempo - 1f) > SMALL || abs(pitch - 1f) > SMALL
        if (!needsSonic) {
            if (abs(gain - 1f) <= SMALL) return pcm
            return PcmAudio(FloatArray(pcm.samples.size) { (pcm.samples[it] * gain).coerceIn(-1f, 1f) }, pcm.sampleRate)
        }
        val sonic = SonicAudioProcessor()
        sonic.setSpeed(tempo)
        sonic.setPitch(pitch)
        sonic.configure(AudioProcessor.AudioFormat(pcm.sampleRate, 1, C.ENCODING_PCM_16BIT))
        sonic.flush(AudioProcessor.StreamMetadata.DEFAULT)

        val input = ByteBuffer.allocateDirect(pcm.samples.size * 2).order(ByteOrder.nativeOrder())
        for (s in pcm.samples) input.putShort(((s * gain).coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort())
        input.flip()

        val out = ArrayList<Short>((pcm.samples.size / tempo).toInt() + 1024)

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
    private const val SMALL = 0.01f
}

/**
 * The "Biểu cảm" setting: 0 off, 1 light, 2 medium, 3 strong. It scales the per-sentence prosody
 * ([ProsodyStyle.scaled]) and, for Piper, the model's own variation (noise scales): a flat
 * model reads every sentence the same way; a little more noise gives livelier intonation.
 */
object Expressiveness {
    val LABELS = listOf("Tắt", "Nhẹ", "Vừa", "Mạnh")
    private val INTENSITY = floatArrayOf(0f, 0.6f, 1f, 1.5f)

    fun intensity(level: Int): Float = INTENSITY[level.coerceIn(0, INTENSITY.lastIndex)]

    fun piperTuning(level: Int): PiperTuning =
        when (level.coerceIn(0, 3)) {
            0, 1 -> PiperTuning.DEFAULT
            2 -> PiperTuning(noiseScale = 0.75f, noiseScaleW = 0.9f)
            else -> PiperTuning(noiseScale = 0.85f, noiseScaleW = 1.0f)
        }
}

/** Piper's sampling noise: [noiseScale] varies the voice, [noiseScaleW] the timing. */
data class PiperTuning(
    val noiseScale: Float = 0.667f,
    val noiseScaleW: Float = 0.8f,
) {
    /** Part of the audio cache key: audio made with other noise scales sounds different. */
    val cacheTag: String get() =
        if (this ==
            DEFAULT
        ) {
            ""
        } else {
            "#n${"%.2f".format(java.util.Locale.ROOT, noiseScale)}w${"%.2f".format(java.util.Locale.ROOT, noiseScaleW)}"
        }

    companion object {
        val DEFAULT = PiperTuning()
    }
}
