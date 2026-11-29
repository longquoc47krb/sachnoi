package app.sachnoi.text.normalizer

/**
 * Tells Vietnamese from English sentence by sentence, so English passages can be read by an
 * English voice. Vietnamese is unmistakable by its letters (ă â đ ê ô ơ ư and the tone-marked
 * vowels of U+1EA0–U+1EF9); English by its frequent short words. Anything else (French, Latin,
 * names, numbers) is [Language.UNKNOWN] and keeps the voice of the sentence before it.
 */
object LanguageGuesser {
    enum class Language { VIETNAMESE, ENGLISH, UNKNOWN }

    private val WORD = Regex("""\p{L}+(?:['’]\p{L}+)?""")

    private val ENGLISH_WORDS =
        setOf(
            "the",
            "and",
            "of",
            "to",
            "in",
            "is",
            "that",
            "it",
            "was",
            "for",
            "with",
            "as",
            "his",
            "he",
            "on",
            "be",
            "at",
            "by",
            "you",
            "not",
            "this",
            "are",
            "but",
            "had",
            "have",
            "from",
            "or",
            "she",
            "her",
            "they",
            "which",
            "we",
            "an",
            "were",
            "all",
            "been",
            "one",
            "their",
            "there",
            "would",
            "what",
            "so",
            "if",
            "will",
            "my",
            "no",
            "when",
            "who",
            "him",
            "them",
            "said",
            "do",
            "did",
            "can",
            "could",
            "into",
            "your",
            "has",
            "about",
            "out",
            "up",
            "then",
            "than",
            "its",
            "it's",
            "i",
            "me",
            "our",
            "us",
            "these",
            "those",
            "some",
            "any",
            "very",
            "just",
            "how",
            "why",
            "where",
        )

    /** Letters only Vietnamese uses (French shares à é è ê ô; these it does not). */
    private fun isVietnameseLetter(c: Char): Boolean {
        val l = c.lowercaseChar()
        return l == 'ă' ||
            l == 'đ' ||
            l == 'ơ' ||
            l == 'ư' ||
            l in 'Ạ'..'ỹ' ||
            l == 'ã' ||
            l == 'õ' ||
            l == 'ĩ' ||
            l == 'ũ' ||
            l == 'ỳ' ||
            l == 'ý'
    }

    fun guess(text: String): Language {
        val words = WORD.findAll(text).map { it.value }.toList()
        if (words.isEmpty()) return Language.UNKNOWN
        val vietnamese = words.count { w -> w.any(::isVietnameseLetter) }
        // Two or more words with Vietnamese letters (or most of a short sentence): Vietnamese.
        if (vietnamese >= 2 || vietnamese * 3 >= words.size) return Language.VIETNAMESE
        if (words.size < MIN_ENGLISH_WORDS) return Language.UNKNOWN
        val english = words.count { it.lowercase() in ENGLISH_WORDS }
        val ascii = words.count { w -> w.all { it in 'a'..'z' || it in 'A'..'Z' || it == '\'' || it == '’' } }
        return if (english * 5 >= words.size && ascii * 10 >= words.size * 9) Language.ENGLISH else Language.UNKNOWN
    }

    /**
     * Language of every sentence of a chapter: unknown ones (short lines, names, numbers) take the
     * language of the sentence before them, starting from Vietnamese.
     */
    fun assign(sentences: List<String>): List<Language> {
        var current = Language.VIETNAMESE
        return sentences.map { s ->
            val g = guess(s)
            if (g != Language.UNKNOWN) current = g
            current
        }
    }

    private const val MIN_ENGLISH_WORDS = 3
}
