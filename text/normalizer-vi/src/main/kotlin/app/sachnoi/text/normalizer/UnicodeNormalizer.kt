package app.sachnoi.text.normalizer

import java.text.Normalizer

object UnicodeNormalizer {
    private val whitespace = Regex("[\\s\\u00A0\\u200B]+")

    /**
     * Text from PDFs often uses combining diacritics (NFD), which makes TTS models
     * mispronounce Vietnamese. Compose to NFC and collapse whitespace.
     */
    fun normalize(text: String): String =
        Normalizer
            .normalize(text, Normalizer.Form.NFC)
            .replace(whitespace, " ")
            .trim()
}
