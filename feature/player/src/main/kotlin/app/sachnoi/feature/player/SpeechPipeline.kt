package app.sachnoi.feature.player

import android.util.Log
import app.sachnoi.audio.cache.AudioCache
import app.sachnoi.text.english.EnglishIpa
import app.sachnoi.text.english.EnglishToVietnamese
import app.sachnoi.text.normalizer.Clauses
import app.sachnoi.text.normalizer.LanguageGuesser
import app.sachnoi.text.normalizer.MixedLanguage
import app.sachnoi.text.normalizer.PauseKind
import app.sachnoi.text.normalizer.PauseRules
import app.sachnoi.text.normalizer.PronunciationDictionary
import app.sachnoi.text.normalizer.ProsodyAnalyzer
import app.sachnoi.text.normalizer.ProsodySpan
import app.sachnoi.text.normalizer.ProsodyStyle
import app.sachnoi.text.normalizer.VietnameseNormalizer
import app.sachnoi.text.phonemizer.VietnamesePhonemizer
import app.sachnoi.tts.api.PcmAudio
import app.sachnoi.tts.api.TtsEngine
import app.sachnoi.tts.api.Voice
import app.sachnoi.tts.onnx.SherpaPiperEngine
import app.sachnoi.tts.system.SystemTtsEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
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
    plan: (text: String, voiceId: String, englishVoiceId: String?) -> List<SpeechPart> =
        SpeechText.planner({ PronunciationDictionary.EMPTY }),
    /** Sentences heard before or pre-rendered are played from here instead of being synthesized. */
    cache: AudioCache? = null,
    /** See [SentenceAudio]: the app's inner pauses, or null for the engine's own. */
    innerPauses: () -> ((PauseKind) -> Int)? = { null },
    /** Sentences prepared ahead of the one being heard (see [app.sachnoi.core.model.PerformanceProfile]). */
    private val prefetch: () -> Int = { PREFETCH },
) {
    private val audio = SentenceAudio(engines, plan, cache, scope, { cacheTag }, innerPauses)

    /** Set by the owner when the Piper tuning changes (see [PiperTuning.cacheTag]). */
    @Volatile var cacheTag: String = ""

    @Volatile private var englishVoice: String? = null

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
        /** Expressive reading strength (0 = flat), see [ProsodyStyle.scaled]. */
        expressiveness: Float = 0f,
        /** Pause after each sentence in ms at normal speed (see [ReadingGaps]); default: by punctuation. */
        gaps: List<Int>? = null,
        /** Sentences not to read (repeated headings); they are still reported as reached. */
        skip: Set<Int> = emptySet(),
        /** Loudness the app applies on top of the prosody. */
        volume: Float = 1f,
        /**
         * Order to read the sentences in (a permutation of their indexes; bilingual books read each
         * paragraph next to its translation). Null: in order. Reading starts where [from] is in it.
         */
        order: List<Int>? = null,
        /** Styles that win over the expressive ones: headings (see [ReadingGaps.headingStyles]). */
        structure: Map<Int, ProsodyStyle> = emptyMap(),
    ) {
        stop()
        paused = false
        if (from !in sentences.indices) return
        val voices = LanguageVoices.assign(sentences, voiceId, englishVoiceId)
        val styles =
            if (expressiveness > 0f) {
                ProsodyAnalyzer.analyze(sentences).map { it.scaled(expressiveness) }
            } else {
                List(sentences.size) { ProsodyStyle.NEUTRAL }
            }.mapIndexed { i, style -> structure[i] ?: style }
        // Parts of a sentence voiced on their own: quotes, asides, ellipses, dashes, stressed words.
        val spans =
            if (expressiveness > 0f) {
                ProsodyAnalyzer.spans(sentences).mapIndexed { i, list ->
                    if (i in structure) null else list.map { it.scaled(expressiveness) }.takeIf { it.size > 1 }
                }
            } else {
                null
            }
        englishVoice = englishVoiceId
        job =
            scope.launch {
                val chunks = Channel<Pair<Int, PcmAudio?>>(prefetch().coerceAtLeast(1))
                val producer =
                    launch(Dispatchers.Default) {
                        val sequence =
                            order?.let { o -> o.drop(o.indexOf(from).coerceAtLeast(0)) } ?: (from until sentences.size)
                        for (i in sequence) {
                            if (i in skip) {
                                chunks.send(i to null)
                                continue
                            }
                            chunks.send(
                                i to
                                    synthesize(
                                        i,
                                        sentences[i],
                                        voices[i],
                                        speed,
                                        pitch,
                                        styles[i],
                                        volume,
                                        spans?.get(i),
                                    ),
                            )
                        }
                        chunks.close()
                    }
                try {
                    // True only when every sentence was written: a dead audio track must not look
                    // like the end of the chapter (that jumped to the next chapter mid-reading).
                    val complete =
                        withContext(Dispatchers.IO) {
                            for ((i, pcm) in chunks) {
                                withContext(Dispatchers.Main) { listener.onSentenceStart(i) }
                                if (pcm == null || pcm.samples.isEmpty()) continue
                                if (!writeOrRetry(pcm)) return@withContext false
                                player?.writeSilence(
                                    (
                                        (
                                            gaps?.getOrNull(
                                                i,
                                            ) ?: PauseRules.gapAfterMs(sentences[i])
                                        ) * styles[i].pauseAfter /
                                            speed
                                    ).toInt(),
                                )
                            }
                            player?.drain()
                            true
                        }
                    if (complete && !producer.isCancelled) {
                        withContext(Dispatchers.Main) { listener.onFinished() }
                    } else if (!complete) {
                        Log.w(TAG, "audio output failed; playback stopped at the current sentence")
                    }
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

    /** Writes [pcm]; if the track died (audio route change, server restart), retries once on a new one. */
    private suspend fun writeOrRetry(pcm: PcmAudio): Boolean {
        if (playerFor(pcm.sampleRate).write(pcm)) return true
        // Stopped on purpose (a new start replaced this run): never touch the new run's track.
        if (!currentCoroutineContext().isActive) return false
        player?.release()
        player = null
        return playerFor(pcm.sampleRate).write(pcm)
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
        style: ProsodyStyle = ProsodyStyle.NEUTRAL,
        volume: Float = 1f,
        spans: List<ProsodySpan>? = null,
    ): PcmAudio? {
        var lastError: Throwable? = null
        repeat(ATTEMPTS) { attempt ->
            try {
                if (spans != null) {
                    return withTimeout(WATCHDOG_MS * spans.size) {
                        SpanAudio.render(
                            spans,
                            style,
                            speed,
                            volume,
                        ) { audio.engineAudio(it, voiceId, speed, pitch, englishVoice) }
                    }
                }
                return withTimeout(WATCHDOG_MS) {
                    val (pcm, engineSpeed) = audio.engineAudio(text, voiceId, speed, pitch, englishVoice)
                    // Prosody is applied after the cache: one cached sentence serves every style.
                    TimeStretch.process(
                        pcm,
                        tempo = speed / engineSpeed * style.speed,
                        pitch = style.pitch,
                        gain = style.volume * volume,
                    )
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

/** One piece of a sentence and the voice that says it. */
data class SpeechPart(
    val spoken: String,
    val voiceId: String,
)

/**
 * Audio for one displayed sentence at the engine's speed: from [cache] when it was heard or
 * pre-rendered before, otherwise synthesized and then cached. Shared by playback and pre-rendering
 * so both compute the same cache key. A sentence can be spoken by several voices (English terms
 * inside Vietnamese text); the parts are synthesized one by one and joined.
 */
class SentenceAudio(
    private val engines: EngineHolder,
    private val plan: (text: String, voiceId: String, englishVoiceId: String?) -> List<SpeechPart>,
    private val cache: AudioCache?,
    /** Where cache writes run without holding up playback. */
    private val scope: CoroutineScope,
    /** Extra cache-key text for engine settings that change the sound (Piper noise scales). */
    private val cacheTag: () -> String = { "" },
    /**
     * The app's pause after inner punctuation, or null to leave inner pauses to the engine. When set,
     * a sentence is spoken clause by clause (each cached on its own, so changing a pause keeps the
     * cache) and the clauses are joined with these pauses.
     */
    private val innerPauses: () -> ((PauseKind) -> Int)? = { null },
) {
    /** Returns the audio and the speed it was made at (above the engine's limit the caller time-stretches). */
    suspend fun engineAudio(
        text: String,
        voiceId: String,
        speed: Float,
        pitch: Float,
        englishVoiceId: String? = null,
    ): Pair<PcmAudio, Float> {
        val pauses = innerPauses()
        val clauses = if (pauses != null) Clauses.split(text) else emptyList()
        if (pauses == null || clauses.size < 2) {
            val parts = plan(text, voiceId, englishVoiceId)
            val engineSpeed = engineSpeed(parts, speed)
            return audioOf(parts, engineSpeed, pitch) to engineSpeed
        }
        val plans = clauses.map { plan(it.text, voiceId, englishVoiceId) }
        val engineSpeed = engineSpeed(plans.flatten(), speed)
        val pieces = plans.map { audioOf(it, engineSpeed, pitch) }
        val gaps = clauses.dropLast(1).map { (pauses(it.pause ?: PauseKind.COMMA) / engineSpeed).toInt() }
        return PcmJoin.join(pieces, List(pieces.size) { false }, gaps) to engineSpeed
    }

    private suspend fun audioOf(
        parts: List<SpeechPart>,
        engineSpeed: Float,
        pitch: Float,
    ): PcmAudio {
        val c = cache?.takeIf { it.enabled } ?: return synthesize(parts, engineSpeed, pitch)
        val key = key(c, parts, engineSpeed, pitch)
        c.get(key)?.let { return it }
        val pcm = synthesize(parts, engineSpeed, pitch)
        scope.launch { c.put(key, pcm) }
        return pcm
    }

    /** Synthesizes and caches [text] unless it is cached already; true if it had to be synthesized. */
    suspend fun prerender(
        text: String,
        voiceId: String,
        speed: Float,
        pitch: Float,
        englishVoiceId: String? = null,
    ): Boolean {
        val c = cache?.takeIf { it.enabled } ?: return false
        val clauses = if (innerPauses() != null) Clauses.split(text).map { it.text } else emptyList()
        val plans =
            if (clauses.size < 2) {
                listOf(plan(text, voiceId, englishVoiceId))
            } else {
                clauses.map { plan(it, voiceId, englishVoiceId) }
            }
        val engineSpeed = engineSpeed(plans.flatten(), speed)
        var made = false
        for (parts in plans) {
            val key = key(c, parts, engineSpeed, pitch)
            if (c.contains(key)) continue
            c.put(key, synthesize(parts, engineSpeed, pitch))
            made = true
        }
        return made
    }

    /** Above what an engine does naturally, synthesize at its limit and time-stretch the rest. */
    private suspend fun engineSpeed(
        parts: List<SpeechPart>,
        speed: Float,
    ): Float = parts.map { it.voiceId }.distinct().minOf { speed.coerceAtMost(engines.get(it).maxSpeed) }

    private fun key(
        c: AudioCache,
        parts: List<SpeechPart>,
        engineSpeed: Float,
        pitch: Float,
    ): String =
        if (parts.size == 1) {
            c.key(parts[0].spoken, parts[0].voiceId + cacheTag(), engineSpeed, pitch)
        } else {
            c.key(
                parts.joinToString(PART_SEPARATOR) { it.voiceId + VOICE_SEPARATOR + it.spoken },
                MIXED + cacheTag(),
                engineSpeed,
                pitch,
            )
        }

    private suspend fun synthesize(
        parts: List<SpeechPart>,
        engineSpeed: Float,
        pitch: Float,
    ): PcmAudio {
        if (parts.size == 1) return engines.get(parts[0].voiceId).synthesize(parts[0].spoken, engineSpeed, pitch)
        val pieces = parts.map { engines.get(it.voiceId).synthesize(it.spoken, engineSpeed, pitch) }
        val primary = parts.first().voiceId
        val secondary = parts.map { it.voiceId != primary }
        return PcmJoin.join(pieces, secondary, gapMs = (PART_GAP_MS / engineSpeed).toInt())
    }

    private companion object {
        const val MIXED = "mixed"
        const val PART_SEPARATOR = "\u0001"
        const val VOICE_SEPARATOR = "\u0002"
        const val PART_GAP_MS = 70f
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
    fun of(
        dictionary: () -> PronunciationDictionary,
        normalize: Boolean = true,
    ): (String, String) -> String =
        { text, voiceId ->
            val t = dictionary().apply(text)
            if (SystemTtsEngine.isEnglish(voiceId) || !normalize) t else VietnameseNormalizer.normalize(t)
        }

    /**
     * Parts of a sentence for [SentenceAudio]. With a Piper voice and an English voice available,
     * English names and terms inside Vietnamese text go to the English voice: Piper's Vietnamese
     * phonemizer could only spell them letter by letter. Android TTS voices handle them themselves.
     */
    fun planner(
        dictionary: () -> PronunciationDictionary,
        /** Piper keeps its own voice for English words, said the Vietnamese way (see [vietnamize]). */
        vietnamizeEnglish: () -> Boolean = { false },
        isSyllable: (String) -> Boolean = { VietnamesePhonemizer.instance.isFullyKnown(it) },
        /** Numbers, dates, units and abbreviations to words (Cài đặt › Chuẩn hoá số, ngày tháng). */
        normalize: () -> Boolean = { true },
        /** With [vietnamizeEnglish]: English words said with English sounds by the Piper voice, not respelled. */
        englishPhonemes: () -> Boolean = { false },
    ): (String, String, String?) -> List<SpeechPart> =
        { text, voiceId, englishVoiceId ->
            val norm: (String) -> String = { if (normalize()) VietnameseNormalizer.normalize(it) else it }
            val t = dictionary().apply(text)
            val piper = voiceId.startsWith(SherpaPiperEngine.VOICE_PREFIX)
            val mixed = englishVoiceId != null && piper && !SystemTtsEngine.isEnglish(voiceId)
            val segments = if (mixed) MixedLanguage.split(t, isSyllable) else emptyList()
            if (vietnamizeEnglish() && piper && englishPhonemes()) {
                // One voice, English sounds: English words become IPA the voice is given as is.
                listOf(SpeechPart(englishSounds(t, isSyllable, norm).ifBlank { text }, voiceId))
            } else if (vietnamizeEnglish() && piper) {
                // One voice, one synthesis: English words become Vietnamese syllables in place.
                listOf(SpeechPart(norm(vietnamize(t, isSyllable)).ifBlank { text }, voiceId))
            } else if (segments.size > 1 && englishVoiceId != null) {
                segments
                    .map { seg ->
                        if (seg.english) {
                            SpeechPart(seg.text.trim(), englishVoiceId)
                        } else {
                            SpeechPart(norm(seg.text).ifBlank { seg.text }, voiceId)
                        }
                    }.filter { part -> part.spoken.any { it.isLetterOrDigit() } }
                    .ifEmpty { listOf(SpeechPart(t, voiceId)) }
            } else {
                val spoken = if (SystemTtsEngine.isEnglish(voiceId)) t else norm(t)
                listOf(SpeechPart(spoken.ifBlank { text }, voiceId))
            }
        }
}

/**
 * [text] for a Vietnamese Piper voice saying English words with English sounds: Vietnamese parts
 * normalized ([norm]) as usual, English runs as IPA in `⟦…⟧` that the phonemizer copies as it is
 * ("Tôi học ⟦məʃˈiːn lˈɜːnɪŋ⟧ ở Hà Nội."). Punctuation after an English run is kept for the pauses.
 */
fun englishSounds(
    text: String,
    isSyllable: (String) -> Boolean = { VietnamesePhonemizer.instance.isFullyKnown(it) },
    norm: (String) -> String = { VietnameseNormalizer.normalize(it) },
): String {
    val segments = MixedLanguage.split(text, isSyllable)
    if (segments.none { it.english }) return norm(text)
    return segments.joinToString("") { seg ->
        if (!seg.english) {
            norm(seg.text)
        } else {
            val ipa = EnglishIpa.instance.text(seg.text)
            val trailing = seg.text.trimEnd().takeLastWhile { it in TRAILING_PUNCTUATION }
            if (ipa.isEmpty()) seg.text else " " + VietnamesePhonemizer.raw(ipa) + trailing + " "
        }
    }
}

private const val TRAILING_PUNCTUATION = ",.!?:;"

/** English words of [text] (see [MixedLanguage]) rewritten as Vietnamese syllables: "machine" → "mơ sin". */
fun vietnamize(
    text: String,
    isSyllable: (String) -> Boolean = { VietnamesePhonemizer.instance.isFullyKnown(it) },
): String {
    val segments = MixedLanguage.split(text, isSyllable)
    if (segments.none { it.english }) return text
    return segments.joinToString("") { if (it.english) EnglishVoice.vietnamizer.text(it.text) else it.text }
}

/** Shared English → Vietnamese converter (its dictionary loads on first use). */
object EnglishVoice {
    val vietnamizer: EnglishToVietnamese by lazy {
        EnglishToVietnamese({ VietnamesePhonemizer.instance.isFullyKnown(it) })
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
