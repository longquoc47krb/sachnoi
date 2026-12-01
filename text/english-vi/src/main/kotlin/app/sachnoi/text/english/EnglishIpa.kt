package app.sachnoi.text.english

/**
 * English words as espeak-style IPA, for a Vietnamese Piper voice to say them with English sounds
 * instead of Vietnamese syllables ("machine" → "məʃˈiːn"). Piper voices share espeak's symbol set
 * (θ ð æ ɹ ʃ ʒ ŋ w z v and the stress marks), so a Vietnamese voice can be given these phonemes.
 *
 * Pronunciations come from CMUdict with its stress digits; a word it lacks is guessed from its
 * spelling and stressed on its first vowel. The stress mark goes right before the vowel, as in the
 * Vietnamese table the voices were trained on ("t̪ˈoj").
 */
class EnglishIpa(
    private val pronunciations: () -> Pronunciations = { Pronunciations.cmudict },
) {
    /** IPA of one word (letters and apostrophes), or null when it has no letters. */
    fun word(word: String): String? {
        val w = word.lowercase().filter { it in 'a'..'z' || it == '\'' }.trim('\'')
        if (w.none { it in 'a'..'z' }) return null
        val phones = pronunciations().lookupStressed(w) ?: guess(w)
        if (phones.isEmpty()) return null
        return phones.joinToString("") { ipa(it) }
    }

    /** All words of [text], space-separated, in IPA. */
    fun text(text: String): String = WORD.findAll(text).mapNotNull { word(it.value) }.joinToString(" ")

    /** From the spelling, with primary stress on the first vowel. */
    private fun guess(word: String): List<String> {
        var stressed = false
        return Spelling.phones(word).map { p ->
            if (p in VOWELS) {
                (p + if (stressed) "0" else "1").also { stressed = true }
            } else {
                p
            }
        }
    }

    private fun ipa(phone: String): String {
        val base = phone.trimEnd('0', '1', '2')
        val stress = phone.lastOrNull()?.takeIf { it.isDigit() }
        if (base !in VOWELS) return CONSONANTS[base] ?: ""
        val vowel =
            when {
                base == "AH" && stress == '0' -> "ə"
                base == "ER" && stress == '0' -> "ɚ"
                base == "IH" && stress == '0' -> "ɪ"
                else -> VOWEL_IPA.getValue(base)
            }
        return when (stress) {
            '1' -> "ˈ$vowel"
            '2' -> "ˌ$vowel"
            else -> vowel
        }
    }

    companion object {
        /** Shared converter (CMUdict loads on first use). */
        val instance: EnglishIpa by lazy { EnglishIpa() }

        private val WORD = Regex("""[A-Za-z]+(?:['’][A-Za-z]+)*""")

        private val VOWEL_IPA =
            mapOf(
                "AA" to "ɑː",
                "AE" to "æ",
                "AH" to "ʌ",
                "AO" to "ɔː",
                "AW" to "aʊ",
                "AY" to "aɪ",
                "EH" to "ɛ",
                "ER" to "ɜː",
                "EY" to "eɪ",
                "IH" to "ɪ",
                "IY" to "iː",
                "OW" to "oʊ",
                "OY" to "ɔɪ",
                "UH" to "ʊ",
                "UW" to "uː",
            )
        private val VOWELS = VOWEL_IPA.keys

        private val CONSONANTS =
            mapOf(
                "B" to "b",
                "CH" to "tʃ",
                "D" to "d",
                "DH" to "ð",
                "F" to "f",
                "G" to "ɡ",
                "HH" to "h",
                "JH" to "dʒ",
                "K" to "k",
                "L" to "l",
                "M" to "m",
                "N" to "n",
                "NG" to "ŋ",
                "P" to "p",
                "R" to "ɹ",
                "S" to "s",
                "SH" to "ʃ",
                "T" to "t",
                "TH" to "θ",
                "V" to "v",
                "W" to "w",
                "Y" to "j",
                "Z" to "z",
                "ZH" to "ʒ",
            )
    }
}
