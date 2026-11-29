package app.sachnoi.feature.player

import android.content.Context
import app.sachnoi.text.normalizer.PronunciationDictionary
import app.sachnoi.text.normalizer.VietnameseNormalizer
import app.sachnoi.tts.api.Voice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Speaks a short sample with any voice id (Piper or Android TTS), outside the reading pipeline. */
object VoicePreview {
    const val SAMPLE = "Xin chào. Đây là giọng đọc sách của bạn, đọc thử ngày 27/11/2026 lúc 20h30."

    suspend fun play(
        context: Context,
        voiceId: String,
        speed: Float = 1f,
        pitch: Float = 1f,
        text: String = SAMPLE,
        dictionary: PronunciationDictionary = PronunciationDictionary.EMPTY,
    ) {
        val engine = Engines.create(context, voiceId)
        try {
            engine.init(Voice(id = voiceId, engineId = engine.id, displayName = voiceId, language = "vi-VN"))
            val engineSpeed = speed.coerceAtMost(engine.maxSpeed)
            val raw = engine.synthesize(VietnameseNormalizer.normalize(dictionary.apply(text)), engineSpeed, pitch)
            val pcm = if (speed > engineSpeed) TimeStretch.apply(raw, speed / engineSpeed) else raw
            withContext(Dispatchers.IO) {
                val out = PcmStreamPlayer(pcm.sampleRate)
                try {
                    out.write(pcm)
                    out.drain()
                } finally {
                    out.release()
                }
            }
        } finally {
            engine.release()
        }
    }
}
