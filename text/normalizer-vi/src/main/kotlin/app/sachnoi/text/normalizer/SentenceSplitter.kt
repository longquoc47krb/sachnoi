package app.sachnoi.text.normalizer

import java.text.BreakIterator
import java.util.Locale

/** A sentence and its [start, end) offsets in the original text (for highlighting). */
data class Sentence(
    val text: String,
    val start: Int,
    val end: Int,
)

/**
 * Splits text into sentences for TTS.
 *
 * - Never crosses a line break: each line is treated as a paragraph.
 * - Uses [BreakIterator], then fixes common Vietnamese mistakes: title abbreviations
 *   ("GS. Minh", "TP. Huế") and segments that continue in lower case ("v.v. và …").
 * - Sentences longer than [maxLength] are cut at `; : ,` (then at a space) because long
 *   inputs make small TTS models slow and break their intonation.
 */
class SentenceSplitter(
    private val maxLength: Int = 300,
) {
    init {
        require(maxLength >= MIN_MAX_LENGTH) { "maxLength must be >= $MIN_MAX_LENGTH" }
    }

    fun split(text: String): List<Sentence> {
        val result = mutableListOf<Sentence>()
        var lineStart = 0
        while (lineStart <= text.length) {
            val lineEnd = text.indexOf('\n', lineStart).let { if (it < 0) text.length else it }
            splitParagraph(text, lineStart, lineEnd, result)
            lineStart = lineEnd + 1
        }
        return result
    }

    private fun splitParagraph(
        text: String,
        from: Int,
        to: Int,
        out: MutableList<Sentence>,
    ) {
        if (from >= to) return
        val iterator = BreakIterator.getSentenceInstance(VIETNAMESE)
        iterator.setText(text.substring(from, to))

        // 1. Raw BreakIterator ranges, absolute offsets.
        val ranges = mutableListOf<IntRange>()
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            ranges += (from + start) until (from + end)
            start = end
            end = iterator.next()
        }

        // 2. Merge wrong breaks.
        val merged = mutableListOf<IntRange>()
        for (range in ranges) {
            val previous = merged.lastOrNull()
            if (previous != null && shouldMerge(text.substring(previous), text.substring(range))) {
                merged[merged.lastIndex] = previous.first..range.last
            } else {
                merged += range
            }
        }

        // 3. Trim, drop segments without letters/digits, cut long ones.
        for (range in merged) {
            val trimmed = trim(text, range.first, range.last + 1) ?: continue
            cutLong(text, trimmed.first, trimmed.second, out)
        }
    }

    private fun shouldMerge(
        previous: String,
        next: String,
    ): Boolean {
        val firstLetter = next.firstOrNull { it.isLetterOrDigit() } ?: return true
        if (firstLetter.isLowerCase()) return true
        val lastToken =
            previous
                .trimEnd()
                .substringAfterLast(' ')
                .trimStart(*OPENING_PUNCTUATION)
                .lowercase()
        return lastToken in TITLE_ABBREVIATIONS || INITIAL.matches(lastToken)
    }

    private fun cutLong(
        text: String,
        from: Int,
        to: Int,
        out: MutableList<Sentence>,
    ) {
        var start = from
        while (to - start > maxLength) {
            val window = text.substring(start, start + maxLength)
            val minCut = maxLength / 3
            val cut =
                CUT_PRIORITY.firstNotNullOfOrNull { chars ->
                    window.indexOfLast { it in chars }.takeIf { it >= minCut }?.plus(1)
                } ?: window.lastIndexOf(' ').takeIf { it >= minCut } ?: maxLength
            trim(text, start, start + cut)?.let { (s, e) -> out += Sentence(text.substring(s, e), s, e) }
            start += cut
        }
        trim(text, start, to)?.let { (s, e) -> out += Sentence(text.substring(s, e), s, e) }
    }

    private fun trim(
        text: String,
        from: Int,
        to: Int,
    ): Pair<Int, Int>? {
        var s = from
        var e = to
        while (s < e && text[s].isWhitespace()) s++
        while (e > s && text[e - 1].isWhitespace()) e--
        if ((s until e).none { text[it].isLetterOrDigit() }) return null
        return s to e
    }

    private companion object {
        const val MIN_MAX_LENGTH = 30
        val VIETNAMESE: Locale = Locale.forLanguageTag("vi-VN")
        val OPENING_PUNCTUATION = charArrayOf('"', '“', '‘', '\'', '(', '[', '«')
        val CUT_PRIORITY = listOf(setOf(';', ':'), setOf(','), setOf('—', '–'))

        /** "A." "B." — initials in names. */
        val INITIAL = Regex("""^\p{L}\.$""")

        /** Abbreviations that are always followed by a name, so never end a sentence. */
        val TITLE_ABBREVIATIONS =
            (
                "ô. bà. gs. pgs. ts. ths. bs. ks. ls. nt. cn. gs.ts. pgs.ts. tp. q. p. tt. h. x. st. tr. đ/c. " +
                    "mr. mrs. ms. dr. prof. no. vol. fig."
            ).split(' ').toSet()
    }
}
