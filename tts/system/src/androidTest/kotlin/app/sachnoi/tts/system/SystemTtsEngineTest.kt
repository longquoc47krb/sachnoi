package app.sachnoi.tts.system

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.sachnoi.tts.api.Voice
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Needs a device with an offline Vietnamese Android TTS voice (skipped otherwise). */
@RunWith(AndroidJUnit4::class)
class SystemTtsEngineTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun synthesizesVietnameseToPcmWithSpeedAndPitch() =
        runBlocking {
            val engine = SystemTtsEngine(context)
            try {
                val voices = engine.availableVoices()
                assumeTrue("no offline Vietnamese voice on this device", voices.isNotEmpty())
                engine.init(Voice(SystemTtsEngine.DEFAULT_VOICE_ID, SystemTtsEngine.ID, "default", "vi-VN"))

                val normal = engine.synthesize("Tối ngày 27/11/2026, tàu rời ga Hà Nội.", speed = 1f)
                assertTrue("sample rate ${normal.sampleRate}", normal.sampleRate in 8_000..48_000)
                assertTrue("audio too short: ${normal.durationMs} ms", normal.durationMs > 1_000)
                assertTrue("silence only", normal.samples.any { kotlin.math.abs(it) > 0.05f })

                val fast = engine.synthesize("Tối ngày 27/11/2026, tàu rời ga Hà Nội.", speed = 2f, pitch = 1.3f)
                assertTrue(
                    "2x not shorter: ${fast.durationMs} vs ${normal.durationMs}",
                    fast.durationMs < normal.durationMs * 0.75,
                )

                // Every installed voice can be selected and speaks.
                for (voice in voices) {
                    engine.init(voice)
                    assertTrue(voice.id, engine.synthesize("Xin chào.", 1f).durationMs > 200)
                }
                println(
                    "voices=${voices.map {
                        it.id
                    }} engine=${engine.enginePackage} normal=${normal.durationMs}ms fast=${fast.durationMs}ms",
                )
            } finally {
                engine.release()
            }
        }
}
