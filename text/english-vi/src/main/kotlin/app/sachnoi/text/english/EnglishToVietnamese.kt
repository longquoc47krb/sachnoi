package app.sachnoi.text.english

import java.text.Normalizer
import java.util.zip.GZIPInputStream

/**
 * Says English words the way a Vietnamese narrator does, with Vietnamese syllables, so a
 * Vietnamese-only voice (Piper vi_VN) can read them without switching voice:
 * "machine learning" → "mơ sin lơ ninh", "internet" → "in tơ nét".
 *
 * 1. Pronunciation from CMUdict (ARPAbet), or from spelling rules for words it lacks.
 * 2. Syllables: one per vowel; a consonant between vowels starts the next syllable, the first of
 *    several closes the previous one; extra onset consonants become their own "Cơ" syllable
 *    ("street" → "xơ tơ rít"), as Vietnamese has no consonant clusters.
 * 3. Each syllable is spelled in Vietnamese; final consonants Vietnamese lacks become the nearest
 *    one it has (s, d → t; l → n; r dropped); syllables ending in p, t, c, ch take the sắc tone.
 * 4. Every syllable is checked with [isSyllable] (the phonemizer's table), falling back to a
 *    simpler form when needed, so the voice never meets an unknown syllable.
 */
class EnglishToVietnamese(
    private val isSyllable: (String) -> Boolean,
    private val pronunciations: () -> Pronunciations = { Pronunciations.cmudict },
) {
    /** Replaces every English word in [text]; spaces and punctuation are kept. */
    fun text(text: String): String = WORD.replace(text) { word(it.value) }

    fun word(word: String): String {
        val lower = word.lowercase().replace('’', '\'')
        val phones = pronunciations().lookup(lower) ?: Spelling.phones(lower)
        if (phones.isEmpty()) return word
        return syllabify(phones).flatMap(::render).joinToString(" ")
    }

    private data class Syllable(
        val onset: List<String>,
        val vowel: String,
        val coda: List<String>,
    )

    private fun syllabify(phones: List<String>): List<Syllable> {
        val vowels = phones.indices.filter { phones[it] in VOWELS }
        // No vowel at all ("hmm", "pst"): each consonant gets a neutral vowel.
        if (vowels.isEmpty()) return phones.map { Syllable(listOf(it), "AH", emptyList()) }
        val out = ArrayList<Syllable>()
        var onset = phones.subList(0, vowels[0])
        for ((k, v) in vowels.withIndex()) {
            val next = vowels.getOrNull(k + 1)
            val between = phones.subList(v + 1, next ?: phones.size)
            val (coda, nextOnset) =
                when {
                    next == null -> between to emptyList()
                    between.isEmpty() -> emptyList<String>() to emptyList()
                    between.size == 1 && between[0] == "NG" -> between to emptyList()
                    between.size == 1 -> emptyList<String>() to between
                    else -> between.take(1) to between.drop(1)
                }
            out += Syllable(onset, phones[v], coda)
            onset = nextOnset
        }
        return out
    }

    private fun render(s: Syllable): List<String> {
        val out = ArrayList<String>()
        val vowel = vowelOf(s.vowel, hasCoda = s.coda.isNotEmpty())
        val last = s.onset.lastOrNull()
        val beforeLast = s.onset.getOrNull(s.onset.size - 2)
        // The consonant the syllable starts with, and how a w/y glide colours the vowel:
        // "queen" K W IY → "qu" + i; "computer" P Y UW → p + "iu"; "wonder" W AH → "uâ".
        val (onsetPhone, v, consumed) =
            when {
                last == "W" && beforeLast == "K" -> Triple("QU", vowel, 2)
                last == "W" -> Triple(null, withW(vowel), 1)
                last == "Y" && beforeLast != null ->
                    Triple(
                        beforeLast,
                        if (vowel.startsWith("u")) "i$vowel" else vowel,
                        2,
                    )
                else -> Triple(last, vowel, if (last == null) 0 else 1)
            }
        // Vietnamese has no clusters: every other onset consonant is said on its own ("street" → "xơ tơ rít").
        for (c in s.onset.dropLast(consumed)) if (c != "W" && c != "Y") out += spell(onsetOf(c, "ơ"), "ơ", "")
        val coda =
            s.coda
                .firstOrNull()
                ?.let { codaOf(it, v) }
                .orEmpty()
        val onset = onsetPhone?.let { if (it == "QU") "qu" else onsetOf(it, v) }.orEmpty()
        out += spell(onset, v, coda)
        return out
    }

    /** First valid syllable among the full form and simpler fallbacks. */
    private fun spell(
        onset: String,
        vowel: String,
        coda: String,
    ): String {
        val vowels = listOfNotNull(vowel, ALT_VOWEL[vowel]).distinct()
        val codas = listOf(coda, "").distinct()
        for (c in codas) {
            for (v in vowels) {
                val o = fixOnset(onset, v)
                toned(o + v + c, checked = c in CHECKED)?.let { return it }
            }
        }
        return toned(fixOnset(onset, "ơ") + "ơ", checked = false) ?: "ơ"
    }

    /** The syllable with sắc on whichever vowel letter makes it valid (checked), or flat. */
    private fun toned(
        plain: String,
        checked: Boolean,
    ): String? {
        if (!checked) return plain.takeIf(isSyllable)
        for (i in plain.indices.reversed()) {
            if (plain[i] !in TONE_CARRIERS) continue
            val marked =
                Normalizer.normalize(
                    plain.substring(0, i + 1) + ACUTE + plain.substring(i + 1),
                    Normalizer.Form.NFC,
                )
            if (isSyllable(marked)) return marked
        }
        return null
    }

    private fun vowelOf(
        v: String,
        hasCoda: Boolean,
    ): String =
        when (v) {
            "AA" -> "a"
            "AE", "EH" -> "e"
            "AH", "ER" -> "ơ"
            "AO" -> "o"
            "AW" -> "ao"
            "AY" -> "ai"
            "EY" -> if (hasCoda) "ê" else "ây"
            "IH", "IY" -> "i"
            "OW" -> "ô"
            "OY" -> "oi"
            else -> "u" // UH, UW
        }

    /** w + vowel: "oa", "oe", "uy", "uâ"… (Vietnamese spells the glide in the vowel). */
    private fun withW(v: String): String =
        when {
            v.startsWith("a") -> "o$v"
            v.startsWith("e") -> "o$v"
            v.startsWith("i") -> "uy" + v.drop(1)
            v.startsWith("ơ") || v.startsWith("â") -> "uâ" + v.drop(1)
            v.startsWith("ê") -> "uê" + v.drop(1)
            else -> v
        }

    private fun onsetOf(
        c: String,
        vowel: String,
    ): String {
        val front = vowel.firstOrNull() in setOf('i', 'e', 'ê', 'y')
        return when (c) {
            "B" -> "b"
            "CH" -> "ch"
            "D", "DH" -> "đ"
            "F" -> "ph"
            "G" -> if (front) "gh" else "g"
            "HH" -> "h"
            "JH", "ZH" -> if (vowel.startsWith("i")) "g" else "gi"
            "K" -> if (front) "k" else "c"
            "L" -> "l"
            "M" -> "m"
            "N" -> "n"
            "NG" -> if (front) "ngh" else "ng"
            "P" -> "p"
            "R" -> "r"
            "S" -> "x"
            "SH" -> "s"
            "T" -> "t"
            "TH" -> "th"
            "V" -> "v"
            "Y", "Z" -> "d"
            else -> ""
        }
    }

    /** Re-spells onsets whose Vietnamese letter depends on the vowel (c/k, g/gh, ng/ngh). */
    private fun fixOnset(
        onset: String,
        vowel: String,
    ): String {
        val front = vowel.firstOrNull() in setOf('i', 'e', 'ê', 'y')
        return when (onset) {
            "c", "k" -> if (front) "k" else "c"
            "g", "gh" -> if (front) "gh" else "g"
            "ng", "ngh" -> if (front) "ngh" else "ng"
            "q" -> if (vowel.startsWith("u")) "q" else "c"
            else -> onset
        }
    }

    private fun codaOf(
        c: String,
        vowel: String,
    ): String {
        val last = vowel.lastOrNull()
        if (vowel.length > 1 && last in setOf('o', 'i', 'y', 'u') && vowel !in setOf("uy", "oe", "oa", "uâ", "uê")) {
            return "" // ao, ai, oi, ây… cannot take a final consonant
        }
        val frontish = last == 'i' || last == 'ê' || last == 'y'
        return when (c) {
            "P", "B", "F", "V" -> "p"
            "T", "D", "S", "Z", "TH", "DH", "SH", "CH", "JH", "ZH" -> "t"
            "K", "G" -> if (frontish) "ch" else "c"
            "M" -> "m"
            "N", "L" -> "n"
            "NG" -> if (frontish) "nh" else "ng"
            else -> "" // R, HH, W, Y
        }
    }

    companion object {
        private val WORD = Regex("""[A-Za-z]+(?:['’][A-Za-z]+)?""")
        val VOWELS = setOf("AA", "AE", "AH", "AO", "AW", "AY", "EH", "ER", "EY", "IH", "IY", "OW", "OY", "UH", "UW")
        private val CHECKED = setOf("p", "t", "c", "ch")
        private const val ACUTE = '́'
        private val TONE_CARRIERS = "aăâeêioôơuưy".toSet()
        private val ALT_VOWEL = mapOf("ơ" to "â", "a" to "ă", "o" to "ô", "e" to "a", "ê" to "e", "u" to "ô")
    }
}

/** English spelling → ARPAbet, for words CMUdict does not have (names, new words). */
internal object Spelling {
    private val DIGRAPH_VOWELS =
        listOf(
            "ee" to "IY",
            "ea" to "IY",
            "ie" to "IY",
            "oo" to "UW",
            "ou" to "AW",
            "ow" to "OW",
            "ai" to "EY",
            "ay" to "EY",
            "ei" to "EY",
            "ey" to "EY",
            "oa" to "OW",
            "oi" to "OY",
            "oy" to "OY",
            "au" to "AO",
            "aw" to "AO",
            "er" to "ER",
            "ir" to "ER",
            "ur" to "ER",
            "ue" to "UW",
            "ew" to "UW",
        )
    private val DIGRAPH_CONSONANTS =
        listOf(
            "ch" to listOf("CH"),
            "sh" to listOf("SH"),
            "th" to listOf("TH"),
            "ph" to listOf("F"),
            "ck" to listOf("K"),
            "ng" to listOf("NG"),
            "gh" to listOf("G"),
            "qu" to listOf("K", "W"),
            "wh" to listOf("W"),
        )
    private val SINGLE =
        mapOf(
            'a' to "AE",
            'e' to "EH",
            'i' to "IH",
            'o' to "AA",
            'u' to "AH",
            'b' to "B",
            'd' to "D",
            'f' to "F",
            'g' to "G",
            'h' to "HH",
            'j' to "JH",
            'k' to "K",
            'l' to "L",
            'm' to "M",
            'n' to "N",
            'p' to "P",
            'q' to "K",
            'r' to "R",
            's' to "S",
            't' to "T",
            'v' to "V",
            'w' to "W",
            'z' to "Z",
        )

    fun phones(word: String): List<String> {
        var w = word.filter { it in 'a'..'z' }
        // Silent final e ("Mike", "Steve").
        if (w.length > 3 && w.endsWith("e") && w[w.length - 2] !in "aeiouy") w = w.dropLast(1)
        val out = ArrayList<String>()
        var i = 0
        while (i < w.length) {
            val two = w.substring(i, minOf(i + 2, w.length))
            DIGRAPH_VOWELS.firstOrNull { it.first == two }?.let {
                out += it.second
                i += 2
                continue
            }
            DIGRAPH_CONSONANTS.firstOrNull { it.first == two }?.let {
                out += it.second
                i += 2
                continue
            }
            val c = w[i]
            when {
                c == 'c' -> out += if (w.getOrNull(i + 1) in setOf('e', 'i', 'y')) "S" else "K"
                c == 'x' -> out += listOf("K", "S")
                c == 'y' -> out += if (i == 0) "Y" else "IY"
                else -> SINGLE[c]?.let { out += it }
            }
            i++
        }
        return out
    }
}

/**
 * CMUdict, kept as one string of sorted "word\tPHONES" lines and searched in place (binary
 * search on line starts): a few MB instead of a map of 125 000 entries.
 */
class Pronunciations private constructor(
    private val data: String,
) {
    private val starts: IntArray =
        run {
            val list = ArrayList<Int>(130_000)
            var i = 0
            while (i < data.length) {
                list += i
                val nl = data.indexOf('\n', i)
                i = if (nl < 0) data.length else nl + 1
            }
            list.toIntArray()
        }

    /** Phones without stress ("M AH SH IY N"): what the Vietnamese respelling uses. */
    fun lookup(word: String): List<String>? = lookupStressed(word)?.map { it.trimEnd('0', '1', '2') }

    /** Phones with CMUdict stress digits ("M AH0 SH IY1 N"). */
    fun lookupStressed(word: String): List<String>? {
        var lo = 0
        var hi = starts.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val s = starts[mid]
            val tab = data.indexOf('\t', s)
            val cmp = compare(word, s, tab)
            when {
                cmp == 0 -> {
                    val end = data.indexOf('\n', tab).let { if (it < 0) data.length else it }
                    return data.substring(tab + 1, end).split(' ')
                }
                cmp < 0 -> hi = mid - 1
                else -> lo = mid + 1
            }
        }
        return null
    }

    /** [word] compared with data[from, to), like String.compareTo. */
    private fun compare(
        word: String,
        from: Int,
        to: Int,
    ): Int {
        val n = minOf(word.length, to - from)
        for (k in 0 until n) {
            val d = word[k] - data[from + k]
            if (d != 0) return d
        }
        return word.length - (to - from)
    }

    companion object {
        val cmudict: Pronunciations by lazy {
            val stream =
                checkNotNull(
                    Pronunciations::class.java.getResourceAsStream("/app/sachnoi/text/english/cmudict.txt.gz"),
                ) { "cmudict.txt.gz missing" }
            Pronunciations(GZIPInputStream(stream).bufferedReader(Charsets.UTF_8).use { it.readText() })
        }
    }
}
