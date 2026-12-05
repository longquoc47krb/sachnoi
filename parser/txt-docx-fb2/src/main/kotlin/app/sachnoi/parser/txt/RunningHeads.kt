package app.sachnoi.parser.txt

import java.text.Normalizer

/**
 * Running heads of a scanned (OCR) book that ended up in the text: "42 ! CHẾT VÌ CHỨNG KHOÁN" at the
 * start of the paragraph where a page began. Read aloud they interrupt the sentence every page.
 *
 * A head is a page number, maybe a stray mark, then a run of capital words; the same words (ignoring
 * accents, which OCR gets wrong) must open at least [MIN_REPEAT] paragraphs. The head is cut off, and
 * when what is left continues the previous paragraph (lower case, which did not end a sentence) it is
 * joined back to it: the page break fell inside a paragraph.
 */
internal object RunningHeads {
    private const val MIN_REPEAT = 8
    private const val KEY_WORDS = 3

    /** The page number and the marks OCR makes of the rule beside it ("!", "¡", "l", "Ì"): up to two, of one or two characters. */
    private const val PAGE_MARK = """^\s*\d{1,4}\s*(?:[^\p{N}\s]{1,2}\s+){0,2}"""

    private val HEAD = Regex(PAGE_MARK + """((?:\p{Lu}[\p{Lu}\p{M}]*\s+){2,7}\p{Lu}[\p{Lu}\p{M}]*)(?!\p{L})""")
    private val PAGE_MARK_AT_START = Regex(PAGE_MARK)
    private val SENTENCE_END = Regex("""[.!?…:;"”»)\]]\s*$""")

    fun strip(paragraphs: List<DocxParser.Paragraph>): List<DocxParser.Paragraph> {
        // OCR tools often style running heads as headings too: they are looked at whatever their level.
        val found = paragraphs.map { p -> HEAD.find(p.text) }
        val byKey = found.filterNotNull().groupBy { key(it.groupValues[1]) }.filterValues { it.size >= MIN_REPEAT }
        if (byKey.isEmpty()) return paragraphs
        // How many words the head has: the commonest length of its capital run.
        val words =
            byKey.mapValues { (_, matches) ->
                matches.groupingBy { it.groupValues[1].trim().split(Regex("\\s+")).size }.eachCount().maxBy { it.value }.key
            }
        val out = mutableListOf<DocxParser.Paragraph>()
        for ((i, p) in paragraphs.withIndex()) {
            val match = found[i]
            val n = match?.let { words[key(it.groupValues[1])] }
            if (match == null || n == null) {
                out += p
                continue
            }
            val rest = dropWords(p.text.substring(match.range.first), n)
            if (rest.isBlank()) continue
            val previous = out.lastOrNull()
            if (previous != null && previous.level == 0 && p.level == 0 && rest.first().isLowerCase() && !SENTENCE_END.containsMatchIn(previous.text)) {
                out[out.lastIndex] = previous.copy(text = previous.text + " " + rest)
            } else {
                out += p.copy(text = rest)
            }
        }
        return out
    }

    /** Drops the page number, the stray mark and the first [n] words of [text]. */
    private fun dropWords(
        text: String,
        n: Int,
    ): String {
        var rest = text.replaceFirst(PAGE_MARK_AT_START, "")
        repeat(n) { rest = rest.replaceFirst(Regex("""^\S+\s*"""), "") }
        return rest.trim()
    }

    /** First words without accents and case: "CHỦNG" and "CHỨNG" are the same head. */
    private fun key(run: String): String =
        Normalizer
            .normalize(run.trim(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace('Đ', 'D')
            .replace('đ', 'd')
            .uppercase()
            .split(Regex("\\s+"))
            .take(KEY_WORDS)
            .joinToString(" ")
}
