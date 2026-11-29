package app.sachnoi.text.normalizer

/**
 * Splits a Vietnamese sentence into Vietnamese and English runs, so English names and terms
 * ("machine learning", "Python", "Alice") can be read by an English voice instead of being
 * spelled out letter by letter.
 *
 * A word is English when it is plain ASCII, is not a Vietnamese syllable (written with or without
 * tone marks), is not a loanword the normalizer reads the Vietnamese way (email, Facebook…) and is
 * not an all-capitals acronym (read as Vietnamese letters). Short English function words
 * ("of", "in", "the") that are also Vietnamese syllables join an English run they touch.
 */
object MixedLanguage {
    data class Segment(
        val text: String,
        val english: Boolean,
    )

    private val WORD = Regex("""\p{L}+(?:['’\-]\p{L}+)*""")

    private val FUNCTION_WORDS =
        setOf(
            "a",
            "an",
            "the",
            "of",
            "in",
            "on",
            "at",
            "to",
            "and",
            "or",
            "for",
            "by",
            "is",
            "be",
            "as",
            "with",
            "my",
            "me",
        )

    /**
     * @param isSyllable true when a lower-case word is a Vietnamese syllable (the phonemizer's
     *   table); hyphenated words are checked part by part.
     */
    fun split(
        text: String,
        isSyllable: (String) -> Boolean,
    ): List<Segment> {
        val words = WORD.findAll(text).toList()
        if (words.isEmpty()) return listOf(Segment(text, false))
        val english =
            words
                .map { w -> isEnglishCandidate(w.value, isSyllable) }
                .toMutableList()
        // Function words join a neighbouring English run ("machine learning in practice").
        for (i in words.indices) {
            if (english[i]) continue
            val w = words[i].value.lowercase()
            if (w in FUNCTION_WORDS &&
                (english.getOrElse(i - 1) { false } || english.getOrElse(i + 1) { false })
            ) {
                english[i] = true
            }
        }
        if (english.none { it }) return listOf(Segment(text, false))

        // Label every character: word characters by their word; the gaps between two English
        // words stay English, everything else is Vietnamese.
        val label = BooleanArray(text.length)
        for ((i, w) in words.withIndex()) {
            for (c in w.range) label[c] = english[i]
            if (i + 1 < words.size && english[i] && english[i + 1]) {
                for (c in w.range.last + 1 until words[i + 1].range.first) label[c] = true
            }
        }
        val segments = ArrayList<Segment>()
        var start = 0
        for (c in 1..text.length) {
            if (c == text.length || label[c] != label[start]) {
                segments += Segment(text.substring(start, c), label[start])
                start = c
            }
        }
        // Runs with nothing to say (spaces, punctuation) are folded into the run before them.
        val merged = ArrayList<Segment>()
        for (s in segments) {
            val last = merged.lastOrNull()
            if (last != null && (s.text.none { it.isLetterOrDigit() } || last.english == s.english)) {
                merged[merged.lastIndex] = last.copy(text = last.text + s.text)
            } else {
                merged += s
            }
        }
        if (merged.size > 1 && merged[0].text.none { it.isLetterOrDigit() }) {
            merged[1] = merged[1].copy(text = merged[0].text + merged[1].text)
            merged.removeAt(0)
        }
        return merged
    }

    private fun isEnglishCandidate(
        word: String,
        isSyllable: (String) -> Boolean,
    ): Boolean {
        if (!word.all { it in 'a'..'z' || it in 'A'..'Z' || it == '\'' || it == '’' || it == '-' }) return false
        if (word.length >= 2 && word.all { !it.isLetter() || it.isUpperCase() }) return false // acronym
        val lower = word.lowercase()
        if (lower in Lexicon.LOANWORDS) return false
        val parts = lower.split('-', '\'', '’').filter { it.isNotEmpty() }
        return !parts.all(isSyllable)
    }
}
