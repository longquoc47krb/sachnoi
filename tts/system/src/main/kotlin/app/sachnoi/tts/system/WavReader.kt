package app.sachnoi.tts.system

import app.sachnoi.tts.api.PcmAudio
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Reads 16-bit PCM WAV (as written by Android TTS engines) into mono float PCM. */
object WavReader {
    fun read(file: File): PcmAudio = read(file.readBytes())

    fun read(bytes: ByteArray): PcmAudio {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(bytes.size >= HEADER_MIN && tag(bytes, 0) == "RIFF" && tag(bytes, 8) == "WAVE") { "Not a WAV file" }
        var pos = 12
        var channels = 1
        var sampleRate = 0
        var bits = 16
        var dataStart = -1
        var dataSize = 0
        while (pos + 8 <= bytes.size) {
            val id = tag(bytes, pos)
            val size = buf.getInt(pos + 4)
            val body = pos + 8
            when (id) {
                "fmt " -> {
                    require(buf.getShort(body).toInt() == PCM_FORMAT) { "Only PCM WAV is supported" }
                    channels = buf.getShort(body + 2).toInt()
                    sampleRate = buf.getInt(body + 4)
                    bits = buf.getShort(body + 14).toInt()
                }
                "data" -> {
                    dataStart = body
                    // Streaming writers may leave the size at 0 or 0xFFFFFFFF: read to the end then.
                    dataSize = if (size <= 0 || body + size > bytes.size) bytes.size - body else size
                    break
                }
            }
            if (size < 0) break
            pos = body + size + (size and 1)
        }
        require(sampleRate > 0 && dataStart >= 0) { "WAV has no fmt/data chunk" }
        require(bits == BITS_16) { "Only 16-bit WAV is supported (got $bits)" }
        val frames = dataSize / (2 * channels)
        val samples = FloatArray(frames)
        for (f in 0 until frames) {
            var sum = 0
            for (c in 0 until channels) sum += buf.getShort(dataStart + (f * channels + c) * 2).toInt()
            samples[f] = sum / (channels * SHORT_SCALE)
        }
        return PcmAudio(samples, sampleRate)
    }

    private fun tag(
        bytes: ByteArray,
        at: Int,
    ) = String(bytes, at, 4, Charsets.US_ASCII)

    private const val HEADER_MIN = 12
    private const val PCM_FORMAT = 1
    private const val BITS_16 = 16
    private const val SHORT_SCALE = 32768f
}
