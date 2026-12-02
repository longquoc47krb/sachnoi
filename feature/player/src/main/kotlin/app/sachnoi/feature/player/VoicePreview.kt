package app.sachnoi.feature.player

import android.content.Context
import app.sachnoi.core.model.PauseSettings
import app.sachnoi.text.normalizer.Clauses
import app.sachnoi.text.normalizer.HeadingLayout
import app.sachnoi.text.normalizer.PauseKind
import app.sachnoi.text.normalizer.PronunciationDictionary
import app.sachnoi.text.normalizer.ProsodyAnalyzer
import app.sachnoi.text.normalizer.ProsodyStyle
import app.sachnoi.text.normalizer.SentenceSplitter
import app.sachnoi.text.normalizer.VietnameseNormalizer
import app.sachnoi.tts.api.PcmAudio
import app.sachnoi.tts.api.Voice
import app.sachnoi.tts.onnx.SherpaPiperEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

/** Speaks a short sample with any voice id (Piper or Android TTS), outside the reading pipeline. */
object VoicePreview {
    const val ENGLISH_SAMPLE = "Hello. This is the voice that will read the English passages of your books."
    const val MIXED_SAMPLE = "Tôi đang học machine learning bằng Python, rồi đọc Alice in Wonderland trên laptop."

    /** Every kind of pause: commas, semicolon, colon, question, exclamation, ellipsis, a new paragraph. */
    const val PAUSE_SAMPLE =
        "Trời đã tối, gió lạnh thổi qua hàng cây; con đường vắng tanh.\n" +
            "Anh dừng lại, hỏi: “Có ai ở đó không?” Không ai trả lời!\n" +
            "Chỉ có tiếng lá rơi… và bước chân của chính anh."

    /** "Xin chào Long, giọng đọc này đọc lúc 14 giờ 5 phút ngày 2 tháng 12 năm 2026." */
    fun greeting(
        name: String = "",
        now: LocalDateTime = LocalDateTime.now(),
    ): String =
        "Xin chào ${name.trim().ifBlank { "bạn" }}, giọng đọc này đọc lúc " +
            "${now.hour} giờ ${now.minute} phút ngày ${now.dayOfMonth} tháng ${now.monthValue} năm ${now.year}."

    /** Narration, dialogue, a question, an exclamation, emotions and a trailing-off line. */
    const val EXPRESSIVE_SAMPLE =
        "Bà cụ chậm rãi bước vào nhà.\n" +
            "– Ai đấy?\n" +
            "– Cháu đây ạ! – thằng bé reo lên.\n" +
            "Bà thì thầm: “Vào đi con, khẽ thôi kẻo em thức.”\n" +
            "– Sao giờ này mới về? – ông quát.\n" +
            "Thằng bé cúi đầu, không nói gì…"

    /**
     * Reads [text] sentence by sentence like the player does: with [expressiveness] (0–3) each
     * sentence gets its prosody, and the pauses between sentences follow it.
     */
    suspend fun play(
        context: Context,
        voiceId: String,
        speed: Float = 1f,
        pitch: Float = 1f,
        text: String = greeting(),
        dictionary: PronunciationDictionary = PronunciationDictionary.EMPTY,
        expressiveness: Int = 0,
        vietnamizeEnglish: Boolean = false,
        /** With [vietnamizeEnglish]: English words with English sounds (see [englishSounds]). */
        englishPhonemes: Boolean = false,
        volume: Float = 1f,
        pauses: PauseSettings = PauseSettings(),
        normalize: Boolean = true,
        /** Lines of [text] that are topic headings; null: found as the reader would find them. */
        headingLines: Set<Int>? = null,
    ) {
        val engine = Engines.create(context, voiceId, Expressiveness.piperTuning(expressiveness))
        try {
            engine.init(Voice(id = voiceId, engineId = engine.id, displayName = voiceId, language = "vi-VN"))
            val engineSpeed = speed.coerceAtMost(engine.maxSpeed)
            val split = SentenceSplitter().split(text)
            val sentences = split.map { it.text }.ifEmpty { listOf(text) }
            // A line break before a sentence starts a paragraph, as in a book.
            val paragraphStart = { i: Int ->
                i in 1..split.lastIndex && '\n' in text.substring(split[i - 1].end, split[i].start)
            }
            val headings = headingLines ?: HeadingLayout.apply(text, autoSplit = false).headingLines
            val topic = { i: Int ->
                split.getOrNull(i)?.let { s -> text.substring(0, s.start).count { it == '\n' } in headings } == true
            }
            val gaps = ReadingGaps.of(sentences, paragraphStart, pauses, chapterEnd = false, topicHeading = topic)
            val structure = ReadingGaps.headingStyles(sentences, paragraphStart, topic)
            val intensity = Expressiveness.intensity(expressiveness)
            val styles =
                if (intensity >
                    0f
                ) {
                    ProsodyAnalyzer.analyze(sentences).map { it.scaled(intensity) }
                } else {
                    sentences.map { ProsodyStyle.NEUTRAL }
                }.mapIndexed { i, style -> structure[i] ?: style }
            val piperEnglish = vietnamizeEnglish && voiceId.startsWith(SherpaPiperEngine.VOICE_PREFIX)
            val sounds = piperEnglish && englishPhonemes
            val norm: (String) -> String = { if (normalize) VietnameseNormalizer.normalize(it) else it }
            // English sounds: the text is made ready here (dictionary, then English IPA and normalized
            // Vietnamese), so it is given to the engine as it is.
            val speech: (String, String) -> String =
                if (sounds) {
                    { t, _ -> t }
                } else {
                    SpeechText.of({ dictionary }, normalize)
                }
            var out: PcmStreamPlayer? = null
            try {
                // Parts of a sentence voiced on their own: quotes, asides, ellipses, dashes, stressed words.
                val spans =
                    if (intensity > 0f) {
                        ProsodyAnalyzer.spans(sentences).mapIndexed { i, list ->
                            if (structure[i] != null) null else list.map { it.scaled(intensity) }.takeIf { it.size > 1 }
                        }
                    } else {
                        null
                    }
                // One piece of text to audio: the engine's own sentence or clause by clause.
                val synthesize: suspend (String) -> PcmAudio = { sentence ->
                    val said =
                        when {
                            sounds -> englishSounds(dictionary.apply(sentence), norm = norm)
                            piperEnglish -> vietnamize(sentence)
                            else -> sentence
                        }
                    val clauses = if (pauses.innerPauses) Clauses.split(said) else emptyList()
                    if (clauses.size < 2) {
                        engine.synthesize(speech(said, voiceId), engineSpeed, pitch)
                    } else {
                        PcmJoin.join(
                            clauses.map { engine.synthesize(speech(it.text, voiceId), engineSpeed, pitch) },
                            List(clauses.size) { false },
                            clauses.dropLast(1).map { c ->
                                (ReadingGaps.msFor(pauses, c.pause ?: PauseKind.COMMA) / engineSpeed).toInt()
                            },
                        )
                    }
                }
                sentences.forEachIndexed { i, sentence ->
                    val pcm =
                        spans?.get(i)?.let { parts ->
                            SpanAudio.render(parts, styles[i], speed, volume) { synthesize(it) to engineSpeed }
                        } ?: TimeStretch.process(
                            synthesize(sentence),
                            tempo = speed / engineSpeed * styles[i].speed,
                            pitch = styles[i].pitch,
                            gain = styles[i].volume * volume,
                        )
                    withContext(Dispatchers.IO) {
                        val player = out ?: PcmStreamPlayer(pcm.sampleRate).also { out = it }
                        player.write(pcm)
                        player.writeSilence((gaps[i] * styles[i].pauseAfter / speed).toInt())
                    }
                }
                withContext(Dispatchers.IO) { out?.drain() }
            } finally {
                out?.release()
            }
        } finally {
            engine.release()
        }
    }
}
