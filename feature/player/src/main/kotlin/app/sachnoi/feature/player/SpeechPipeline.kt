package app.sachnoi.feature.player

import android.util.Log
import app.sachnoi.audio.cache.AudioCache
import app.sachnoi.text.normalizer.PauseRules
import app.sachnoi.text.normalizer.VietnameseNormalizer
import app.sachnoi.tts.api.PcmAudio
import app.sachnoi.tts.api.TtsEngine
import app.sachnoi.tts.api.Voice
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
    speechText: (String) -> String = VietnameseNormalizer::normalize,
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
    ) {
        stop()
        paused = false
        if (from !in sentences.indices) return
        job =
            scope.launch {
                val chunks = Channel<Pair<Int, PcmAudio?>>(PREFETCH)
                val producer =
                    launch(Dispatchers.Default) {
                        for (i in from until sentences.size) {
                            chunks.send(i to synthesize(i, sentences[i], voiceId, speed, pitch))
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
    private val speechText: (String) -> String,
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
        val spoken = speechText(text).ifBlank { text }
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
        val spoken = speechText(text).ifBlank { text }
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
    private var engine: TtsEngine? = null
    private var voiceId: String? = null
    private val mutex = Mutex()

    suspend fun get(voiceId: String): TtsEngine =
        mutex.withLock {
            val current = engine
            if (current != null && this.voiceId == voiceId) return@withLock current
            if (current != null && current.id != engineIdOf(voiceId)) {
                current.release()
                engine = null
            }
            val e = engine ?: factory(voiceId).also { engine = it }
            e.init(Voice(id = voiceId, engineId = e.id, displayName = voiceId, language = "vi-VN"))
            this.voiceId = voiceId
            e
        }

    suspend fun reset() =
        mutex.withLock {
            engine?.release()
            engine = null
            voiceId = null
        }

    fun release() {
        engine?.release()
        engine = null
    }
}
