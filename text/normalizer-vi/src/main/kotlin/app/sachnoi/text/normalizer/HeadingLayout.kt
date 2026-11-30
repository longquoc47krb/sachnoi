package app.sachnoi.text.normalizer

/**
 * What the reader decided about one line of a chapter (see [HeadingLayout]).
 *
 * - [heading] true: `line[start, end)` is a heading; the line is cut there into up to three
 *   paragraphs (before / heading / after). Cuts must fall on whitespace.
 * - [heading] false: the line stays one paragraph and is not read as a heading.
 */
data class HeadingDecision(
    val start: Int,
    val end: Int,
    val heading: Boolean,
) {
    companion object {
        /** "Gộp lại" / "Không phải tiêu đề". */
        val NONE = HeadingDecision(0, 0, heading = false)
    }
}

/** A chapter's text with topic headings on their own lines, and which lines are headings. */
data class ChapterLayout(
    val text: String,
    /** Indexes (in `text.split('\n')`) of the lines that are topic headings. */
    val headingLines: Set<Int>,
)

/**
 * Lays out a chapter's topic headings: a heading glued to a paragraph goes on a line of its own,
 * and heading lines are marked so they are read with a heading's pause and voice.
 *
 * The book's text is never changed: a cut only turns the whitespace between a heading and its
 * paragraph into a line break. Joining the lines again gives back the original words, in order,
 * with the same punctuation ([words] of both are equal).
 *
 * Without a decision, only [HeadingConfidence.HIGH] matches are used; MEDIUM and LOW ones are
 * left as they are for the reader to check.
 */
object HeadingLayout {
    private const val NL = '\n'

    /**
     * @param autoSplit false for text the reader wrote by hand: headings on their own lines are
     *   still recognised, but nothing is split without a decision.
     * @param decision the reader's decision for a line (by its exact text), or null.
     */
    fun apply(
        text: String,
        autoSplit: Boolean = true,
        decision: (String) -> HeadingDecision? = { null },
    ): ChapterLayout {
        val out = mutableListOf<String>()
        val headings = mutableSetOf<Int>()
        for (line in text.split(NL)) {
            val pieces = piecesOf(line, autoSplit, decision(line))
            for ((piece, isHeading) in pieces) {
                if (isHeading) headings += out.size
                out += piece
            }
        }
        return ChapterLayout(out.joinToString(NL.toString()), headings)
    }

    /** The paragraphs [line] becomes, each with whether it is a heading. */
    fun piecesOf(
        line: String,
        autoSplit: Boolean = true,
        decision: HeadingDecision? = null,
    ): List<Pair<String, Boolean>> {
        if (decision != null) {
            if (!decision.heading) return listOf(line to false)
            cut(line, decision.start, decision.end)?.let { return it }
            // A decision that no longer fits the line (should not happen: decisions are kept per exact line).
        }
        val match = CapsHeadings.analyze(line) ?: return listOf(line to false)
        if (match.confidence != HeadingConfidence.HIGH) return listOf(line to false)
        if (!match.glued) return listOf(line to true)
        if (!autoSplit) return listOf(line to false)
        return cut(line, 0, match.headEnd) ?: listOf(line to false)
    }

    /** [line] cut before [start] and after [end] (on whitespace only), the middle part a heading. */
    fun cut(
        line: String,
        start: Int,
        end: Int,
    ): List<Pair<String, Boolean>>? {
        if (start < 0 || end > line.length || start >= end) return null
        if (start > 0 && !line[start - 1].isWhitespace()) return null
        if (end < line.length && !line[end].isWhitespace()) return null
        val before = line.substring(0, start).trimEnd()
        val head = line.substring(start, end).trim()
        val after = line.substring(end).trimStart()
        if (head.isEmpty()) return null
        return buildList {
            if (before.isNotBlank()) add(before to false)
            add(head to true)
            if (after.isNotBlank()) add(after to false)
        }
    }

    /** The words of [text] in order, to check a layout kept every word ([apply] must not change them). */
    fun words(text: String): List<String> = text.split(Regex("""\s+""")).filter { it.isNotEmpty() }
}
