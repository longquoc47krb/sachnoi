package app.sachnoi.feature.player

import app.sachnoi.core.model.PauseSettings
import app.sachnoi.core.model.PauseType
import app.sachnoi.text.normalizer.CapsHeadings
import app.sachnoi.text.normalizer.PauseKind
import app.sachnoi.text.normalizer.PauseRules

/**
 * Smart pauses: the silence after each sentence of a chapter (ms at normal speed), from the
 * user's [PauseSettings]. The sentence's own punctuation decides the pause; before a new paragraph
 * it is at least the paragraph pause, after the chapter's last sentence at least the chapter pause.
 */
object ReadingGaps {
    private const val MAX_TITLE_CHARS = 100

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
            // The chapter title (a short first paragraph of one sentence): a heading's pause after it,
            // whatever punctuation it ends with ("Chương 1.", "CHƯƠNG II: BÓNG ĐÁ").
            val isTitle = i == 0 && sentences.size > 1 && paragraphStart(1) && sentences[0].length <= MAX_TITLE_CHARS
            // A heading in capitals ("C. RONALDO ÁM ẢNH VỀ SỰ HOÀN HẢO"): the same pause as a chapter title.
            val isCapsHeading = i < sentences.lastIndex && CapsHeadings.isCapsHeading(sentences[i])
            when {
                isTitle || isCapsHeading -> maxOf(own, pauses[PauseType.HEADING], pauses[PauseType.PARAGRAPH])
                i == sentences.lastIndex && chapterEnd -> maxOf(own, pauses[PauseType.CHAPTER])
                i < sentences.lastIndex && paragraphStart(i + 1) -> maxOf(own, pauses[PauseType.PARAGRAPH])
                else -> own
            }
        }
}
