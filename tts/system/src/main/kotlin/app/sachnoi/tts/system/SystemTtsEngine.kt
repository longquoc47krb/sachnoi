package app.sachnoi.tts.system

import android.content.Context
import app.sachnoi.tts.api.PcmAudio
import app.sachnoi.tts.api.TtsEngine
import app.sachnoi.tts.api.Voice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * [TtsEngine] over Android TextToSpeech: each sentence is synthesized to a WAV file and read
 * back as PCM, so the app's own player handles playback, pausing mid-sentence, audio focus
 * and prefetching — the same pipeline the neural engine uses.
 */
class SystemTtsEngine(
    context: Context,
) : TtsEngine {
    override val id: String = ID

    private val tts = SystemTts(context)
    private val workFile = File(context.cacheDir, "tts-synth/sentence.wav")
    private val mutex = Mutex()
    private var initialised = false

    override suspend fun init(voice: Voice) =
        mutex.withLock {
            ensureInit()
            if (isEnglish(voice.id)) {
                tts.selectEnglishVoice(voice.id.removePrefix(ENGLISH_PREFIX).takeIf { it != DEFAULT_VOICE_ID })
            } else {
                tts.selectVoice(voice.id.takeIf { it != DEFAULT_VOICE_ID })
            }
        }

    /** Offline English voices of the system engine, for reading English passages. */
    suspend fun englishVoices(): List<Voice> =
        mutex.withLock {
            ensureInit()
            tts.englishVoiceNames().map { name ->
                Voice(
                    id = ENGLISH_PREFIX + name,
                    engineId = ID,
                    displayName = englishDisplayName(name),
                    language = "en",
                )
            }
        }

    override suspend fun synthesize(
        text: String,
        speed: Float,
        pitch: Float,
    ): PcmAudio =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                ensureInit()
                tts.setSpeechRate(speed)
                tts.setPitch(pitch)
                workFile.delete()
                check(tts.synthesizeToFile(text, workFile)) { "TextToSpeech failed for: ${text.take(40)}" }
                WavReader.read(workFile)
            }
        }

    override suspend fun availableVoices(): List<Voice> =
        mutex.withLock {
            ensureInit()
            tts.vietnameseVoiceNames().map { name ->
                Voice(id = name, engineId = ID, displayName = displayName(name), language = "vi-VN")
            }
        }

    /** Engine package in use, for diagnostics. */
    val enginePackage: String? get() = tts.enginePackage

    override fun release() {
        tts.shutdown()
        initialised = false
    }

    private suspend fun ensureInit() {
        if (!initialised) {
            check(tts.init()) { "Không khởi tạo được Android TextToSpeech" }
            initialised = true
        }
    }

    companion object {
        const val ID = "android-tts"

        /** Let the engine pick its best offline Vietnamese voice. */
        const val DEFAULT_VOICE_ID = "default"

        /** English voices of the system engine: "en:<voice name>", or [ENGLISH_DEFAULT]. */
        const val ENGLISH_PREFIX = "en:"
        const val ENGLISH_DEFAULT = ENGLISH_PREFIX + DEFAULT_VOICE_ID

        fun isEnglish(voiceId: String): Boolean = voiceId.startsWith(ENGLISH_PREFIX)

        /** "en-us-x-iol-local" → "Tiếng Anh (Mỹ) · iol". */
        fun englishDisplayName(voiceName: String): String {
            val lower = voiceName.lowercase()
            val region =
                when {
                    lower.startsWith("en-us") -> "Mỹ"
                    lower.startsWith("en-gb") -> "Anh"
                    lower.startsWith("en-au") -> "Úc"
                    lower.startsWith("en-in") -> "Ấn Độ"
                    else -> lower.substringAfter("en-").substringBefore("-").uppercase()
                }
            val code = lower.substringAfter("-x-", "").substringBefore("-")
            return "Tiếng Anh ($region)" + if (code.isNotEmpty()) " · $code" else ""
        }

        /** "vi-vn-x-vid-local" → "Giọng vid (offline)". */
        fun displayName(voiceName: String): String {
            val code = voiceName.removePrefix("vi-vn-x-").removePrefix("vi-VN-").substringBefore("-")
            val offline = if (voiceName.endsWith("-local")) " (offline)" else ""
            return "Giọng $code$offline"
        }
    }
}
