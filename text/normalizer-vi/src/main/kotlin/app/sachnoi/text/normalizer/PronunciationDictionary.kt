package app.sachnoi.text.normalizer

import java.text.Normalizer

/**
 * The user's own pronunciations: each written term is replaced by how it should be said before
 * the normalizer runs (so "COVID" → "cô vít", "Nguyễn Ái Quốc" → anything the user wants).
 *
 * Matching is whole-word (a term never matches inside a longer word), ignores case, and the
 * longest term wins when terms overlap. Only the text sent to the engine changes.
 */
class PronunciationDictionary(
    entries: Map<String, String>,
) {
    private val spokenByKey: Map<String, String>
    private val pattern: Regex?

    init {
        val clean =
            entries
                .mapKeys { key(it.key) }
                .filter { (term, spoken) -> term.isNotEmpty() && spoken.isNotBlank() }
        spokenByKey = clean.mapValues { it.value.trim() }
        pattern =
            if (clean.isEmpty()) {
                null
            } else {
                val alternation =
                    clean.keys
                        .sortedByDescending { it.length }
                        .joinToString("|") { Regex.escape(it) }
                Regex("""(?<![\p{L}\p{N}])(?:$alternation)(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
            }
    }

    val size: Int get() = spokenByKey.size

    fun apply(text: String): String {
        val regex = pattern ?: return text
        val nfc = Normalizer.normalize(text, Normalizer.Form.NFC)
        return regex.replace(nfc) { m -> spokenByKey[key(m.value)] ?: m.value }
    }

    companion object {
        val EMPTY = PronunciationDictionary(emptyMap())

        /** Lookup key: NFC, trimmed, single spaces, lower case. */
        fun key(term: String): String =
            Normalizer
                .normalize(term, Normalizer.Form.NFC)
                .trim()
                .replace(Regex("""\s+"""), " ")
                .lowercase()
    }
}
