package app.sachnoi.feature.player

import android.content.Context
import app.sachnoi.text.normalizer.PauseRules
import app.sachnoi.text.normalizer.PronunciationDictionary
import app.sachnoi.text.normalizer.ProsodyAnalyzer
import app.sachnoi.text.normalizer.ProsodyStyle
import app.sachnoi.text.normalizer.SentenceSplitter
import app.sachnoi.tts.api.Voice
import app.sachnoi.tts.onnx.SherpaPiperEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Speaks a short sample with any voice id (Piper or Android TTS), outside the reading pipeline. */
object VoicePreview {
    const val ENGLISH_SAMPLE = "Hello. This is the voice that will read the English passages of your books."
    const val MIXED_SAMPLE = "Tôi đang học machine learning bằng Python, rồi đọc Alice in Wonderland trên laptop."
    const val SAMPLE = "Xin chào anh Long. Giọng đọc này đọc vào ngày 27/11/2026 lúc 20h30."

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
        text: String = SAMPLE,
        dictionary: PronunciationDictionary = PronunciationDictionary.EMPTY,
        expressiveness: Int = 0,
        vietnamizeEnglish: Boolean = false,
    ) {
        val engine = Engines.create(context, voiceId, Expressiveness.piperTuning(expressiveness))
        try {
            engine.init(Voice(id = voiceId, engineId = engine.id, displayName = voiceId, language = "vi-VN"))
            val engineSpeed = speed.coerceAtMost(engine.maxSpeed)
            val sentences = SentenceSplitter().split(text).map { it.text }.ifEmpty { listOf(text) }
            val intensity = Expressiveness.intensity(expressiveness)
            val styles =
                if (intensity >
                    0f
                ) {
                    ProsodyAnalyzer.analyze(sentences).map { it.scaled(intensity) }
                } else {
                    sentences.map { ProsodyStyle.NEUTRAL }
                }
            val speech = SpeechText.of { dictionary }
            var out: PcmStreamPlayer? = null
            try {
                sentences.forEachIndexed { i, sentence ->
                    val said =
                        if (vietnamizeEnglish &&
                            voiceId.startsWith(SherpaPiperEngine.VOICE_PREFIX)
                        ) {
                            vietnamize(sentence)
                        } else {
                            sentence
                        }
                    val raw = engine.synthesize(speech(said, voiceId), engineSpeed, pitch)
                    val pcm =
                        TimeStretch.process(
                            raw,
                            tempo = speed / engineSpeed * styles[i].speed,
                            pitch = styles[i].pitch,
                            gain = styles[i].volume,
                        )
                    withContext(Dispatchers.IO) {
                        val player = out ?: PcmStreamPlayer(pcm.sampleRate).also { out = it }
                        player.write(pcm)
                        player.writeSilence((PauseRules.gapAfterMs(sentence) * styles[i].pauseAfter / speed).toInt())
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
