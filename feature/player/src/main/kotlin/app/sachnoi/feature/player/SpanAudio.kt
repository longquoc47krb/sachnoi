package app.sachnoi.feature.player

import app.sachnoi.text.normalizer.ProsodySpan
import app.sachnoi.text.normalizer.ProsodyStyle
import app.sachnoi.tts.api.PcmAudio

/**
 * Reads a sentence span by span (see [ProsodySpan]): each span is synthesized as it is, shaped
 * with the sentence's style and its own, and the spans are joined with their pauses. The words
 * are the sentence's own; only tempo, pitch, loudness and pauses differ between the parts.
 */
object SpanAudio {
    /**
     * [synth] makes the audio of a span's text and the speed it was made at (above the engine's
     * limit the rest is time-stretched here).
     */
    suspend fun render(
        spans: List<ProsodySpan>,
        style: ProsodyStyle,
        speed: Float,
        volume: Float,
        synth: suspend (String) -> Pair<PcmAudio, Float>,
    ): PcmAudio {
        val pieces =
            spans.map { span ->
                val (pcm, engineSpeed) = synth(span.text)
                TimeStretch.process(
                    pcm,
                    tempo = speed / engineSpeed * style.speed * span.speed,
                    pitch = style.pitch * span.pitch,
                    gain = style.volume * volume * span.volume,
                )
            }
        val gaps = spans.dropLast(1).map { (it.pauseAfterMs / speed).toInt() }
        return PcmJoin.join(pieces, List(pieces.size) { false }, gaps)
    }
}
