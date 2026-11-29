package app.sachnoi.parser.pdf

/**
 * Numbers misread by OCR (by Tesseract here, or by whatever made a scanned PDF's text layer):
 * "1ooo" → "1000", "1.ooo.ooo" → "1.000.000", "2O19" → "2019", "l995" → "1995".
 *
 * Only a token that starts with a digit (or with "l"/"I" right before digits) is touched: no
 * Vietnamese or English word starts with a digit, so words are never changed. In such a token
 * `o`/`O` become `0`, and `l`/`I` become `1` when a digit follows (a trailing "l" stays: "3l" is
 * three litres).
 */
object DigitConfusions {
    /** A number with letter look-alikes inside: starts with a digit, or with l/I then two digits. */
    private val SUSPECT =
        Regex("""(?<![\p{L}\p{N}])(?:\d[\doOlI.,]*[oOlI][\doOlI.,]*|[lI]\d{2,}[\doO.,]*)(?![\p{L}\p{N}])""")
    private val LOOKALIKE_ONE = Regex("""[lI](?=\d)""")
    private val TRAILING_PUNCTUATION = charArrayOf('.', ',')

    fun fix(text: String): String =
        SUSPECT.replace(text) { m ->
            val token = m.value
            val body = token.trimEnd(*TRAILING_PUNCTUATION)
            val tail = token.substring(body.length)
            val fixed = body.replace('o', '0').replace('O', '0').replace(LOOKALIKE_ONE, "1")
            // Something we did not mean to touch (letters left): leave the token as it was.
            if (fixed.any { it.isLetter() && it != 'l' && it != 'I' }) token else fixed + tail
        }
}
