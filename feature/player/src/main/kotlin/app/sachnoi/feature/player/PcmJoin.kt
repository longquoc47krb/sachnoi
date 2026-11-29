package app.sachnoi.feature.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import app.sachnoi.tts.api.PcmAudio
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Joins the pieces of one sentence spoken by different voices (Vietnamese Piper, English Android
 * TTS) into one clip: each piece is trimmed of its own leading/trailing silence, converted to the
 * first piece's sample rate, the [secondary] pieces are levelled to the loudness of the others, and
 * a short pause separates the pieces.
 */
@androidx.annotation.OptIn(UnstableApi::class)
object PcmJoin {
    fun join(
        pieces: List<PcmAudio>,
        secondary: List<Boolean>,
        gapMs: Int,
    ): PcmAudio = join(pieces, secondary, List((pieces.size - 1).coerceAtLeast(0)) { gapMs })

    /** [gapsMs] has one pause per join (pieces.size - 1). */
    fun join(
        pieces: List<PcmAudio>,
        secondary: List<Boolean>,
        gapsMs: List<Int>,
    ): PcmAudio {
        require(pieces.isNotEmpty())
        val rate = pieces.first().sampleRate
        val trimmed = pieces.map { resample(trim(it), rate) }
        val mainRms = rms(trimmed.filterIndexed { i, _ -> !secondary[i] })
        val otherRms = rms(trimmed.filterIndexed { i, _ -> secondary[i] })
        val gain = if (mainRms > 0 && otherRms > 0) (mainRms / otherRms).coerceIn(MIN_GAIN, MAX_GAIN) else 1f
        val gaps =
            trimmed.indices.map { i ->
                if (i < trimmed.lastIndex) rate * (gapsMs.getOrNull(i) ?: 0).coerceAtLeast(0) / 1000 else 0
            }
        val total = trimmed.sumOf { it.samples.size } + gaps.sum()
        val out = FloatArray(total)
        var at = 0
        trimmed.forEachIndexed { i, p ->
            val g = if (secondary[i]) gain else 1f
            for (s in p.samples) out[at++] = (s * g).coerceIn(-1f, 1f)
            at += gaps[i]
        }
        return PcmAudio(out, rate)
    }

    /** Drops quiet samples at both ends, keeping [KEEP_MS] so words are not clipped. */
    fun trim(p: PcmAudio): PcmAudio {
        val s = p.samples
        var first = s.indexOfFirst { abs(it) > SILENCE }
        if (first < 0) return PcmAudio(FloatArray(0), p.sampleRate)
        var last = s.indexOfLast { abs(it) > SILENCE }
        val keep = p.sampleRate * KEEP_MS / 1000
        first = (first - keep).coerceAtLeast(0)
        last = (last + keep).coerceAtMost(s.lastIndex)
        return PcmAudio(s.copyOfRange(first, last + 1), p.sampleRate)
    }

    private fun rms(pieces: List<PcmAudio>): Float {
        var sum = 0.0
        var n = 0
        for (p in pieces) {
            for (v in p.samples) {
                sum += v * v
                n++
            }
        }
        return if (n == 0) 0f else sqrt(sum / n).toFloat()
    }

    fun resample(
        p: PcmAudio,
        rate: Int,
    ): PcmAudio {
        if (p.sampleRate == rate || p.samples.isEmpty()) return p
        val sonic = SonicAudioProcessor()
        sonic.setOutputSampleRateHz(rate)
        sonic.configure(AudioProcessor.AudioFormat(p.sampleRate, 1, C.ENCODING_PCM_16BIT))
        sonic.flush(AudioProcessor.StreamMetadata.DEFAULT)
        val input = ByteBuffer.allocateDirect(p.samples.size * 2).order(ByteOrder.nativeOrder())
        for (v in p.samples) input.putShort((v.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort())
        input.flip()
        val out = ArrayList<Float>(p.samples.size * rate / p.sampleRate + 1024)

        fun drain() {
            val buf = sonic.output.order(ByteOrder.nativeOrder())
            while (buf.remaining() >= 2) out += buf.short / SHORT_SCALE
        }
        while (input.hasRemaining()) {
            sonic.queueInput(input)
            drain()
        }
        sonic.queueEndOfStream()
        while (!sonic.isEnded) drain()
        sonic.reset()
        return PcmAudio(out.toFloatArray(), rate)
    }

    private const val SILENCE = 0.01f
    private const val KEEP_MS = 30
    private const val MIN_GAIN = 0.5f
    private const val MAX_GAIN = 2.5f
    private const val SHORT_SCALE = 32768f
}
