package app.sachnoi.feature.player

import app.sachnoi.core.model.PauseSettings
import app.sachnoi.core.model.PauseType
import app.sachnoi.text.normalizer.PauseKind
import app.sachnoi.text.normalizer.PauseRules
import app.sachnoi.text.normalizer.ProsodyStyle

/**
 * Smart pauses: the silence after each sentence of a chapter (ms at normal speed), from the
 * user's [PauseSettings]. The sentence's own punctuation decides the pause; before a new paragraph
 * it is at least the paragraph pause, after the chapter's title the title pause, after a topic
 * heading the topic pause, after the chapter's last sentence at least the chapter pause.
 *
 * Topic headings come from the chapter's layout ([app.sachnoi.text.normalizer.HeadingLayout]):
 * [topicHeading] says which sentences belong to one.
 */
object ReadingGaps {
    private const val MAX_TITLE_CHARS = 100

    fun msFor(
        pauses: PauseSettings,
        kind: PauseKind,
    ): Int =
        when (kind) {
            // A short line without final punctuation inside a chapter: a sub-heading. (The
            // chapter's own title gets [PauseType.HEADING] in [of].)
            PauseKind.HEADING -> pauses[PauseType.TOPIC]
            else -> pauses[PauseType.valueOf(kind.name)]
        }

    /** The chapter title: a short first paragraph of one sentence ("Chương 1.", "CHƯƠNG II: BÓNG ĐÁ"). */
    fun isChapterTitle(
        sentences: List<String>,
        paragraphStart: (Int) -> Boolean,
    ): Boolean = sentences.size > 1 && paragraphStart(1) && sentences[0].length <= MAX_TITLE_CHARS

    fun of(
        sentences: List<String>,
        paragraphStart: (Int) -> Boolean,
        pauses: PauseSettings,
        chapterEnd: Boolean = true,
        topicHeading: (Int) -> Boolean = { false },
    ): List<Int> {
        val title = isChapterTitle(sentences, paragraphStart)
        return sentences.indices.map { i ->
            val own = msFor(pauses, PauseRules.kindOf(sentences[i]))
            val paragraphEnds = i < sentences.lastIndex && paragraphStart(i + 1)
            when {
                i == 0 && title -> maxOf(own, pauses[PauseType.HEADING], pauses[PauseType.PARAGRAPH])
                // The heading's last sentence: whatever punctuation it ends with.
                paragraphEnds && topicHeading(i) -> maxOf(own, pauses[PauseType.TOPIC], pauses[PauseType.PARAGRAPH])
                i == sentences.lastIndex && chapterEnd -> maxOf(own, pauses[PauseType.CHAPTER])
                paragraphEnds -> maxOf(own, pauses[PauseType.PARAGRAPH])
                else -> own
            }
        }
    }

    /**
     * How headings are voiced, whatever the expressiveness: the chapter title a little slower, a
     * topic heading slightly slower and louder. Their pause is set by [of] alone (pauseAfter = 1).
     */
    fun headingStyles(
        sentences: List<String>,
        paragraphStart: (Int) -> Boolean,
        topicHeading: (Int) -> Boolean,
    ): Map<Int, ProsodyStyle> =
        buildMap {
            sentences.indices.filter(topicHeading).forEach { put(it, TOPIC_STYLE) }
            if (isChapterTitle(sentences, paragraphStart)) put(0, TITLE_STYLE)
        }

    val TITLE_STYLE = ProsodyStyle(ProsodyStyle.Label.HEADING, speed = 0.9f)
    val TOPIC_STYLE = ProsodyStyle(ProsodyStyle.Label.HEADING, speed = 0.95f, volume = 1.08f)
}
