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
    private var loadedDir: File? = null

    /** Speaker of a multi-speaker model ("piper:<dir>#<sid>"); 0 for single-speaker voices. */
    private var speakerId = 0
    private val mutex = Mutex()
    private val phonemizer by lazy { VietnamesePhonemizer.instance }

    override suspend fun init(voice: Voice) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val dir = File(voicesRoot, dirOf(voice.id))
                speakerId = speakerOf(voice.id)
                // Another speaker of the model already loaded: no reload needed.
                if (tts != null && loadedDir == dir) return@withLock
                tts?.release()
                tts = null
                loadedDir = null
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
                loadedDir = dir
                symbols = readSymbols(File(dir, "tokens.txt"))
            }
        }

    val sampleRate: Int get() = tts?.sampleRate() ?: 0

    /** Single-character symbols of the loaded voice's tokens.txt. */
    @Volatile private var symbols: Set<Int> = emptySet()

    /**
     * Keeps only phonemes the voice knows: English sounds a voice may lack ("ɹ", "ɚ") become the
     * nearest one it has, anything else is dropped (an unknown symbol must never reach the model).
     */
    private fun usable(codepoints: IntArray): IntArray {
        val known = symbols
        if (known.isEmpty()) return codepoints
        return codepoints
            .asList()
            .mapNotNull { cp ->
                when {
                    cp in known -> cp
                    else -> NEAREST[cp]?.firstOrNull { it in known }
                }
            }.toIntArray()
    }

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
                val phonemes = usable(phonemizer.codepoints(text))
                val codepoints = if (endsMarksBadly(loadedDir)) dropTrailingMarks(phonemes) else phonemes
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
                        sid = speakerId,
                        phonemeCodepoints = arrayOf(codepoints),
                    )
                val audio = engine.generateWithConfigAndCallback(text, config, callback)
                context.ensureActive()
                PcmAudio(audio.samples, audio.sampleRate)
            }
        }

    /** Voices that must not be given the mark that ends a text (see [BAD_ENDING_VOICES]). */
    private fun endsMarksBadly(dir: File?): Boolean = dir != null && BAD_ENDING_VOICES.any { it in dir.name }

    /** Installed voices this engine can speak correctly. */
    override suspend fun availableVoices(): List<Voice> =
        withContext(Dispatchers.IO) {
            voicesRoot
                .listFiles { f -> f.isDirectory }
                .orEmpty()
                .filter { dir -> dir.listFiles { f -> f.extension == "onnx" }?.isNotEmpty() == true && compatible(dir) }
                .sortedBy { it.name }
                .flatMap { dir ->
                    val speakers = speakers(dir)
                    if (speakers.isEmpty()) {
                        listOf(
                            Voice(
                                id = VOICE_PREFIX + dir.name,
                                engineId = ID,
                                displayName = "Piper · " + dir.name.removePrefix("vits-piper-vi_VN-"),
                                language = "vi-VN",
                            ),
                        )
                    } else {
                        speakers.map { (sid, name) ->
                            Voice(
                                id = "$VOICE_PREFIX${dir.name}$SPEAKER_SEPARATOR$sid",
                                engineId = ID,
                                displayName = name,
                                language = "vi-VN",
                            )
                        }
                    }
                }
        }

    override fun release() {
        runBlocking {
            mutex.withLock {
                tts?.release()
                tts = null
                loadedDir = null
            }
        }
    }

    /** The phonemizer writes tones as digits; models whose token set lacks them would drop the tones. */
    private fun compatible(dir: File): Boolean =
        File(dir, "tokens.txt").takeIf { it.isFile }?.readLines()?.let(::isCompatibleTokens) == true

    companion object {
        const val ID = "sherpa-piper"

        /** "piper:<dir>#<sid>" names one speaker of a multi-speaker model. */
        const val SPEAKER_SEPARATOR = '#'

        /** Speakers of a multi-speaker model, from `speakers.txt` ("<sid><TAB><name>" per line). */
        const val SPEAKERS_FILE = "speakers.txt"

        /** Close replacements for English sounds a voice may not have. */
        private val NEAREST: Map<Int, List<Int>> =
            mapOf(
                'ɹ'.code to listOf('r'.code, 'ɾ'.code),
                'ɡ'.code to listOf('g'.code, 'ɣ'.code),
                'ɚ'.code to listOf('ə'.code),
                'ɜ'.code to listOf('ə'.code),
                'ʌ'.code to listOf('ə'.code, 'a'.code),
                'æ'.code to listOf('ɛ'.code, 'a'.code),
                'ɑ'.code to listOf('a'.code),
                'ɒ'.code to listOf('ɔ'.code),
                'θ'.code to listOf('t'.code),
                'ð'.code to listOf('d'.code),
                'ʒ'.code to listOf('ʃ'.code, 'z'.code),
                'ʃ'.code to listOf('s'.code),
                'z'.code to listOf('s'.code),
            )

        private fun readSymbols(tokens: File): Set<Int> =
            runCatching {
                tokens
                    .readLines()
                    .mapNotNull { line ->
                        line.substringBeforeLast(' ').takeIf { it.codePointCount(0, it.length) == 1 }
                    }.map { it.codePointAt(0) }
                    .toSet() + ' '.code // the word separator ("  3" in the file) is always there
            }.getOrDefault(emptySet())

        fun dirOf(voiceId: String): String = voiceId.removePrefix(VOICE_PREFIX).substringBefore(SPEAKER_SEPARATOR)

        fun speakerOf(voiceId: String): Int = voiceId.substringAfter(SPEAKER_SEPARATOR, "0").toIntOrNull() ?: 0

        fun speakers(dir: File): List<Pair<Int, String>> =
            File(dir, SPEAKERS_FILE)
                .takeIf { it.isFile }
                ?.readLines()
                ?.mapNotNull { line ->
                    val sid = line.substringBefore('\t').trim().toIntOrNull() ?: return@mapNotNull null
                    sid to line.substringAfter('\t', "Giọng ${sid + 1}").trim()
                }.orEmpty()

        /** Voice ids of this engine start with this, so the player can pick the engine from the id. */
        const val VOICE_PREFIX = "piper:"

        /**
         * True when a voice's `tokens.txt` has the tone digits our phonemizer writes (models trained
         * on espeak-ng `vi` phonemes, like vi_VN-vais1000); other token sets would lose the tones.
         */
        fun isCompatibleTokens(lines: List<String>): Boolean =
            lines.map { it.substringBeforeLast(' ') }.containsAll(listOf("2", "4", "5", "6"))

        private const val MAX_MODEL_SPEED = 2f

        /**
         * Voice folders whose model turns the `, . ! ? : ;` that ends a text into a low throaty sound
         * (heard on "nhat-chat-luong-cao": at the end of each sentence or piece). They get the text
         * without that closing mark; the pause after it is the player's, not the model's.
         */
        private val BAD_ENDING_VOICES = listOf("nhat-chat-luong-cao")

        private val MARKS = ",.!?:;".map { it.code }.toSet()

        /** [phonemes] without the clause marks (and spaces) at their end. */
        fun dropTrailingMarks(phonemes: IntArray): IntArray {
            var end = phonemes.size
            while (end > 0 && (phonemes[end - 1] in MARKS || phonemes[end - 1] == ' '.code)) end--
            return phonemes.copyOf(end)
        }
    }
}
