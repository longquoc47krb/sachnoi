package app.sachnoi.text.normalizer

object RomanNumerals {
    private val VALUES = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100, 'D' to 500, 'M' to 1000)
    private val CANONICAL = Regex("^M{0,4}(CM|CD|D?C{0,3})(XC|XL|L?X{0,3})(IX|IV|V?I{0,3})$")

    /** Value of a canonical upper-case Roman numeral (I–MMMMCMXCIX), or null. */
    fun parse(s: String): Int? {
        if (s.isEmpty() || !CANONICAL.matches(s)) return null
        var total = 0
        for (i in s.indices) {
            val v = VALUES.getValue(s[i])
            val next = s.getOrNull(i + 1)?.let(VALUES::getValue) ?: 0
            total += if (v < next) -v else v
        }
        return total
    }
}
