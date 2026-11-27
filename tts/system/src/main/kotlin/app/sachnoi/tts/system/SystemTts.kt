package app.sachnoi.tts.system

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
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
    val enginePackage: String? get() = tts?.defaultEngine

    suspend fun init(): Boolean {
        if (tts != null) return true
        return suspendCancellableCoroutine { cont ->
            var created: TextToSpeech? = null
            created =
                TextToSpeech(appContext) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        tts = created
                        created?.setOnUtteranceProgressListener(progressListener)
                        selectVietnamese()
                        if (cont.isActive) cont.resume(true)
                    } else {
                        created?.shutdown()
                        if (cont.isActive) cont.resume(false)
                    }
                }
            cont.invokeOnCancellation { if (tts == null) created.shutdown() }
        }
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
        val best =
            runCatching { engine.voices.orEmpty() }
                .getOrDefault(emptySet())
                .filter { it.locale.language == "vi" && !it.isNetworkConnectionRequired }
                .filter { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }
                .maxByOrNull { it.quality }
        if (best != null) engine.voice = best
    }

    private val progressListener =
        object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {
                listener?.onStart(utteranceId)
            }

            override fun onDone(utteranceId: String) {
                listener?.onDone(utteranceId)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) {
                listener?.onError(utteranceId, TextToSpeech.ERROR)
            }

            override fun onError(
                utteranceId: String,
                errorCode: Int,
            ) {
                listener?.onError(utteranceId, errorCode)
            }
        }

    private companion object {
        val VIETNAMESE: Locale = Locale.forLanguageTag("vi-VN")
    }
}
