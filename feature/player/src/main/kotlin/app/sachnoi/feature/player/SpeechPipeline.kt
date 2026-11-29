package app.sachnoi.feature.player

import android.util.Log
import app.sachnoi.audio.cache.AudioCache
import app.sachnoi.text.normalizer.LanguageGuesser
import app.sachnoi.text.normalizer.PauseRules
import app.sachnoi.text.normalizer.PronunciationDictionary
import app.sachnoi.text.normalizer.VietnameseNormalizer
import app.sachnoi.tts.api.PcmAudio
import app.sachnoi.tts.api.TtsEngine
import app.sachnoi.tts.api.Voice
import app.sachnoi.tts.system.SystemTtsEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Producer/consumer reading pipeline (OFFLINE_TTS.md §2):
 * a producer synthesizes up to [PREFETCH] sentences ahead; a consumer writes them to an
 * [AudioTrack][PcmStreamPlayer] in order and reports which sentence is being heard.
 *
 * A sentence that takes longer than [WATCHDOG_MS] to synthesize (Android TTS engines can hang
 * when the OS freezes them in the background) triggers [EngineHolder.reset] and one retry;
 * if that fails too, the sentence is skipped instead of stalling the book.
 */
class SpeechPipeline(
    private val scope: CoroutineScope,
    private val engines: EngineHolder,
    private val listener: Listener,
    /** What the engine should say for a displayed sentence (numbers, dates, abbreviations → words). */
    speechText: (text: String, voiceId: String) -> String = { text, _ -> VietnameseNormalizer.normalize(text) },
    /** Sentences heard before or pre-rendered are played from here instead of being synthesized. */
    cache: AudioCache? = null,
) {
    private val audio = SentenceAudio(engines, speechText, cache, scope)

    interface Listener {
        /** Main thread. The sentence at [index] starts playing. */
        fun onSentenceStart(index: Int)

        /** Main thread. Every sentence was played. */
        fun onFinished()

        /** Main thread. [index] could not be synthesized and was skipped. */
        fun onSentenceFailed(
            index: Int,
            error: Throwable,
        )
    }

    private var job: Job? = null
    private var player: PcmStreamPlayer? = null

    @Volatile private var paused = false

    val isRunning: Boolean get() = job?.isActive == true

    fun start(
        sentences: List<String>,
        from: Int,
        voiceId: String,
        speed: Float,
        pitch: Float,
        /** Voice for English sentences, or null to read everything with [voiceId]. */
        englishVoiceId: String? = null,
    ) {
        stop()
        paused = false
        if (from !in sentences.indices) return
        val voices = LanguageVoices.assign(sentences, voiceId, englishVoiceId)
        job =
            scope.launch {
                val chunks = Channel<Pair<Int, PcmAudio?>>(PREFETCH)
                val producer =
                    launch(Dispatchers.Default) {
                        for (i in from until sentences.size) {
                            chunks.send(i to synthesize(i, sentences[i], voices[i], speed, pitch))
                        }
                        chunks.close()
                    }
                try {
                    withContext(Dispatchers.IO) {
                        for ((i, pcm) in chunks) {
                            withContext(Dispatchers.Main) { listener.onSentenceStart(i) }
                            if (pcm == null || pcm.samples.isEmpty()) continue
                            val out = playerFor(pcm.sampleRate)
                            if (!out.write(pcm)) break
                            out.writeSilence((PauseRules.gapAfterMs(sentences[i]) / speed).toInt())
                        }
                        player?.drain()
                    }
                    if (!producer.isCancelled) withContext(Dispatchers.Main) { listener.onFinished() }
                } finally {
                    producer.cancel()
                }
            }
    }

    fun pause() {
        paused = true
        player?.pause()
    }

    fun resume() {
        paused = false
        player?.resume()
    }

    fun stop() {
        job?.cancel()
        job = null
        player?.release()
        player = null
    }

    private fun playerFor(sampleRate: Int): PcmStreamPlayer {
        player?.takeIf { it.sampleRate == sampleRate }?.let { return it }
        player?.let {
            it.drain()
            it.release()
        }
        return PcmStreamPlayer(sampleRate).also {
            if (paused) it.pause()
            player = it
        }
    }

    private suspend fun synthesize(
        index: Int,
        text: String,
        voiceId: String,
        speed: Float,
        pitch: Float,
    ): PcmAudio? {
        var lastError: Throwable? = null
        repeat(ATTEMPTS) { attempt ->
            try {
                return withTimeout(WATCHDOG_MS) {
                    val (pcm, engineSpeed) = audio.engineAudio(text, voiceId, speed, pitch)
                    if (speed > engineSpeed) TimeStretch.apply(pcm, speed / engineSpeed) else pcm
                }
            } catch (e: TimeoutCancellationException) {
                Log.w(TAG, "sentence $index: engine stuck for ${WATCHDOG_MS}ms, restarting (attempt ${attempt + 1})")
                lastError = e
                engines.reset()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "sentence $index failed (attempt ${attempt + 1})", e)
                lastError = e
            }
        }
        val error = lastError ?: IllegalStateException("synthesis failed")
        withContext(Dispatchers.Main) { listener.onSentenceFailed(index, error) }
        return null
    }

    companion object {
        const val PREFETCH = 4
        const val WATCHDOG_MS = 10_000L
        private const val ATTEMPTS = 2
        private const val TAG = "SpeechPipeline"
    }
}

/**
 * Audio for one displayed sentence at the engine's speed: from [cache] when it was heard or
 * pre-rendered before, otherwise synthesized and then cached. Shared by playback and pre-rendering
 * so both compute the same cache key.
 */
class SentenceAudio(
    private val engines: EngineHolder,
    private val speechText: (text: String, voiceId: String) -> String,
    private val cache: AudioCache?,
    /** Where cache writes run without holding up playback. */
    private val scope: CoroutineScope,
) {
    /** Returns the audio and the speed it was made at (above the engine's limit the caller time-stretches). */
    suspend fun engineAudio(
        text: String,
        voiceId: String,
        speed: Float,
        pitch: Float,
    ): Pair<PcmAudio, Float> {
        val spoken = speechText(text, voiceId).ifBlank { text }
        val engine = engines.get(voiceId)
        // Above what the engine does naturally, synthesize at its limit and time-stretch the rest.
        val engineSpeed = speed.coerceAtMost(engine.maxSpeed)
        val c = cache?.takeIf { it.enabled } ?: return engine.synthesize(spoken, engineSpeed, pitch) to engineSpeed
        val key = c.key(spoken, voiceId, engineSpeed, pitch)
        c.get(key)?.let { return it to engineSpeed }
        val pcm = engine.synthesize(spoken, engineSpeed, pitch)
        scope.launch { c.put(key, pcm) }
        return pcm to engineSpeed
    }

    /** Synthesizes and caches [text] unless it is cached already; true if it had to be synthesized. */
    suspend fun prerender(
        text: String,
        voiceId: String,
        speed: Float,
        pitch: Float,
    ): Boolean {
        val c = cache?.takeIf { it.enabled } ?: return false
        val spoken = speechText(text, voiceId).ifBlank { text }
        val engine = engines.get(voiceId)
        val engineSpeed = speed.coerceAtMost(engine.maxSpeed)
        val key = c.key(spoken, voiceId, engineSpeed, pitch)
        if (c.contains(key)) return false
        c.put(key, engine.synthesize(spoken, engineSpeed, pitch))
        return true
    }
}

/**
 * Owns the TTS engine; recreates it when the watchdog fires, the voice changes, or the new voice
 * belongs to another engine ([factory] picks the engine from the voice id).
 */
class EngineHolder(
    private val factory: (voiceId: String) -> TtsEngine,
    private val engineIdOf: (voiceId: String) -> String,
) {
    // One engine per kind (Piper, Android TTS) so English sentences can go to Android TTS between
    // Vietnamese Piper sentences without reloading the model each time.
    private val engines = HashMap<String, TtsEngine>()
    private val voices = HashMap<String, String>()
    private val mutex = Mutex()

    suspend fun get(voiceId: String): TtsEngine =
        mutex.withLock {
            val kind = engineIdOf(voiceId)
            val e = engines.getOrPut(kind) { factory(voiceId) }
            if (voices[kind] != voiceId) {
                e.init(Voice(id = voiceId, engineId = e.id, displayName = voiceId, language = "vi-VN"))
                voices[kind] = voiceId
            }
            e
        }

    suspend fun reset() =
        mutex.withLock {
            engines.values.forEach { it.release() }
            engines.clear()
            voices.clear()
        }

    fun release() {
        engines.values.forEach { it.release() }
        engines.clear()
        voices.clear()
    }
}

/**
 * What the engine is given for a sentence: the user's pronunciations, then (for Vietnamese voices)
 * the Vietnamese normalizer. English voices get the text as written: they read numbers themselves.
 */
object SpeechText {
    fun of(dictionary: () -> PronunciationDictionary): (String, String) -> String =
        { text, voiceId ->
            val t = dictionary().apply(text)
            if (SystemTtsEngine.isEnglish(voiceId)) t else VietnameseNormalizer.normalize(t)
        }
}

/** Which voice reads each sentence: English sentences go to [english] when it is set. */
object LanguageVoices {
    fun assign(
        sentences: List<String>,
        primary: String,
        english: String?,
    ): List<String> {
        if (english == null) return List(sentences.size) { primary }
        return LanguageGuesser.assign(sentences).map {
            if (it ==
                LanguageGuesser.Language.ENGLISH
            ) {
                english
            } else {
                primary
            }
        }
    }
}
