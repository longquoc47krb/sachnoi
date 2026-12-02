package app.sachnoi.feature.player

import app.sachnoi.core.model.BilingualMode
import app.sachnoi.text.normalizer.Bilingual

/** What to read of one chapter of a bilingual book. */
data class BilingualPlan(
    /** Sentences not read (the other language). */
    val skip: Set<Int> = emptySet(),
    /** Sentence order (each paragraph next to its translation), or null for the page order. */
    val order: List<Int>? = null,
    /** Paragraph indexes not read, for dimming them on screen. */
    val skippedParagraphs: Set<Int> = emptySet(),
) {
    companion object {
        val NONE = BilingualPlan()

        /**
         * The plan for a chapter of [sentences] with paragraphs starting at [paragraphStarts]. Only a
         * chapter that really holds both languages is changed: a Vietnamese-only preface is read
         * whole even in "foreign only" mode.
         */
        fun of(
            sentences: List<String>,
            paragraphStarts: List<Int>,
            mode: BilingualMode?,
        ): BilingualPlan {
            if (mode == null || mode == BilingualMode.ALL || sentences.isEmpty()) return NONE
            val starts = paragraphStarts.ifEmpty { listOf(0) }
            val ranges = starts.indices.map { p -> starts[p] until (starts.getOrNull(p + 1) ?: sentences.size) }
            val paragraphs = ranges.map { r -> r.joinToString(" ") { sentences[it] } }
            val sides = Bilingual.classify(paragraphs)
            // "Only Vietnamese" needs just one Vietnamese paragraph to keep: a chapter with a single
            // English paragraph in front (or one translated paragraph) must not read it. The other
            // modes stay strict, so a few English quotes never silence a Vietnamese chapter.
            val keepsVietnamese =
                mode == BilingualMode.VIETNAMESE &&
                    sides.any { it == Bilingual.Side.VIETNAMESE } &&
                    sides.any { it == Bilingual.Side.FOREIGN }
            if (!keepsVietnamese && !Bilingual.isBilingual(sides)) return NONE
            return when (mode) {
                BilingualMode.INTERLEAVE ->
                    BilingualPlan(order = Bilingual.interleaveOrder(paragraphs).flatMap { ranges[it] })
                else -> {
                    val unwanted =
                        if (mode ==
                            BilingualMode.VIETNAMESE
                        ) {
                            Bilingual.Side.FOREIGN
                        } else {
                            Bilingual.Side.VIETNAMESE
                        }
                    val skipped = sides.indices.filter { sides[it] == unwanted }.toSet()
                    BilingualPlan(skip = skipped.flatMap { ranges[it] }.toSet(), skippedParagraphs = skipped)
                }
            }
        }
    }
}
