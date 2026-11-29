package app.sachnoi.text.normalizer

import java.text.Normalizer

/** Pause after a sentence, by how it ends (the engine adds little silence of its own). */
object PauseRules {
    const val HEADING_MS = 700
    private const val ELLIPSIS_MS = 500
    private const val QUESTION_MS = 380
    private const val STOP_MS = 320
    private const val CLAUSE_MS = 220
    private const val COMMA_MS = 140
    private const val MAX_HEADING_CHARS = 60

    /** Milliseconds of silence after [sentence] at normal speed. */
    fun gapAfterMs(sentence: String): Int {
        val s = sentence.trimEnd().trimEnd('"', '”', '’', '»', ')', ']')
        return when {
            s.endsWith("…") || s.endsWith("...") -> ELLIPSIS_MS
            s.endsWith('?') || s.endsWith('!') -> QUESTION_MS
            s.endsWith('.') -> STOP_MS
            s.endsWith(';') || s.endsWith(':') -> CLAUSE_MS
            s.endsWith(',') || s.endsWith('—') || s.endsWith('–') -> COMMA_MS
            // No final punctuation and short: a title or heading ("Chương I", "Phần hai").
            s.length <= MAX_HEADING_CHARS -> HEADING_MS
            else -> STOP_MS
        }
    }
}

/**
 * Vietnamese tone-mark placement: "old" style puts the tone on the first vowel of an open
 * oa/oe/uy ("hòa", "khỏe", "thủy"); "new" style on the second ("hoà", "khoẻ", "thuỷ").
 * With a final consonant both styles agree ("hoàn", "thuyền"), and after "q" the u is part of
 * the onset ("quý" in both).
 */
object ToneStyle {
    private val TONES = setOf('̀', '́', '̃', '̉', '̣')
    private val WORD = Regex("""\p{L}+""")

    fun toOld(text: String): String = convert(text, toOld = true)

    fun toNew(text: String): String = convert(text, toOld = false)

    private fun convert(
        text: String,
        toOld: Boolean,
    ): String =
        WORD.replace(Normalizer.normalize(text, Normalizer.Form.NFC)) { m ->
            convertWord(m.value, toOld) ?: m.value
        }

    private fun convertWord(
        word: String,
        toOld: Boolean,
    ): String? {
        val d = Normalizer.normalize(word, Normalizer.Form.NFD)
        // Letters (with their non-tone marks) and the tone mark, if any.
        val base = StringBuilder()
        var tone: Char? = null
        var toneAfterLetter = -1
        var letters = 0
        for (c in d) {
            if (c in TONES) {
                tone = c
                toneAfterLetter = letters - 1
            } else {
                if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) letters++
                base.append(c)
            }
        }
        if (tone == null) return null
        val plain = Normalizer.normalize(base.toString(), Normalizer.Form.NFC)
        val lower = plain.lowercase()
        val ending = listOf("oa", "oe", "uy").firstOrNull { lower.endsWith(it) } ?: return null
        if (ending == "uy" && lower.endsWith("quy")) return null
        val first = plain.length - 2 // index of o/u in the NFC base (both vowels are single chars)
        val target = if (toOld) first else first + 1
        if (toneAfterLetter == target) return null
        val chars = plain.toCharArray().map { it.toString() }.toMutableList()
        chars[target] = chars[target] + tone
        return Normalizer.normalize(chars.joinToString(""), Normalizer.Form.NFC)
    }
}
