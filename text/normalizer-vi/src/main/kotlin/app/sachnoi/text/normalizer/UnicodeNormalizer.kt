package app.sachnoi.text.normalizer

import java.text.Normalizer

object UnicodeNormalizer {
    private val whitespace = Regex("[\\s\\u00A0]+")

    /** Zero-width characters inside words (PDF soft hyphens, joiners): no sound, and they split words. */
    private val invisible = Regex("[\\u00AD\\u200B\\u200C\\u200D\\u2060\\uFEFF]")

    /**
     * Text from PDFs often uses combining diacritics (NFD), which makes TTS models
     * mispronounce Vietnamese. Compose to NFC and collapse whitespace.
     */
    fun normalize(text: String): String =
        Normalizer
            .normalize(text, Normalizer.Form.NFC)
            // Capital Đ written as the look-alike Latin Ð (U+00D0): same shape, a different letter.
            .replace('Ð', 'Đ')
            .replace('ð', 'đ')
            .replace(invisible, "")
            .replace(whitespace, " ")
            .trim()
}
