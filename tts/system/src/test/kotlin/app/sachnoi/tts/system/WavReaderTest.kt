package app.sachnoi.tts.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavReaderTest {
    private fun wav(
        samples: ShortArray,
        rate: Int = 24000,
        channels: Int = 1,
        dataSizeOverride: Int? = null,
        extraChunk: Boolean = false,
    ): ByteArray {
        val out = ByteArrayOutputStream()

        fun le(
            v: Int,
            n: Int,
        ) = out.write(
            ByteBuffer
                .allocate(4)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(v)
                .array(),
            0,
            n,
        )
        val data = samples.size * 2
        out.write("RIFF".toByteArray())
        le(36 + data, 4)
        out.write("WAVEfmt ".toByteArray())
        le(16, 4)
        le(1, 2)
        le(channels, 2)
        le(rate, 4)
        le(rate * 2 * channels, 4)
        le(2 * channels, 2)
        le(16, 2)
        if (extraChunk) {
            out.write("LIST".toByteArray())
            le(3, 4)
            out.write(byteArrayOf(1, 2, 3, 0)) // odd size + pad byte
        }
        out.write("data".toByteArray())
        le(dataSizeOverride ?: data, 4)
        samples.forEach { le(it.toInt(), 2) }
        return out.toByteArray()
    }

    @Test
    fun `reads mono 16 bit pcm`() {
        val pcm = WavReader.read(wav(shortArrayOf(0, 16384, -32768)))
        assertEquals(24000, pcm.sampleRate)
        assertEquals(listOf(0f, 0.5f, -1f), pcm.samples.toList())
    }

    @Test
    fun `stereo is averaged and extra chunks are skipped`() {
        val pcm = WavReader.read(wav(shortArrayOf(16384, 0, -16384, -16384), channels = 2, extraChunk = true))
        assertEquals(listOf(0.25f, -0.5f), pcm.samples.toList())
    }

    @Test
    fun `streaming size placeholder reads to end`() {
        val pcm = WavReader.read(wav(shortArrayOf(1, 2, 3), dataSizeOverride = -1))
        assertEquals(3, pcm.samples.size)
    }

    @Test
    fun `non wav is rejected`() {
        assertThrows(IllegalArgumentException::class.java) { WavReader.read(ByteArray(40)) }
    }
}
