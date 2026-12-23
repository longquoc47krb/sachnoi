package app.sachnoi.text.phonemizer

import java.text.Normalizer

/**
 * Vietnamese text → the IPA phoneme string that Piper `vi_VN` voices were trained on
 * (espeak-ng voice "vi"), without shipping espeak-ng (GPL-3.0). See ADR 0002 / 0003.
 *
 * espeak-ng's Vietnamese output does not depend on context (measured: identical per syllable
 * alone and in sentences), so a syllable table reproduces it exactly. The table
 * (`vi_syllables.tsv`, ~18.6k syllables) is generated on a dev machine by
 * `tools/phonemizer/build_syllable_table.py`.
 *
 * Input must already be normalized (numbers, abbreviations → words). Output follows
 * piper-phonemize: words separated by spaces, clause punctuation `, . ! ? : ;` attached to the
 * preceding word, NFD.
 */
class VietnamesePhonemizer private constructor(
    private val table: Map<String, String>,
) {
    /**
     * Phonemes for [text]; empty when nothing is pronounceable. Spans written `⟦…⟧` are phonemes
     * already (English words said with English sounds, see EnglishIpa): copied as they are.
     */
    fun phonemize(text: String): String {
        val out = mutableListOf<String>()
        var from = 0
        for (m in RAW.findAll(text)) {
            phonemizeInto(text.substring(from, m.range.first), out)
            m.groupValues[1]
                .split(' ')
                .filter { it.isNotBlank() }
                .forEach { out += it }
            from = m.range.last + 1
        }
        phonemizeInto(text.substring(from), out)
        return Normalizer.normalize(out.joinToString(" "), Normalizer.Form.NFD)
    }

    private fun phonemizeInto(
        text: String,
        out: MutableList<String>,
    ) {
        for (part in CLAUSE.split(fixLookalikes(Normalizer.normalize(text, Normalizer.Form.NFC)))) {
            if (part.length == 1 && part[0] in PUNCTUATION) {
                if (out.isNotEmpty()) out[out.lastIndex] = out.last() + part
                continue
            }
            // Like espeak-ng: "Á-đông" is one word (no space between its syllables), and a word
            // glued by a typo ("cuộcNhững") is split where lower case turns upper case.
            val phonemes =
                HYPHENATED
                    .findAll(CAMEL_BOUNDARY.replace(part, " "))
                    .map { group ->
                        group.value
                            .lowercase()
                            .split('-')
                            .flatMap(::syllable)
                            .joinToString("")
                    }.filter { it.isNotEmpty() }
                    .joinToString(" ")
            if (phonemes.isNotEmpty()) out += phonemes
        }
    }

    /** Unicode code points of [phonemize], as sherpa-onnx `GenerationConfig.phonemeCodepoints` wants. */
    fun codepoints(text: String): IntArray = phonemize(text).codePoints().toArray()

    /** True when every word of [text] is a known Vietnamese syllable (no letter-by-letter fallback). */
    fun isFullyKnown(text: String): Boolean =
        WORD
            .findAll(fixLookalikes(Normalizer.normalize(text, Normalizer.Form.NFC)).lowercase())
            .all { lookup(it.value) != null }

    private fun syllable(word: String): List<String> {
        lookup(word)?.let { return listOf(it) }
        // Not Vietnamese (a foreign name, a typo): read it letter by letter, each letter a word of its own
        // (run together the letters were one long unpronounceable sound).
        val spelled =
            word
                .mapNotNull { ch ->
                    LETTER_NAMES[ch]?.let { name -> name.split(' ').mapNotNull(::lookup).joinToString(" ") }
                }.filter { it.isNotEmpty() }
                .joinToString(" ")
        return if (spelled.isEmpty()) emptyList() else listOf(spelled)
    }

    private fun lookup(word: String): String? =
        table[word] ?: table[toOtherToneStyle(word)] ?: byAnalogy(word) ?: withToneMoved(word) ?: withFinalAdded(word)

    /**
     * A rhyme the table never saw ("hừm", "ừm", "hửm": the table has "hừ" but no "ưm"): the open
     * syllable plus the final consonant, which espeak-ng writes after the tone ("hừng" = hˈy2ŋ).
     * Only for finals that do not change the vowel (not -ch, -nh).
     */
    private fun withFinalAdded(word: String): String? {
        val final = FINAL_PHONEMES.keys.firstOrNull { word.length > it.length && word.endsWith(it) } ?: return null
        val open = listed(word.dropLast(final.length)) ?: return null
        return open + FINAL_PHONEMES.getValue(final)
    }

    /**
     * A typo with the tone mark on the wrong vowel ("qúa", "gịa", "thủơ"): the same letters with the
     * mark on another vowel, if that is a syllable. Only tried when the word as written is unknown,
     * so correct words never change.
     */
    private fun withToneMoved(word: String): String? {
        val d = Normalizer.normalize(word, Normalizer.Form.NFD)
        val tones = d.filter { it in TONES }
        if (tones.length != 1) return null
        val bare = d.filterNot { it in TONES }
        for (i in bare.indices) {
            if (Normalizer.normalize(bare[i].toString(), Normalizer.Form.NFC).let { baseLetter(it[0]) } !in VOWEL_BASES) continue
            // Put the mark after the vowel and any of its own marks (horn, circumflex, breve).
            var at = i + 1
            while (at < bare.length && bare[at] in VOWEL_MARKS) at++
            val candidate = Normalizer.normalize(bare.substring(0, at) + tones + bare.substring(at), Normalizer.Form.NFC)
            if (candidate != word) listed(candidate)?.let { return it }
        }
        return null
    }

    private fun listed(word: String): String? = table[word] ?: table[toOtherToneStyle(word)]

    /**
     * A syllable the table lacks (it holds what espeak-ng was asked for, and some real syllables such as
     * "hoạch" or "soóc" were not) said like the close one it does hold:
     *  - a doubled o of loanwords ("soóc", "boong") is said as one o: "sóc", "bong";
     *  - the glide of "oa", "oă", "oe" after an onset ("hoạch", "khoách") is a "w" added to the same
     *    syllable without the o ("hạch", "khách").
     */
    private fun byAnalogy(word: String): String? {
        DOUBLED_O.find(word)?.let { m ->
            listed(word.removeRange(m.range.first, m.range.first + 1))?.let { return it }
        }
        val onset = ONSET.find(word)?.value.orEmpty()
        val rest = word.substring(onset.length)
        if (rest.length > 1 && rest[0] == 'o' && baseLetter(rest[1]) in GLIDE_VOWELS) {
            val phonemes = listed(onset + rest.substring(1)) ?: return null
            val stress = phonemes.indexOf('ˈ')
            if (stress >= 0 && !phonemes.startsWith("w", stress)) {
                return phonemes.substring(0, stress) + "w" + phonemes.substring(stress)
            }
        }
        return null
    }

    private fun baseLetter(ch: Char): Char = Normalizer.normalize(ch.toString(), Normalizer.Form.NFD)[0]

    companion object {
        /** Phonemes given as they are: `⟦məʃˈiːn⟧`. */
        val RAW = Regex("""⟦([^⟧]*)⟧""")

        /** Wraps already-made phonemes so [phonemize] copies them. */
        fun raw(phonemes: String): String = "⟦$phonemes⟧"

        private val CLAUSE = Regex("""(?<=[,.!?:;])|(?=[,.!?:;])""")
        private const val PUNCTUATION = ",.!?:;"
        private val WORD = Regex("""\p{L}+""")
        private val HYPHENATED = Regex("""\p{L}+(?:-\p{L}+)*""")
        private val CAMEL_BOUNDARY = Regex("""(?<=\p{Ll})(?=\p{Lu})""")
        private val DOUBLED_O = Regex("o(?=[oóòỏõọ])")
        private val ONSET = Regex("^(?:ngh|ng|nh|ch|gh|gi|kh|ph|th|tr|[bcdđghklmnprstvx])")
        private val GLIDE_VOWELS = setOf('a', 'ă', 'e')

        /**
         * Some books write capital Đ as the Latin "Ð" (U+00D0), which looks the same: without this
         * "Vũ Ðại" lost its first sound ("Vũ i").
         */
        fun fixLookalikes(text: String): String =
            text
                .replace('Ð', 'Đ')
                .replace('ð', 'đ')
                .replace('Ɖ', 'Đ')
                .replace(INVISIBLE, "")

        /**
         * Invisible characters PDFs and web pages leave inside words (soft hyphen, zero-width space,
         * joiners, word joiner, BOM): they split "Ngư­ời" into "Ngư" + "ời", read as two wrong
         * syllables. They never carry sound, so they are dropped.
         */
        private val INVISIBLE = Regex("[\u00AD\u200B\u200C\u200D\u2060\uFEFF]")

        /** Letter names used when a word is not a Vietnamese syllable. */
        private val LETTER_NAMES: Map<Char, String> =
            mapOf(
                'a' to "a",
                'b' to "bê",
                'c' to "xê",
                'd' to "đê",
                'đ' to "đê",
                'e' to "e",
                'f' to "ép",
                'g' to "giê",
                'h' to "hát",
                'i' to "i",
                'j' to "giây",
                'k' to "ca",
                'l' to "e lờ",
                'm' to "em mờ",
                'n' to "en nờ",
                'o' to "ô",
                'p' to "pê",
                'q' to "quy",
                'r' to "e rờ",
                's' to "ét",
                't' to "tê",
                'u' to "u",
                'v' to "vê",
                'w' to "vê kép",
                'x' to "ích",
                'y' to "i",
                'z' to "dét",
            )

        /** Loads the bundled table (once per process; ~18.6k entries, ~300 KB). */
        val instance: VietnamesePhonemizer by lazy { load() }

        /** Absolute path: R8 moves classes to other packages, so a path relative to the class breaks. */
        private const val SYLLABLES = "/app/sachnoi/text/phonemizer/vi_syllables.tsv"

        private fun load(): VietnamesePhonemizer {
            val stream =
                checkNotNull(VietnamesePhonemizer::class.java.getResourceAsStream(SYLLABLES)) {
                    "vi_syllables.tsv missing from resources"
                }
            val map = HashMap<String, String>(TABLE_CAPACITY)
            stream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    if (line.isEmpty() || line.startsWith('#')) continue
                    val tab = line.indexOf('\t')
                    if (tab > 0) map[line.substring(0, tab)] = line.substring(tab + 1)
                }
            }
            return VietnamesePhonemizer(map)
        }

        private const val TABLE_CAPACITY = 32_768

        /** "hoà" ↔ "hòa", "thuỷ" ↔ "thủy": the other common tone-mark placement. */
        private fun toOtherToneStyle(word: String): String {
            val d = Normalizer.normalize(word, Normalizer.Form.NFD)
            val tone = d.firstOrNull { it in TONES } ?: return word
            val bare = Normalizer.normalize(d.filterNot { it in TONES }, Normalizer.Form.NFC)
            val ending = listOf("oa", "oe", "uy").firstOrNull { bare.endsWith(it) } ?: return word
            if (ending == "uy" && bare.endsWith("quy")) return word
            val toneOnFirst = Normalizer.normalize(word, Normalizer.Form.NFD).indexOf(tone) < d.length - 2
            val target = if (toneOnFirst) bare.length - 1 else bare.length - 2
            val chars = bare.map { it.toString() }.toMutableList()
            chars[target] += tone
            return Normalizer.normalize(chars.joinToString(""), Normalizer.Form.NFC)
        }

        private val TONES = setOf('̀', '́', '̃', '̉', '̣')
        private val VOWEL_BASES = setOf('a', 'e', 'i', 'o', 'u', 'y')

        /** espeak-ng (vi) final consonants, longest spelling first. */
        private val FINAL_PHONEMES = linkedMapOf("ng" to "ŋ", "m" to "m", "n" to "n", "p" to "p", "t" to "t̪", "c" to "c")

        /** Combining marks that are part of a vowel letter (ă â ê ô ơ ư), not tones. */
        private val VOWEL_MARKS = setOf('\u0306', '\u0302', '\u031B')
    }
}
