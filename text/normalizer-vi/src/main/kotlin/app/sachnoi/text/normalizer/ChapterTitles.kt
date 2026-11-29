package app.sachnoi.text.normalizer

import java.text.Normalizer

/**
 * Keeps a chapter's title on a line of its own, so it is shown as the heading and read with a pause
 * after it instead of running into the first sentence:
 *
 * - "CHƯƠNG II: BÓNG ĐÁ Trong suốt mùa giải…" → "CHƯƠNG II: BÓNG ĐÁ" / "Trong suốt mùa giải…";
 * - a title already on its own line and repeated at the start of the next paragraph loses the copy.
 *
 * The title comes from the book's table of contents; it matches whatever the case, spacing and
 * punctuation between its words (": . - –"). Titles the app made up ("Phần 3") are not used.
 */
object ChapterTitles {
    private val WORD = Regex("""[\p{L}\p{N}]+""")
    private val GENERATED = listOf(Regex("""^Phần \d+$"""), Regex("""^Trang \d+[–-]\d+$"""), Regex("""^Mở đầu$"""))
    private const val MIN_TITLE_LETTERS = 3
    private const val NL = '\n'

    fun separate(
        text: String,
        title: String?,
    ): String {
        val prefix = titlePattern(title) ?: return text
        val lines = text.split(NL).toMutableList()
        val first = lines.indexOfFirst { it.isNotBlank() }
        if (first < 0) return text
        val m = prefix.find(lines[first]) ?: return text
        val rest = lines[first].substring(m.range.last + 1).trim()
        if (rest.isNotEmpty() && rest.any { it.isLetterOrDigit() }) {
            // Title glued to the first paragraph: give it its own line.
            lines[first] =
                lines[first]
                    .substring(0, m.range.last + 1)
                    .trim()
                    .trimEnd(':', '-', '–', '—')
                    .trim()
            lines.add(first + 1, rest)
        } else {
            // Title alone on its line: drop a copy of it at the start of the next paragraph.
            val next = (first + 1 until lines.size).firstOrNull { lines[it].isNotBlank() } ?: return text
            val copy = prefix.find(lines[next]) ?: return text
            val after = lines[next].substring(copy.range.last + 1).trim()
            if (after.isEmpty() || after.none { it.isLetterOrDigit() }) lines.removeAt(next) else lines[next] = after
        }
        return lines.joinToString(NL.toString())
    }

    /** The title's words in order at the very start of a line, anything but letters between them. */
    private fun titlePattern(title: String?): Regex? {
        val clean = title?.trim()?.takeIf { t -> t.isNotEmpty() && GENERATED.none { it.matches(t) } } ?: return null
        val words = WORD.findAll(Normalizer.normalize(clean, Normalizer.Form.NFC)).map { it.value }.toList()
        if (words.isEmpty() || words.sumOf { it.length } < MIN_TITLE_LETTERS) return null
        val body = words.joinToString("""[^\p{L}\p{N}]+""") { Regex.escape(it) }
        // Ends at a word boundary: "Chương 1" must not match the start of "Chương 10".
        return Regex("""^\s*$body(?![\p{L}\p{N}])[\s:.\-–—]*""", setOf(RegexOption.IGNORE_CASE))
    }
}
