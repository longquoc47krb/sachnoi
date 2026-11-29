package app.sachnoi.audio.cache

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import app.sachnoi.tts.api.PcmAudio
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Encodes one sentence of speech to Opus with the platform codec (Android 10+) and back.
 *
 * Speech is stored mono at [CODEC_RATE] and [BIT_RATE] (~14 MB per hour of reading) in a small
 * container of our own: header, the Opus identification header, then length-prefixed packets.
 * Decoding returns audio at the original sample rate and length, so playback cannot tell a cached
 * sentence from a freshly synthesized one.
 */
object OpusCodec {
    const val CODEC_RATE = 24_000
    const val BIT_RATE = 32_000

    private const val MIME = MediaFormat.MIMETYPE_AUDIO_OPUS
    private const val MAGIC = 0x534E4F31 // "SNO1"
    private const val DECODER_RATE = 48_000
    private const val SEEK_PREROLL_NS = 80_000_000L
    private const val DEFAULT_PRE_SKIP = 312
    private const val OPUS_HEAD_SIZE = 19
    private const val FRAME_US = 20_000L

    /** How long to wait for the codec when there is nothing to feed or drain. */
    private const val WAIT_US = 2_000L
    private const val DEADLINE_MS = 30_000L
    private val OPUS_HEAD = "OpusHead".toByteArray(Charsets.US_ASCII)

    /** Test hook: step-by-step trace (logcat is not readable on every device). */
    @Volatile internal var trace: ((String) -> Unit)? = null

    /** The platform has an Opus encoder (Android 10+); without one the cache is off. */
    val isSupported: Boolean by lazy {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            runCatching {
                MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                    info.isEncoder && info.supportedTypes.any { it.equals(MIME, ignoreCase = true) }
                }
            }.getOrDefault(false)
    }

    fun encode(pcm: PcmAudio): ByteArray {
        val raw = Pcm16.toBytes(Pcm16.resample(Pcm16.fromFloat(pcm.samples), pcm.sampleRate, CODEC_RATE))
        val format =
            MediaFormat.createAudioFormat(MIME, CODEC_RATE, 1).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
            }
        val config = ByteArrayOutputStream()
        val packets = ArrayList<ByteArray>()
        var inPos = 0
        val codec = MediaCodec.createEncoderByType(MIME)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            trace?.invoke("encode: ${codec.name}, ${raw.size} bytes")
            pump(
                codec,
                "Opus encoder",
                feed = { buf ->
                    val n = minOf(buf.remaining(), raw.size - inPos) and 1.inv()
                    val ptsUs = inPos / 2 * 1_000_000L / CODEC_RATE
                    buf.put(raw, inPos, n.coerceAtLeast(0))
                    inPos += n.coerceAtLeast(0)
                    Fed(n.coerceAtLeast(0), ptsUs, endOfStream = n <= 0)
                },
                onOutput = { buf, info ->
                    val bytes = ByteArray(info.size).also { buf.get(it) }
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG !=
                        0
                    ) {
                        config.write(bytes)
                    } else {
                        packets += bytes
                    }
                },
            )
        } finally {
            runCatching { codec.stop() }
            codec.release()
        }
        trace?.invoke("encode: ${packets.size} packets")

        val head = opusHead(config.toByteArray())
        return ByteArrayOutputStream(packets.sumOf { it.size + 4 } + 64)
            .also { bytes ->
                DataOutputStream(bytes).use { out ->
                    out.writeInt(MAGIC)
                    out.writeInt(pcm.sampleRate)
                    out.writeInt(pcm.samples.size)
                    out.writeInt(head.size)
                    out.write(head)
                    out.writeInt(packets.size)
                    for (p in packets) {
                        out.writeInt(p.size)
                        out.write(p)
                    }
                }
            }.toByteArray()
    }

    fun decode(data: ByteArray): PcmAudio {
        val input = DataInputStream(ByteArrayInputStream(data))
        if (input.readInt() != MAGIC) throw IOException("not a cached sentence")
        val originalRate = input.readInt()
        val sampleCount = input.readInt()
        val head = ByteArray(input.readInt()).also { input.readFully(it) }
        val packets = List(input.readInt()) { ByteArray(input.readInt()).also { input.readFully(it) } }

        val preSkip = (head[10].toInt() and 0xFF) or ((head[11].toInt() and 0xFF) shl 8)
        val format =
            MediaFormat.createAudioFormat(MIME, DECODER_RATE, 1).apply {
                setByteBuffer("csd-0", ByteBuffer.wrap(head))
                setByteBuffer("csd-1", longLe(preSkip * 1_000_000_000L / DECODER_RATE))
                setByteBuffer("csd-2", longLe(SEEK_PREROLL_NS))
            }
        val pcm = ShortBuilder(sampleCount * 2 + 4096)
        var outRate = DECODER_RATE
        var channels = 1
        var next = 0
        val codec = MediaCodec.createDecoderByType(MIME)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            trace?.invoke("decode: ${codec.name}, ${packets.size} packets")
            pump(
                codec,
                "Opus decoder",
                feed = { buf ->
                    val ptsUs = next * FRAME_US
                    if (next == packets.size) {
                        Fed(0, ptsUs, endOfStream = true)
                    } else {
                        val packet = packets[next++]
                        buf.put(packet)
                        Fed(packet.size, ptsUs, endOfStream = false)
                    }
                },
                onFormat = { f ->
                    outRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                },
                onOutput = { buf, _ ->
                    val shorts = buf.order(ByteOrder.nativeOrder()).asShortBuffer()
                    while (shorts.remaining() >= channels) {
                        var sum = 0
                        repeat(channels) { sum += shorts.get() }
                        pcm.add((sum / channels).toShort())
                    }
                },
            )
        } finally {
            runCatching { codec.stop() }
            codec.release()
        }
        trace?.invoke("decode: ${pcm.size} samples @ $outRate")
        val resampled = Pcm16.resample(pcm.toArray(), outRate, originalRate)
        // Same length as the original: the encoder pads the last frame.
        return PcmAudio(Pcm16.toFloat(resampled.copyOf(sampleCount)), originalRate)
    }

    private class Fed(
        val size: Int,
        val ptsUs: Long,
        val endOfStream: Boolean,
    )

    /**
     * Synchronous MediaCodec loop: feeds every free input buffer, drains every ready output, and
     * only waits when neither is possible (waiting on one side at a time stalls the codec).
     */
    private fun pump(
        codec: MediaCodec,
        label: String,
        feed: (ByteBuffer) -> Fed,
        onFormat: (MediaFormat) -> Unit = {},
        onOutput: (ByteBuffer, MediaCodec.BufferInfo) -> Unit,
    ) {
        val info = MediaCodec.BufferInfo()
        val deadline = System.currentTimeMillis() + DEADLINE_MS
        var inputDone = false
        while (true) {
            if (System.currentTimeMillis() > deadline) throw IOException("$label timed out")
            var busy = false
            while (!inputDone) {
                val index = codec.dequeueInputBuffer(0)
                if (index < 0) break
                val buf = checkNotNull(codec.getInputBuffer(index)).apply { clear() }
                val fed = feed(buf)
                val flags = if (fed.endOfStream) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                codec.queueInputBuffer(index, 0, fed.size, fed.ptsUs, flags)
                inputDone = fed.endOfStream
                busy = true
            }
            while (true) {
                val out = codec.dequeueOutputBuffer(info, if (busy) 0 else WAIT_US)
                if (out == MediaCodec.INFO_TRY_AGAIN_LATER) break
                busy = true
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    onFormat(codec.outputFormat)
                } else if (out >= 0) {
                    if (info.size > 0) {
                        val buf = checkNotNull(codec.getOutputBuffer(out))
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        onOutput(buf, info)
                    }
                    codec.releaseOutputBuffer(out, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    /** The Opus identification header from the encoder's config output, or a standard one. */
    private fun opusHead(config: ByteArray): ByteArray {
        val at = indexOf(config, OPUS_HEAD)
        if (at >= 0 && config.size >= at + OPUS_HEAD_SIZE) return config.copyOfRange(at, at + OPUS_HEAD_SIZE)
        return ByteBuffer
            .allocate(OPUS_HEAD_SIZE)
            .order(ByteOrder.LITTLE_ENDIAN)
            .put(OPUS_HEAD)
            .put(1) // version
            .put(1) // channels
            .putShort(DEFAULT_PRE_SKIP.toShort())
            .putInt(CODEC_RATE)
            .putShort(0) // output gain
            .put(0) // channel mapping family
            .array()
    }

    private fun indexOf(
        data: ByteArray,
        pattern: ByteArray,
    ): Int {
        outer@ for (i in 0..data.size - pattern.size) {
            for (j in pattern.indices) if (data[i + j] != pattern[j]) continue@outer
            return i
        }
        return -1
    }

    private fun longLe(value: Long): ByteBuffer =
        ByteBuffer
            .allocate(8)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putLong(value)
            .apply { flip() }
}
