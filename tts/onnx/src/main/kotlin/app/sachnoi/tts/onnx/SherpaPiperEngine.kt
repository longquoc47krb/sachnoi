package app.sachnoi.tts.onnx

import app.sachnoi.text.phonemizer.VietnamesePhonemizer
import app.sachnoi.tts.api.PcmAudio
import app.sachnoi.tts.api.TtsEngine
import app.sachnoi.tts.api.Voice
import com.k2fsa.sherpa.onnx.GenerationConfig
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
 * Piper (VITS) Vietnamese voices via sherpa-onnx 2.x, fully on-device and without espeak-ng:
 * the phonemes come from [VietnamesePhonemizer] and are passed as code points.
 *
 * A voice directory (`<voicesRoot>/<dir>/`) holds the `.onnx` model and its `tokens.txt` (the
 * layout of sherpa-onnx's `vits-piper-*` archives; `espeak-ng-data/` is no longer needed).
 * Only voices whose token set has the tone digits the phonemizer emits are offered
 * (vi_VN-vais1000-medium; the older vivos / 25hours voices used another tone notation).
 */
class SherpaPiperEngine(
    private val voicesRoot: File,
    private val numThreads: Int = 2,
    /** VITS sampling noise: more [noiseScale] varies the intonation, more [noiseScaleW] the timing. */
    private val noiseScale: Float = 0.667f,
    private val noiseScaleW: Float = 0.8f,
) : TtsEngine {
    override val id: String = ID

    /** VITS sounds unnatural when sped up much via its length scale; faster goes through time-stretching. */
    override val maxSpeed: Float = MAX_MODEL_SPEED

    private var tts: OfflineTts? = null
    private val mutex = Mutex()
    private val phonemizer by lazy { VietnamesePhonemizer.instance }

    override suspend fun init(voice: Voice) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                tts?.release()
                tts = null
                val dir = File(voicesRoot, voice.id.removePrefix(VOICE_PREFIX))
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
                                        noiseScale = noiseScale,
                                        noiseScaleW = noiseScaleW,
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
     * [text] must already be normalized (numbers → words). Cancelling the coroutine stops
     * generation at the next chunk callback. [pitch] is not supported by VITS.
     */
    override suspend fun synthesize(
        text: String,
        speed: Float,
        pitch: Float,
    ): PcmAudio =
        withContext(Dispatchers.Default) {
            mutex.withLock {
                val engine = checkNotNull(tts) { "init() not called" }
                val codepoints = phonemizer.codepoints(text)
                if (codepoints.isEmpty()) return@withLock PcmAudio(FloatArray(0), engine.sampleRate())
                val context = currentCoroutineContext()
                // Must be a real class, not a lambda: the JNI side looks up the exact method
                // `invoke([F)Ljava/lang/Integer;`, which invokedynamic lambdas do not have.
                val callback =
                    object : (FloatArray) -> Int {
                        override fun invoke(samples: FloatArray): Int = if (context.isActive) 1 else 0
                    }
                val config =
                    GenerationConfig(
                        speed = speed.coerceAtMost(MAX_MODEL_SPEED),
                        sid = 0,
                        phonemeCodepoints = arrayOf(codepoints),
                    )
                val audio = engine.generateWithConfigAndCallback(text, config, callback)
                context.ensureActive()
                PcmAudio(audio.samples, audio.sampleRate)
            }
        }

    /** Installed voices this engine can speak correctly. */
    override suspend fun availableVoices(): List<Voice> =
        withContext(Dispatchers.IO) {
            voicesRoot
                .listFiles { f -> f.isDirectory }
                .orEmpty()
                .filter { dir -> dir.listFiles { f -> f.extension == "onnx" }?.isNotEmpty() == true && compatible(dir) }
                .sortedBy { it.name }
                .map { dir ->
                    Voice(
                        id = VOICE_PREFIX + dir.name,
                        engineId = ID,
                        displayName = "Piper · " + dir.name.removePrefix("vits-piper-vi_VN-"),
                        language = "vi-VN",
                    )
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

    /** The phonemizer writes tones as digits; models whose token set lacks them would drop the tones. */
    private fun compatible(dir: File): Boolean =
        File(dir, "tokens.txt").takeIf { it.isFile }?.readLines()?.let(::isCompatibleTokens) == true

    companion object {
        const val ID = "sherpa-piper"

        /** Voice ids of this engine start with this, so the player can pick the engine from the id. */
        const val VOICE_PREFIX = "piper:"

        /**
         * True when a voice's `tokens.txt` has the tone digits our phonemizer writes (models trained
         * on espeak-ng `vi` phonemes, like vi_VN-vais1000); other token sets would lose the tones.
         */
        fun isCompatibleTokens(lines: List<String>): Boolean =
            lines.map { it.substringBeforeLast(' ') }.containsAll(listOf("2", "4", "5", "6"))

        private const val MAX_MODEL_SPEED = 2f
    }
}
