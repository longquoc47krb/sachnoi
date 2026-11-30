package app.sachnoi.text.normalizer

/**
 * Topic headings written in capitals ("C. RONALDO ÁM ẢNH VỀ SỰ HOÀN HẢO", "PHẦN MỘT: TUỔI THƠ"):
 * read with the pause of a chapter title after them.
 *
 * - [isCapsHeading]: a sentence that is (almost) all capitals;
 * - [splitGlued]: a capital heading glued to the start of a paragraph ("SỰ HOÀN HẢO Trong suốt…")
 *   goes on a line of its own.
 *
 * Abbreviations at the start of an ordinary sentence ("HLV Park nói…", "UBND TP. HCM cho biết…")
 * are not headings: a heading has at least [MIN_WORDS] capital words and [MIN_LETTERS] letters.
 */
object CapsHeadings {
    private const val MIN_WORDS = 3
    private const val MIN_LETTERS = 10
    private const val MAX_HEADING_CHARS = 120
    private const val UPPER_SHARE = 0.85
    private val WORD = Regex("""\p{L}+""")

    /** A capital word ("RONALDO", "C.", "II:"), then the first word of the paragraph ("Trong", "Năm"). */
    private val GLUED = Regex("""^((?:[\p{Lu}\d][\p{Lu}\d.,:;'’\-–]*\s+)+?)(?=\p{Lu}\p{Ll})""")

    fun isCapsHeading(sentence: String): Boolean {
        val s = sentence.trim()
        if (s.length > MAX_HEADING_CHARS) return false
        val words = WORD.findAll(s).map { it.value }.toList()
        val letters = words.sumOf { it.length }
        if (words.size < MIN_WORDS || letters < MIN_LETTERS) return false
        val upper = words.sumOf { w -> w.count { it.isUpperCase() } }
        return upper >= letters * UPPER_SHARE
    }

    /** Puts a capital heading glued to the start of a line on a line of its own. */
    fun splitGlued(text: String): String =
        text
            .split('\n')
            .joinToString("\n") { line ->
                val m = GLUED.find(line) ?: return@joinToString line
                val head = m.groupValues[1].trim()
                val rest = line.substring(m.range.last + 1).trim()
                if (rest.isEmpty() || !isCapsHeading(head)) line else head + "\n" + rest
            }
}
