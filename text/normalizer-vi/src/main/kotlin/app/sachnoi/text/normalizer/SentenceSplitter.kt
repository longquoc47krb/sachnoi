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

        // 1b. A list number ("2.") that BreakIterator left at the end of the previous item
        //     belongs to the next item.
        val moved = moveListMarkers(text, ranges)

        // 2. Merge wrong breaks.
        val merged = mutableListOf<IntRange>()
        for (range in moved) {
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

    /** Moves a trailing "<n>." / "<n>)" from a range to the start of the next one when it follows a sentence end. */
    private fun moveListMarkers(
        text: String,
        ranges: List<IntRange>,
    ): List<IntRange> {
        val result = mutableListOf<IntRange>()
        var carryFrom = -1
        for ((i, range) in ranges.withIndex()) {
            val current = if (carryFrom >= 0) carryFrom..range.last else range
            carryFrom = -1
            val body = text.substring(current).trimEnd()
            val marker = TRAILING_LIST_MARKER.find(body)
            if (marker != null && i < ranges.lastIndex) {
                val markerStart = current.first + marker.groups[1]!!.range.first
                result += current.first until markerStart
                carryFrom = markerStart
            } else {
                result += current
            }
        }
        return result
    }

    private fun shouldMerge(
        previous: String,
        next: String,
    ): Boolean {
        // "1." alone is a list number: it goes with its item.
        if (LIST_MARKER.matches(previous.trim())) return true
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

        /** "1." "2)" — a list number standing alone. */
        val LIST_MARKER = Regex("""^\d{1,3}[.)]$""")

        /** A sentence end followed by a short list number: "… rau. 2." (group 1 is the number). */
        val TRAILING_LIST_MARKER = Regex("""[\p{L}\p{N}"”')\]][.!?…]["”')\]]*\s+(\d{1,2}[.)])$""")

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
