package app.sachnoi.ocr

/**
 * Fixes the letter/digit confusions Tesseract makes on old print, where "o" and "0" look alike:
 *
 * - `0` inside a word of letters ("kh0ng", "c0n", "ch0", "0ng") → `o` (`O` in an upper-case word);
 * - a lone `0` between two lower-case words ("che 0 đội nón") → `o`;
 * - `o`/`O` between digits ("2o23", "1O5") → `0`.
 *
 * Codes that mix one capital and a digit on purpose ("F0", "A0", "COVID-19") are left alone.
 */
object OcrPostCorrect {
    private val TOKEN = Regex("""\S+""")
    private val LETTER_O_BETWEEN_DIGITS = Regex("""(?<=\d)[oO](?=\d)""")

    /** Units and classifiers that follow a number ("0 đồng", "0 giờ"). */
    private val COUNTED =
        setOf(
            "đồng",
            "người",
            "giờ",
            "phút",
            "giây",
            "ngày",
            "tháng",
            "năm",
            "lần",
            "cái",
            "con",
            "chiếc",
            "độ",
            "mét",
            "km",
            "kg",
            "gam",
            "lít",
            "trang",
            "điểm",
            "phần",
            "xu",
            "hào",
            "quan",
            "tuổi",
        )

    /** Scanner dust read as symbols at a word's edge ("*có", "¬ủi", "~"). */
    private val STRAY_EDGE = Regex("""(?<=^|\s)[*~¬^_|`•·]+(?=\p{L})|(?<=\p{L})[*~¬^_|`•·]+(?=\s|$)""")

    /** Lines too short to be text: specks read as "a", "D", "*". */
    private const val MIN_LINE_CHARS = 3

    fun correct(text: String): String =
        text
            .lines()
            .map { it.replace(STRAY_EDGE, "").trim() }
            .filter { line -> line.isEmpty() || line.count { !it.isWhitespace() } >= MIN_LINE_CHARS }
            .joinToString(Char(10).toString()) { line ->
                val tokens = TOKEN.findAll(line).toList()
                val sb = StringBuilder(line)
                for ((i, m) in tokens.withIndex()) {
                    val fixed = fixToken(m.value, tokens.getOrNull(i - 1)?.value, tokens.getOrNull(i + 1)?.value)
                    if (fixed != m.value) sb.replace(m.range.first, m.range.last + 1, fixed)
                }
                sb.toString().replace(LETTER_O_BETWEEN_DIGITS, "0")
            }

    private fun fixToken(
        token: String,
        previous: String?,
        next: String?,
    ): String {
        if ('0' !in token) return token
        val core = token.trim { !it.isLetterOrDigit() }
        // A lone zero standing for the letter between two words.
        if (core == "0") {
            val nextWord = next?.trim { !it.isLetterOrDigit() }?.lowercase()
            val counted = nextWord in COUNTED // "0 đồng", "0 người": a real zero
            return if (!counted && isLowerWord(previous) && isLowerWord(next)) token.replace('0', 'o') else token
        }
        if (core.any { it.isDigit() && it != '0' }) return token // a real number or code ("10", "2020", "COVID-19")
        val letters = core.count { it.isLetter() }
        if (letters < 2) return token // "F0", "A0"
        val upper = core.filter { it.isLetter() }.all { it.isUpperCase() }
        val replacement = if (upper) 'O' else 'o'
        return token.replace('0', replacement)
    }

    private fun isLowerWord(token: String?): Boolean {
        val core = token?.trim { !it.isLetterOrDigit() } ?: return false
        return core.isNotEmpty() && core.all { it.isLetter() } && core.first().isLowerCase()
    }
}
