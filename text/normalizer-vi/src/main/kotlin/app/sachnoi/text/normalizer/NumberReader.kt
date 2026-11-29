package app.sachnoi.text.normalizer

/**
 * Vietnamese number words (northern conventions):
 * 21 "hai mươi mốt", 24 "hai mươi tư", 25 "hai mươi lăm", 15 "mười lăm", 105 "một trăm linh năm",
 * 1 005 "một nghìn không trăm linh năm", 1 000 000 "một triệu".
 */
object NumberReader {
    private val DIGITS = arrayOf("không", "một", "hai", "ba", "bốn", "năm", "sáu", "bảy", "tám", "chín")

    /** Scale words for each group of three digits, least significant first. */
    private val SCALES = arrayOf("", "nghìn", "triệu", "tỷ", "nghìn tỷ", "triệu tỷ", "tỷ tỷ")

    /** Reads a non-negative integer given as digits (any length up to 21 digits; longer → digit by digit). */
    fun integer(digits: String): String {
        val clean = digits.trimStart('0')
        if (clean.isEmpty()) return DIGITS[0]
        if (clean.length > SCALES.size * 3) return digitByDigit(digits)
        val groups = clean.reversed().chunked(3).map { it.reversed().padStart(3, '0') }
        val parts = mutableListOf<String>()
        for (i in groups.indices.reversed()) {
            val g = groups[i]
            if (g == "000") continue
            val leading = parts.isEmpty()
            parts += triple(g[0] - '0', g[1] - '0', g[2] - '0', full = !leading)
            if (SCALES[i].isNotEmpty()) parts += SCALES[i]
        }
        return parts.joinToString(" ")
    }

    fun integer(n: Long): String = if (n < 0) "âm " + integer((-n).toString()) else integer(n.toString())

    fun digitByDigit(digits: String): String = digits.filter { it.isDigit() }.map { DIGITS[it - '0'] }.joinToString(" ")

    fun digit(d: Int): String = DIGITS[d]

    /**
     * Decimal with a Vietnamese-style fraction: "3,5" → "ba phẩy năm", "3,25" → "ba phẩy hai mươi lăm",
     * "3,05" → "ba phẩy không năm" (leading zeros and long fractions are read digit by digit).
     */
    fun decimal(
        intPart: String,
        fraction: String,
        separatorWord: String = "phẩy",
    ): String {
        val frac =
            if (fraction.startsWith('0') || fraction.length > 3) digitByDigit(fraction) else integer(fraction)
        return "${integer(intPart)} $separatorWord $frac"
    }

    /** "thứ nhất", "thứ tư", "thứ năm"... (the word after "thứ"). */
    fun ordinal(n: String): String =
        when (n.trimStart('0')) {
            "1" -> "nhất"
            "4" -> "tư"
            else -> integer(n)
        }

    /** Month after "tháng": "tháng tư", "tháng mười một". */
    fun month(n: Int): String = if (n == 4) "tư" else integer(n.toLong())

    private fun triple(
        h: Int,
        t: Int,
        u: Int,
        full: Boolean,
    ): String {
        val out = mutableListOf<String>()
        val withHundreds = full || h > 0
        if (withHundreds) out += "${DIGITS[h]} trăm"
        when {
            t == 0 && u == 0 -> Unit
            t == 0 -> out += if (withHundreds) "linh ${DIGITS[u]}" else DIGITS[u]
            t == 1 -> out += if (u == 0) "mười" else "mười ${if (u == 5) "lăm" else DIGITS[u]}"
            else -> {
                val unit =
                    when (u) {
                        0 -> ""
                        1 -> " mốt"
                        4 -> " tư"
                        5 -> " lăm"
                        else -> " ${DIGITS[u]}"
                    }
                out += "${DIGITS[t]} mươi$unit"
            }
        }
        return out.joinToString(" ")
    }
}
