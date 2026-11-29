package app.sachnoi.feature.player

import app.sachnoi.core.model.PauseSettings
import app.sachnoi.core.model.PauseType
import app.sachnoi.text.normalizer.PauseKind
import app.sachnoi.text.normalizer.PauseRules

/**
 * Smart pauses: the silence after each sentence of a chapter (ms at normal speed), from the
 * user's [PauseSettings]. The sentence's own punctuation decides the pause; before a new paragraph
 * it is at least the paragraph pause, after the chapter's last sentence at least the chapter pause.
 */
object ReadingGaps {
    fun msFor(
        pauses: PauseSettings,
        kind: PauseKind,
    ): Int = pauses[PauseType.valueOf(kind.name)]

    fun of(
        sentences: List<String>,
        paragraphStart: (Int) -> Boolean,
        pauses: PauseSettings,
        chapterEnd: Boolean = true,
    ): List<Int> =
        sentences.indices.map { i ->
            val own = msFor(pauses, PauseRules.kindOf(sentences[i]))
            when {
                i == sentences.lastIndex && chapterEnd -> maxOf(own, pauses[PauseType.CHAPTER])
                i < sentences.lastIndex && paragraphStart(i + 1) -> maxOf(own, pauses[PauseType.PARAGRAPH])
                else -> own
            }
        }
}
