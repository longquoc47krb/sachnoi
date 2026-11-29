package app.sachnoi.feature.player

import app.sachnoi.core.model.ForeignTerm
import app.sachnoi.text.normalizer.MixedLanguage
import app.sachnoi.text.normalizer.SentenceSplitter
import app.sachnoi.text.phonemizer.VietnamesePhonemizer

/**
 * Finds the foreign words of a book for its dictionary (Từ điển của sách): English/Latin words and
 * phrases (names, terms, quotes; the same runs the player treats as English) and all-capital
 * acronyms, with how often they occur and a sentence they occur in.
 */
object ForeignWords {
    /** All-capital abbreviations, Vietnamese ones included ("HLV", "CLB", "HĐND", "NSƯT", "NASA"). */
    private val ACRONYM = Regex("""(?<![\p{L}\d])\p{Lu}{2,8}(?![\p{L}\d])""")
    private val SPACES = Regex("""\s+""")
    private val EDGE_PUNCTUATION = charArrayOf(',', '.', ';', ':', '!', '?', '"', '“', '”', '(', ')')
    private const val MAX_PHRASE_WORDS = 4
    private const val MAX_EXAMPLE = 160
    private const val MAX_TERMS = 400

    fun scan(
        chapters: Sequence<String>,
        isSyllable: (String) -> Boolean = { VietnamesePhonemizer.instance.isFullyKnown(it) },
    ): List<ForeignTerm> {
        val count = HashMap<String, Int>()
        val shown = HashMap<String, String>()
        val example = HashMap<String, String>()
        val splitter = SentenceSplitter()
        for (chapter in chapters) {
            for (sentence in splitter.split(chapter)) {
                val text = sentence.text
                val found = mutableListOf<String>()
                MixedLanguage
                    .split(text, isSyllable)
                    .filter { it.english }
                    .map {
                        it.text
                            .trim()
                            .trim(*EDGE_PUNCTUATION)
                            .replace(SPACES, " ")
                    }.filter { it.any(Char::isLetter) && it.split(' ').size <= MAX_PHRASE_WORDS }
                    .forEach { found += it }
                ACRONYM.findAll(text).forEach { found += it.value }
                for (term in found) {
                    val key = term.lowercase()
                    count[key] = (count[key] ?: 0) + 1
                    shown.putIfAbsent(key, term)
                    example.putIfAbsent(key, text.take(MAX_EXAMPLE))
                }
            }
        }
        return count.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(MAX_TERMS)
            .map { (key, n) -> ForeignTerm(shown.getValue(key), n, example.getValue(key)) }
    }

    /**
     * How the app says [term] when nothing is set: Vietnamese syllables ("mơ sin"); for an
     * abbreviation its meaning when the app knows it ("HLV" → "huấn luyện viên"), else its letters.
     */
    fun autoReading(term: String): String =
        if (ACRONYM.matches(term)) {
            app.sachnoi.text.normalizer.VietnameseNormalizer
                .normalize(term)
        } else {
            EnglishVoice.vietnamizer.text(term)
        }
}
