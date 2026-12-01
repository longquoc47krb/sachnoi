package app.sachnoi.parser.pdf

import java.text.Normalizer
import kotlin.math.abs

/**
 * Compares running headers/footers the way OCR leaves them: the same line read a little
 * differently on every page.
 *
 * [of] folds a line to its shape: lower case, no diacritics (`đ` → `d`), every number `#`,
 * only letters, `#` and single spaces. [similar] accepts shapes within a few edits of each other
 * (≈ 20% of the length); short shapes, where one letter changes the word, must match exactly.
 */
internal object HeaderKey {
    private val MARKS = Regex("""\p{Mn}+""")
    private val DIGITS = Regex("""\d+""")
    private val OTHER = Regex("""[^\p{L}# ]+""")
    private val SPACES = Regex("""\s+""")

    /** Shapes shorter than this must be equal: "chuong #" and "chuong ##" are not one header. */
    private const val MIN_FUZZY_CHARS = 6

    /** Longer lines are compared exactly (headers are short; this bounds the work). */
    private const val MAX_FUZZY_CHARS = 60
    private const val MAX_EDIT_RATIO = 0.2

    fun of(text: String): String =
        Normalizer
            .normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(MARKS, "")
            .replace('đ', 'd')
            .replace(DIGITS, "#")
            .replace(OTHER, " ")
            .replace(SPACES, " ")
            .trim()

    fun similar(
        a: String,
        b: String,
    ): Boolean {
        if (a == b) return true
        val longest = maxOf(a.length, b.length)
        if (minOf(a.length, b.length) < MIN_FUZZY_CHARS || longest > MAX_FUZZY_CHARS) return false
        val limit = maxOf(1, (longest * MAX_EDIT_RATIO).toInt())
        if (abs(a.length - b.length) > limit) return false
        return editDistanceWithin(a, b, limit)
    }

    /** Levenshtein distance ≤ [limit], computed in a band of width 2·[limit] + 1 around the diagonal. */
    private fun editDistanceWithin(
        a: String,
        b: String,
        limit: Int,
    ): Boolean {
        val big = limit + 1
        var prev = IntArray(b.length + 1) { if (it <= limit) it else big }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur.fill(big)
            if (i <= limit) cur[0] = i
            var rowMin = cur[0]
            val from = maxOf(1, i - limit)
            val to = minOf(b.length, i + limit)
            for (j in from..to) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j - 1] + cost, prev[j] + 1, cur[j - 1] + 1).coerceAtMost(big)
                if (cur[j] < rowMin) rowMin = cur[j]
            }
            if (rowMin > limit) return false
            val t = prev
            prev = cur
            cur = t
        }
        return prev[b.length] <= limit
    }
}
