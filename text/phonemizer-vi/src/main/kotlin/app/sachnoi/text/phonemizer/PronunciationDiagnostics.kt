package app.sachnoi.text.phonemizer

import java.text.Normalizer

/**
 * Developer tool: shows how a text becomes Piper phonemes, word by word — code points, onset,
 * rhyme, tone, phonemes, and whether the word is a known syllable or spelled letter by letter.
 * For debugging pronunciation complaints; not used when reading.
 */
object PronunciationDiagnostics {
    data class Word(
        val text: String,
        val codePoints: String,
        val onset: String,
        val rhyme: String,
        val tone: String,
        val phonemes: String,
        val known: Boolean,
    )

    fun analyze(
        text: String,
        phonemizer: VietnamesePhonemizer = VietnamesePhonemizer.instance,
    ): List<Word> =
        WORD.findAll(text).map { m ->
            val w = m.value
            val clean = Normalizer.normalize(VietnamesePhonemizer.fixLookalikes(w), Normalizer.Form.NFC).lowercase()
            val (onset, rhyme, tone) = parts(clean)
            Word(
                text = w,
                codePoints = w.codePoints().toArray().joinToString(" ") { "U+%04X".format(it) },
                onset = onset,
                rhyme = rhyme,
                tone = tone,
                phonemes = phonemizer.phonemize(w),
                known = phonemizer.isFullyKnown(w),
            )
        }.toList()

    /** A table to print: one line per word. */
    fun report(text: String): String =
        buildString {
            appendLine("input: $text")
            appendLine("NFC: ${Normalizer.isNormalized(text, Normalizer.Form.NFC)}; phonemes: ${VietnamesePhonemizer.instance.phonemize(text)}")
            for (w in analyze(text)) {
                appendLine(
                    "%-10s onset=%-4s rhyme=%-6s tone=%-6s %-14s %s  [%s]".format(
                        w.text,
                        w.onset,
                        w.rhyme,
                        w.tone,
                        w.phonemes,
                        if (w.known) "known" else "SPELLED",
                        w.codePoints,
                    ),
                )
            }
        }

    private fun parts(word: String): Triple<String, String, String> {
        val d = Normalizer.normalize(word, Normalizer.Form.NFD)
        val tone = TONE_NAMES.entries.firstOrNull { it.key in d }?.value ?: "ngang"
        val bare = Normalizer.normalize(d.filterNot { it in TONE_NAMES.keys }, Normalizer.Form.NFC)
        var onset = ONSETS.firstOrNull { bare.startsWith(it) && bare.length > it.length && bare[it.length] in VOWELS }.orEmpty()
        if (onset == "gi" && bare.getOrNull(2)?.let { it !in VOWELS } == true) onset = "g"
        return Triple(onset.ifEmpty { "∅" }, bare.substring(onset.length), tone)
    }

    private val WORD = Regex("""[\p{L}\p{M}\u00AD\u200B-\u200D\u2060]+""")
    private val VOWELS = "aăâeêioôơuưy".toSet()
    private val ONSETS =
        listOf("ngh", "ng", "nh", "ch", "gh", "gi", "kh", "ph", "qu", "th", "tr", "b", "c", "d", "đ", "g", "h", "k", "l", "m", "n", "p", "r", "s", "t", "v", "x")
    private val TONE_NAMES = mapOf('\u0300' to "huyền", '\u0301' to "sắc", '\u0309' to "hỏi", '\u0303' to "ngã", '\u0323' to "nặng")
}
