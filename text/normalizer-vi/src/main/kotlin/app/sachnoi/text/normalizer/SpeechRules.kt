package app.sachnoi.text.normalizer

import java.text.Normalizer

/** What ends a piece of text, which decides the pause after it (see [PauseRules]). */
enum class PauseKind {
    COMMA,
    SEMICOLON,
    COLON,
    PERIOD,
    ELLIPSIS,
    QUESTION,
    EXCLAMATION,

    /** No final punctuation and short: a title or heading ("Chương I", "Phần hai"). */
    HEADING,
}

/** Pause after a sentence, by how it ends (the engine adds little silence of its own). */
object PauseRules {
    const val HEADING_MS = 700
    private const val MAX_HEADING_CHARS = 60

    /** Default pause after each kind, in milliseconds at normal speed. */
    val DEFAULT_MS: Map<PauseKind, Int> =
        mapOf(
            PauseKind.COMMA to 140,
            PauseKind.SEMICOLON to 220,
            PauseKind.COLON to 220,
            PauseKind.PERIOD to 320,
            PauseKind.ELLIPSIS to 500,
            PauseKind.QUESTION to 380,
            PauseKind.EXCLAMATION to 380,
            PauseKind.HEADING to HEADING_MS,
        )

    /** How [text] ends: its last punctuation mark, closing quotes and brackets ignored. */
    fun kindOf(text: String): PauseKind {
        val s = text.trimEnd().trimEnd('"', '”', '’', '»', ')', ']')
        return when {
            s.endsWith("…") || s.endsWith("...") -> PauseKind.ELLIPSIS
            s.endsWith('?') -> PauseKind.QUESTION
            s.endsWith('!') -> PauseKind.EXCLAMATION
            s.endsWith('.') -> PauseKind.PERIOD
            s.endsWith(';') -> PauseKind.SEMICOLON
            s.endsWith(':') -> PauseKind.COLON
            s.endsWith(',') || s.endsWith('—') || s.endsWith('–') -> PauseKind.COMMA
            s.length <= MAX_HEADING_CHARS -> PauseKind.HEADING
            else -> PauseKind.PERIOD
        }
    }

    /** Milliseconds of silence after [sentence] at normal speed, with the default pauses. */
    fun gapAfterMs(sentence: String): Int = DEFAULT_MS.getValue(kindOf(sentence))
}

/**
 * Splits a sentence at its inner punctuation (`, ; : …` and a spaced dash) so the app can put its
 * own pause there instead of the engine's. A mark only splits when a space follows it ("3,5" and
 * "10:30" stay whole), and a piece of fewer than [MIN_WORDS] words is kept with the next one so
 * short fragments ("Ừ,") do not sound clipped.
 */
object Clauses {
    data class Clause(
        val text: String,
        /** How the clause ends; null for the last one (the sentence's own pause follows it). */
        val pause: PauseKind?,
    )

    private const val MIN_WORDS = 2
    private val BREAK = Regex("""(?:\.\.\.|[,;:…]|\s[—–])["”’»)\]]*(?=\s)""")
    private val WORD = Regex("""[\p{L}\p{N}]+""")

    fun split(sentence: String): List<Clause> {
        val text = sentence.trim()
        val cuts = BREAK.findAll(text).map { it.range.last + 1 }.toList()
        if (cuts.isEmpty()) return listOf(Clause(text, null))
        val out = mutableListOf<Clause>()
        var start = 0
        for (cut in cuts) {
            val piece = text.substring(start, cut).trim()
            if (WORD.findAll(piece).count() < MIN_WORDS) continue
            if (WORD.findAll(text.substring(cut)).count() < MIN_WORDS) break
            out += Clause(piece, PauseRules.kindOf(piece))
            start = cut
        }
        val rest = text.substring(start).trim()
        if (rest.isNotEmpty()) out += Clause(rest, null)
        return out.ifEmpty { listOf(Clause(text, null)) }
    }
}

/**
 * Headings the listener has already heard: a heading-like sentence (see [PauseKind.HEADING]) that
 * repeats an earlier heading of the chapter (a running header on every PDF page, "CHƯƠNG 1" then
 * "Chương 1"), or the book's title outside the first chapter. The text stays on screen; only the
 * reading skips it. Comparison ignores case, accents' composition, spacing and punctuation.
 */
object RepeatedHeadings {
    fun skipped(
        sentences: List<String>,
        bookTitle: String?,
        firstChapter: Boolean,
    ): Set<Int> {
        val book = bookTitle?.let(::key).orEmpty()
        val seen = HashSet<String>()
        val out = HashSet<Int>()
        sentences.forEachIndexed { i, s ->
            if (PauseRules.kindOf(s) != PauseKind.HEADING) return@forEachIndexed
            val k = key(s)
            if (k.isEmpty()) return@forEachIndexed
            if (!seen.add(k) || (k == book && !firstChapter)) out += i
        }
        return out
    }

    private fun key(s: String): String =
        java.text.Normalizer
            .normalize(s, java.text.Normalizer.Form.NFC)
            .lowercase()
            .filter { it.isLetterOrDigit() }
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
