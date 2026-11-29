package app.sachnoi.tts.system

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume

/**
 * Thin wrapper over Android [TextToSpeech] for sentence-by-sentence reading.
 *
 * Sentences are queued in the engine ([TextToSpeech.QUEUE_ADD]) so playback is gapless
 * even when the screen is off; progress is reported per utterance id.
 */
class SystemTts(
    context: Context,
) {
    interface Listener {
        fun onStart(utteranceId: String)

        fun onDone(utteranceId: String)

        fun onError(
            utteranceId: String,
            errorCode: Int,
        )
    }

    enum class VietnameseSupport { OFFLINE_VOICE, NEEDS_NETWORK, MISSING_DATA, NOT_SUPPORTED }

    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    var listener: Listener? = null

    /** Engine package in use (e.g. com.google.android.tts), available after [init]. */
    var enginePackage: String? = null
        private set

    /**
     * Binds to a TTS engine that supports Vietnamese. The system default engine is tried
     * first; some OEM defaults (e.g. com.oplus.ttsaccessibilityengine) have no Vietnamese,
     * so the other installed engines (usually Google TTS) are tried next.
     */
    suspend fun init(): Boolean {
        if (tts != null) return true
        val default = create(null) ?: return false
        val defaultPackage = default.defaultEngine
        if (supportsVietnamese(default)) return attach(default, defaultPackage)
        val others = default.engines.map { it.name }.filter { it != defaultPackage }
        for (pkg in others) {
            val engine = create(pkg) ?: continue
            if (supportsVietnamese(engine)) {
                default.shutdown()
                return attach(engine, pkg)
            }
            engine.shutdown()
        }
        return attach(default, defaultPackage) // No Vietnamese anywhere: caller shows MISSING/NOT_SUPPORTED.
    }

    private suspend fun create(enginePackage: String?): TextToSpeech? =
        suspendCancellableCoroutine { cont ->
            var created: TextToSpeech? = null
            created =
                TextToSpeech(
                    appContext,
                    { status ->
                        if (status == TextToSpeech.SUCCESS) {
                            if (cont.isActive) cont.resume(created) else created?.shutdown()
                        } else {
                            created?.shutdown()
                            if (cont.isActive) cont.resume(null)
                        }
                    },
                    enginePackage,
                )
            cont.invokeOnCancellation { created.shutdown() }
        }

    private fun supportsVietnamese(engine: TextToSpeech): Boolean =
        runCatching { engine.isLanguageAvailable(VIETNAMESE) >= TextToSpeech.LANG_AVAILABLE }.getOrDefault(false)

    private fun attach(
        engine: TextToSpeech,
        pkg: String?,
    ): Boolean {
        tts = engine
        enginePackage = pkg
        engine.setOnUtteranceProgressListener(progressListener)
        selectVietnamese()
        return true
    }

    fun vietnameseSupport(): VietnameseSupport {
        val engine = tts ?: return VietnameseSupport.NOT_SUPPORTED
        val voices =
            runCatching { engine.voices.orEmpty() }.getOrDefault(emptySet()).filter {
                it.locale.language ==
                    "vi"
            }
        return when {
            voices.any {
                !it.isNetworkConnectionRequired &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
            } ->
                VietnameseSupport.OFFLINE_VOICE
            voices.isNotEmpty() -> VietnameseSupport.NEEDS_NETWORK
            else ->
                when (engine.isLanguageAvailable(VIETNAMESE)) {
                    TextToSpeech.LANG_MISSING_DATA -> VietnameseSupport.MISSING_DATA
                    TextToSpeech.LANG_NOT_SUPPORTED -> VietnameseSupport.NOT_SUPPORTED
                    else -> VietnameseSupport.OFFLINE_VOICE
                }
        }
    }

    /** Name of the Vietnamese voice in use, for diagnostics. */
    fun currentVoiceName(): String? = runCatching { tts?.voice?.name }.getOrNull()

    fun setSpeechRate(rate: Float) {
        tts?.setSpeechRate(rate)
    }

    fun setPitch(pitch: Float) {
        tts?.setPitch(pitch)
    }

    /** Installed offline Vietnamese voice names (e.g. vi-vn-x-vid-local), best first. */
    fun vietnameseVoiceNames(): List<String> = offlineVietnameseVoices().map { it.name }

    /** Uses the voice called [name], or the best offline Vietnamese voice when null/unknown. */
    fun selectVoice(name: String?) {
        val engine = tts ?: return
        val voices = offlineVietnameseVoices()
        val chosen = voices.firstOrNull { it.name == name } ?: voices.firstOrNull()
        if (chosen != null) engine.voice = chosen
    }

    /** Installed offline English voices, American first, then British and others. */
    fun englishVoiceNames(): List<String> = offlineVoices("en").map { it.name }

    /** Uses the English voice called [name], or the best offline English voice (en-US first). */
    fun selectEnglishVoice(name: String?) {
        val engine = tts ?: return
        val voices = offlineVoices("en")
        val chosen = voices.firstOrNull { it.name == name } ?: voices.firstOrNull()
        if (chosen != null) {
            engine.voice = chosen
        } else {
            engine.language = Locale.US
        }
    }

    private fun offlineVoices(language: String): List<android.speech.tts.Voice> =
        runCatching { tts?.voices.orEmpty() }
            .getOrDefault(emptySet())
            .filter { it.locale.language == language && !it.isNetworkConnectionRequired }
            .filter { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }
            .sortedWith(
                compareByDescending<android.speech.tts.Voice> { it.locale.country == "US" }
                    .thenByDescending { it.locale.country == "GB" }
                    .thenByDescending { it.name.endsWith("-local") }
                    .thenBy { it.name },
            )

    /**
     * Synthesizes [text] into a WAV [file] without playing it. Returns false on engine error.
     * Calls must not overlap; the caller serialises them.
     */
    suspend fun synthesizeToFile(
        text: String,
        file: File,
    ): Boolean {
        val engine = tts ?: return false
        val id = FILE_PREFIX + fileCounter.incrementAndGet()
        val done = CompletableDeferred<Int>()
        pendingFiles[id] = done
        try {
            file.parentFile?.mkdirs()
            if (engine.synthesizeToFile(text, Bundle.EMPTY, file, id) != TextToSpeech.SUCCESS) return false
            return done.await() == TextToSpeech.SUCCESS
        } catch (e: kotlinx.coroutines.CancellationException) {
            engine.stop()
            throw e
        } finally {
            pendingFiles.remove(id)
        }
    }

    private val pendingFiles = ConcurrentHashMap<String, CompletableDeferred<Int>>()
    private val fileCounter = AtomicLong()

    private fun offlineVietnameseVoices(): List<android.speech.tts.Voice> =
        runCatching { tts?.voices.orEmpty() }
            .getOrDefault(emptySet())
            .filter { it.locale.language == "vi" && !it.isNetworkConnectionRequired }
            .filter { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }
            .sortedWith(compareByDescending<android.speech.tts.Voice> { it.name.endsWith("-local") }.thenBy { it.name })

    /** Queues [items] (utteranceId to text). [flush] drops whatever is queued or speaking. */
    fun speak(
        items: List<Pair<String, String>>,
        flush: Boolean,
    ) {
        val engine = tts ?: return
        items.forEachIndexed { i, (id, text) ->
            val mode = if (flush && i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            engine.speak(text, mode, Bundle.EMPTY, id)
        }
    }

    fun stop() {
        tts?.stop()
    }

    fun shutdown() {
        tts?.shutdown()
        tts = null
    }

    private fun selectVietnamese() {
        val engine = tts ?: return
        engine.language = VIETNAMESE
        offlineVietnameseVoices().firstOrNull()?.let { engine.voice = it }
    }

    private val progressListener =
        object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {
                listener?.onStart(utteranceId)
            }

            override fun onDone(utteranceId: String) {
                pendingFiles[utteranceId]?.complete(TextToSpeech.SUCCESS) ?: listener?.onDone(utteranceId)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) {
                pendingFiles[utteranceId]?.complete(TextToSpeech.ERROR)
                    ?: listener?.onError(utteranceId, TextToSpeech.ERROR)
            }

            override fun onError(
                utteranceId: String,
                errorCode: Int,
            ) {
                pendingFiles[utteranceId]?.complete(errorCode) ?: listener?.onError(utteranceId, errorCode)
            }
        }

    private companion object {
        val VIETNAMESE: Locale = Locale.forLanguageTag("vi-VN")
        const val FILE_PREFIX = "file-"
    }
}
