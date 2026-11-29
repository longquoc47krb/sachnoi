package app.sachnoi.audio.cache

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 16-bit mono PCM helpers: float ↔ short conversion and sample-rate conversion (Sonic). */
internal object Pcm16 {
    private const val SHORT_SCALE = 32768f

    fun fromFloat(samples: FloatArray): ShortArray =
        ShortArray(samples.size) { (samples[it].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort() }

    fun toFloat(samples: ShortArray): FloatArray = FloatArray(samples.size) { samples[it] / SHORT_SCALE }

    fun toBytes(samples: ShortArray): ByteArray {
        val buf = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        buf.asShortBuffer().put(samples)
        return buf.array()
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    fun resample(
        samples: ShortArray,
        from: Int,
        to: Int,
    ): ShortArray {
        if (from == to || samples.isEmpty()) return samples
        val sonic = SonicAudioProcessor()
        sonic.setOutputSampleRateHz(to)
        sonic.configure(AudioProcessor.AudioFormat(from, 1, C.ENCODING_PCM_16BIT))
        sonic.flush(AudioProcessor.StreamMetadata.DEFAULT)

        val input = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
        input.asShortBuffer().put(samples)
        val out = ShortBuilder((samples.size.toLong() * to / from).toInt() + 1024)

        fun drain() {
            val buf = sonic.output.order(ByteOrder.nativeOrder())
            while (buf.remaining() >= 2) out.add(buf.short)
        }
        while (input.hasRemaining()) {
            sonic.queueInput(input)
            drain()
        }
        sonic.queueEndOfStream()
        while (!sonic.isEnded) drain()
        sonic.reset()
        return out.toArray()
    }
}

/** Growable ShortArray without boxing. */
internal class ShortBuilder(
    capacity: Int = 4096,
) {
    private var data = ShortArray(capacity.coerceAtLeast(16))
    var size = 0
        private set

    fun add(value: Short) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = value
    }

    fun toArray(): ShortArray = data.copyOf(size)
}
