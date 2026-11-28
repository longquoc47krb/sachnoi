package app.sachnoi.tts.onnx

import app.sachnoi.tts.api.PcmAudio
import app.sachnoi.tts.api.TtsEngine
import app.sachnoi.tts.api.Voice
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Piper (VITS) voices via sherpa-onnx, fully on-device.
 *
 * A voice directory (`<voicesRoot>/<voice.id>/`) holds the `.onnx` model, `tokens.txt`
 * and `espeak-ng-data/` — the layout of sherpa-onnx's `vits-piper-*` release archives.
 * espeak-ng-data must be on the filesystem, not in APK assets.
 */
class SherpaPiperEngine(
    private val voicesRoot: File,
    private val numThreads: Int = 2,
) : TtsEngine {
    override val id: String = ID

    private var tts: OfflineTts? = null
    private val mutex = Mutex()

    override suspend fun init(voice: Voice) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                tts?.release()
                tts = null
                val dir = File(voicesRoot, voice.id)
                val model =
                    voice.modelFile?.let { File(dir, it) }
                        ?: dir.listFiles { f -> f.extension == "onnx" }?.firstOrNull()
                        ?: error("No .onnx model in $dir")
                require(model.isFile) { "Missing model $model" }
                val config =
                    OfflineTtsConfig(
                        model =
                            OfflineTtsModelConfig(
                                vits =
                                    OfflineTtsVitsModelConfig(
                                        model = model.absolutePath,
                                        tokens = File(dir, "tokens.txt").absolutePath,
                                        dataDir = File(dir, "espeak-ng-data").absolutePath,
                                    ),
                                numThreads = numThreads,
                                debug = false,
                                provider = "cpu",
                            ),
                    )
                tts = OfflineTts(assetManager = null, config = config)
            }
        }

    val sampleRate: Int get() = tts?.sampleRate() ?: 0

    /**
     * Cancelling the coroutine stops generation at the next chunk callback.
     * [pitch] is not supported by VITS; time-stretch/pitch-shift comes with Sonic in Phase 2.
     */
    override suspend fun synthesize(
        text: String,
        speed: Float,
        pitch: Float,
    ): PcmAudio =
        withContext(Dispatchers.Default) {
            mutex.withLock {
                val engine = checkNotNull(tts) { "init() not called" }
                val context = currentCoroutineContext()
                // Must be a real class, not a lambda: the JNI side looks up the exact method
                // `invoke([F)Ljava/lang/Integer;`, which invokedynamic lambdas do not have.
                val callback =
                    object : (FloatArray) -> Int {
                        override fun invoke(samples: FloatArray): Int = if (context.isActive) 1 else 0
                    }
                val audio = engine.generateWithCallback(text = text, sid = 0, speed = speed, callback = callback)
                context.ensureActive()
                PcmAudio(audio.samples, audio.sampleRate)
            }
        }

    override fun release() {
        runBlocking {
            mutex.withLock {
                tts?.release()
                tts = null
            }
        }
    }

    companion object {
        const val ID = "sherpa-piper"
    }
}
