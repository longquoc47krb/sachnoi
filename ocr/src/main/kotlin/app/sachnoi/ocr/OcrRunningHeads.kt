package app.sachnoi.ocr

/**
 * Drops the running head (and foot) that OCR reads as a line of the page: the page number and the
 * book or chapter title, side by side, as the first or last line of a page:
 *
 *     16 Ì CHẾT VÌ CHỨNG KHOÁN          (even page: number, rule, book title)
 *     CON GẤU VĨ ĐẠI CỦA PHỐ WALL I 23  (odd page: chapter title, rule, number)
 *
 * The rule "|" comes out as `|`, `I`, `Ì`, `Í`, `l`, `!`, `I!`…, the number sometimes as `2]` or
 * glued to the rule (`I4]`). To leave body text alone, a line counts only when it is short, at the
 * very top or bottom of the page, has a number and a rule at one end ("1. GIỚI THIỆU" has none),
 * and either the rule is a real `|` or the title is mostly in capitals ("12 I người…" is not).
 * A head whose rule OCR lost entirely is left to the repeated-line filter of the PDF cleaner.
 *
 * Works on OCR output (paragraphs separated by blank lines) and on saved OCR pages (lines with a
 * paragraph mark on a line of its own): blank and mark-only lines are skipped and kept.
 */
object OcrRunningHeads {
    private const val MAX_CHARS = 90
    private const val MIN_LETTERS = 3
    private const val MIN_CAPITALS = 0.6

    /** A page number as OCR leaves it: digits and what digits are misread as ("I16", "2]"); one real digit at least. */
    private const val NUMBER = """[\dIlO][\d\]\[lIOo]{0,3}"""

    /** The rule "|" as OCR leaves it: `|`, `I`, `Ì`, `l`, `!`, `¡`, `J`, `1`… (one or two of them). */
    private const val RULE = """[|¦!¡IÌÍìílJj1\[\]/]{1,2}"""

    private val NUMBER_FIRST = Regex("""^\s*($NUMBER)\s*($RULE)\s+(\S.*?)\s*$""")
    private val NUMBER_LAST = Regex("""^\s*(.*?\S)\s+($RULE)\s*($NUMBER)\s*$""")

    /** [page] without its running head and foot. */
    fun strip(page: String): String {
        val lines = page.split('\n').toMutableList()
        val content = lines.indices.filter { lines[it].isNotBlank() }
        if (content.size < 2) return page
        val drop = listOf(content.first(), content.last()).distinct().filter { isRunningHead(lines[it]) }
        if (drop.isEmpty()) return page
        for (i in drop.sortedDescending()) {
            lines.removeAt(i)
            // A head on its own paragraph leaves its paragraph mark behind: drop that too, unless it
            // closes the text above (a foot glued to the last paragraph).
            val aboveEnds = i == 0 || lines[i - 1].isBlank()
            if (i < lines.size && lines[i].isBlank() && aboveEnds) lines.removeAt(i)
        }
        return lines.joinToString("\n")
    }

    fun isRunningHead(line: String): Boolean {
        val t = line.trim()
        if (t.length > MAX_CHARS) return false
        NUMBER_FIRST.matchEntire(t)?.let { m ->
            if (isNumber(m.groupValues[1]) && looksLikeTitle(m.groupValues[3], m.groupValues[2])) return true
        }
        NUMBER_LAST.matchEntire(t)?.let { m ->
            if (isNumber(m.groupValues[3]) && looksLikeTitle(m.groupValues[1], m.groupValues[2])) return true
        }
        return false
    }

    private fun isNumber(token: String) = token.any { it.isDigit() }

    private fun looksLikeTitle(
        text: String,
        rule: String,
    ): Boolean {
        val letters = text.filter { it.isLetter() }
        if (letters.length < MIN_LETTERS) return false
        if ('|' in rule || '¦' in rule) return true
        return letters.count { it.isUpperCase() } >= letters.length * MIN_CAPITALS
    }
}
