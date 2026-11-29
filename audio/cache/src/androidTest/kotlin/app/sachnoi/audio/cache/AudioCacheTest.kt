package app.sachnoi.audio.cache

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.sachnoi.tts.api.PcmAudio
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(AndroidJUnit4::class)
class AudioCacheTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** Speech-like test signal: a few harmonics with a slow amplitude envelope. */
    private fun voice(
        seconds: Float,
        rate: Int,
        f0: Double = 140.0,
    ): PcmAudio {
        val n = (seconds * rate).toInt()
        return PcmAudio(
            FloatArray(n) { i ->
                val t = i.toDouble() / rate
                val env = 0.5 + 0.5 * sin(2 * PI * 3 * t)
                (
                    env * (
                        0.3 *
                            sin(
                                2 * PI * f0 * t,
                            ) + 0.15 * sin(2 * PI * 2 * f0 * t) + 0.08 * sin(2 * PI * 5 * f0 * t)
                    )
                ).toFloat()
            },
            rate,
        )
    }

    /** Runs [block] on its own thread; if it is still running after [ms], fails with where it is stuck. */
    private fun <T> watchdog(
        label: String,
        ms: Long = 20_000,
        block: () -> T,
    ): T {
        var result: Result<T>? = null
        val t = Thread { result = runCatching(block) }
        t.start()
        t.join(ms)
        if (t.isAlive) {
            val stack = t.stackTrace.take(25).joinToString(" <- ")
            throw AssertionError("$label stuck after ${ms}ms at: $stack")
        }
        return result!!.getOrThrow()
    }

    /** Makes the cache entry for [key] look last used [millisAgo] ago. */
    private fun age(
        key: String,
        millisAgo: Long,
    ) {
        val file = java.io.File(context.filesDir, "audio-cache/${key.take(2)}/$key.opus")
        assertTrue(file.setLastModified(System.currentTimeMillis() - millisAgo))
    }

    private fun rms(x: FloatArray) = sqrt(x.fold(0.0) { a, v -> a + v * v } / x.size)

    /** Best normalized correlation within ±[maxLag] samples (codec delay). */
    private fun bestCorrelation(
        a: FloatArray,
        b: FloatArray,
        maxLag: Int,
    ): Double =
        (-maxLag..maxLag).maxOf { lag ->
            var dot = 0.0
            var na = 0.0
            var nb = 0.0
            for (i in maxLag until a.size - maxLag) {
                val x = a[i]
                val y = b[i + lag]
                dot += x * y
                na += x * x
                nb += y * y
            }
            dot / sqrt(na * nb)
        }

    @Test
    fun roundTripKeepsRateLengthAndSound() {
        val log = java.io.File(context.filesDir, "codec-trace.txt").apply { writeText("") }
        val t0 = System.currentTimeMillis()
        OpusCodec.trace =
            { line -> log.appendText("${System.currentTimeMillis() - t0} $line" + System.lineSeparator()) }
        assumeTrue(OpusCodec.isSupported)
        for (rate in listOf(22_050, 16_000, 24_000)) {
            val pcm = voice(2.5f, rate)
            val bytes = watchdog("encode $rate") { OpusCodec.encode(pcm) }
            val back = watchdog("decode $rate") { OpusCodec.decode(bytes) }
            assertEquals(rate, back.sampleRate)
            assertEquals(pcm.samples.size, back.samples.size)
            val ratio = rms(back.samples) / rms(pcm.samples)
            assertTrue("rms ratio $ratio at $rate", ratio in 0.7..1.3)
            val corr = bestCorrelation(pcm.samples, back.samples, rate / 50)
            assertTrue("correlation $corr at $rate", corr > 0.9)
            // ~32 kbps: 2.5 s should be about 10 KB, far below 16-bit PCM.
            assertTrue("size ${bytes.size}", bytes.size < 20_000)
        }
    }

    @Test
    fun cacheHitsMissesAndEvictsOldest() =
        runBlocking {
            val cache = AudioCache(context)
            assumeTrue(cache.enabled)
            cache.clear()
            val oldLimit = cache.limitBytes
            try {
                val k1 = cache.key("một", "v", 1f, 1f)
                assertNull(cache.get(k1))
                cache.put(k1, voice(2f, 22_050))
                assertNotNull(cache.get(k1))
                assertTrue(cache.key("một", "v", 1.5f, 1f) != k1)

                val entry = cache.usage.value.usedBytes
                // Room for ~3 entries: the 4th put evicts the least recently used.
                cache.limitBytes = entry * 3 + entry / 2
                val keys = (2..4).map { cache.key("câu $it", "v", 1f, 1f) }
                // Explicit ages instead of sleeping: an idle test process gets frozen on some ROMs.
                age(k1, 100_000)
                keys.forEachIndexed { i, k ->
                    cache.put(k, voice(2f, 22_050, 120.0 + i * 10))
                    age(k, 50_000L - i * 1_000)
                }
                assertNull("oldest evicted", cache.get(k1))
                assertNotNull(cache.get(keys.last()))
                assertTrue(cache.usage.value.usedBytes <= cache.limitBytes)
            } finally {
                cache.limitBytes = oldLimit
                cache.clear()
            }
        }
}
