package app.sachnoi.text.normalizer

import java.text.Normalizer

/**
 * Turns written Vietnamese into what a TTS voice should say: numbers, dates, times, units,
 * currency, abbreviations, loanwords and acronyms become words. Small offline models do not
 * do this themselves (OFFLINE_TTS.md §4).
 *
 * Only the text sent to the engine is normalized; the text on screen stays as written.
 * Rules run in a fixed order (abbreviations before numbers, dates before fractions, …).
 */
object VietnameseNormalizer {
    private const val NUM = """\d{1,3}(?:\.\d{3})+(?:,\d+)?|\d+,\d+|\d+\.\d+|\d+"""
    private const val L = """\p{L}"""

    private fun alternation(keys: Collection<String>) =
        keys
            .sortedByDescending {
                it.length
            }.joinToString("|") { Regex.escape(it) }

    private val ABBREVIATION = Regex("""(?<![$L\p{N}])(?:${alternation(Lexicon.ABBREVIATIONS.keys)})(?![$L\p{N}])""")
    private val NUMBERED_PREFIX = Regex("""(?<!$L)(${alternation(Lexicon.NUMBERED_PREFIXES.keys)})\.\s?(\d+)""")

    private val DATE_DMY = Regex("""((?iu:ngày)\s+)?(?<!\d)(\d{1,2})([/.\-])(\d{1,2})\3(\d{4}|\d{2})(?!\d)""")
    private val DATE_DM = Regex("""((?iu:ngày|hôm|sáng|trưa|chiều|tối|đêm)\s+)(\d{1,2})/(\d{1,2})(?![/\d])""")
    private val DATE_MY = Regex("""((?iu:tháng)\s+)?(?<![\d/])(\d{1,2})/(\d{4})(?!\d)""")

    private val TIME_HM = Regex("""(?<!\d)([01]?\d|2[0-4])[hg]([0-5]\d)(?:p|ph|')?(?![$L\d])""")
    private val TIME_H = Regex("""(?<!\d)([01]?\d|2[0-4])[hg](?![$L\d])""")
    private val TIME_COLON = Regex("""(?<![\d:])([01]?\d|2[0-4]):([0-5]\d)(?::([0-5]\d))?(?![\d:])""")

    private val RANGE_DASH = Regex("""(\d)\s*[–—]\s*(\d)""")
    private val YEAR_RANGE = Regex("""(?<!\d)((?:1[89]|20)\d{2})\s*-\s*((?:1[89]|20)\d{2})(?!\d)""")

    private val PREFIX_MONEY = Regex("""(${alternation(Lexicon.PREFIX_CURRENCIES.keys)})\s?($NUM)""")
    private val NUMBER_UNIT = Regex("""(?<![\d.,])($NUM)\s?(${alternation(Lexicon.UNITS.keys)})(?![$L\d])(?:/($L+))?""")

    private val ORDINAL = Regex("""(?<!$L)((?iu:thứ|hạng|lần thứ))\s+(\d+)(?![\d.,])""")
    private val ROMAN_AFTER_KEYWORD =
        Regex(
            """(?<!$L)((?iu:${Lexicon.ROMAN_CONTEXT.joinToString(
                "|",
            ) { Regex.escape(it) }}))\s+([IVXLCDM]+)(?![$L\d])""",
        )
    private val ROMAN_ALONE = Regex("""^\s*([IVXLCDM]+)\s*[.:]?\s*$""")

    private val ALNUM_ACRONYM = Regex("""(?<![$L\d])(?=[A-ZĐ\d]*[A-ZĐ])(?=[A-ZĐ\d]*\d)[A-ZĐ\d]{2,8}(?![$L\d])""")

    /** "3/4", and decimals on either side ("9,75/10" is a score, not "9" then "75/10"). */
    private val FRACTION = Regex("""(?<![\d/,.])(\d+(?:,\d+)?)/(\d+(?:,\d+)?)(?![\d/,])""")
    private val TIMES = Regex("""(\d)\s*[x×]\s*(\d)""")
    private val PLUS = Regex("""(\d)\s*\+\s*(\d)""")
    private val EQUALS = Regex("""(\d)\s*=\s*(\d)""")
    private val APPROX = Regex("""[~≈]\s*(\d)""")
    private val NUMBER = Regex("""(?<![\d$L])($NUM)(?!\d)""")

    private val LOANWORD = Regex("""(?<![$L\d\-])(?iu:${alternation(Lexicon.LOANWORDS.keys)})(?![$L\d\-])""")
    private val CAPS_WORD = Regex("""(?<![$L\d])[A-ZĐ]{2,6}(?![$L\d])""")
    private val SPACES = Regex("""\s+""")

    private val SYLLABLE =
        Regex("""^(ngh|ng|nh|ch|gh|gi|kh|ph|th|tr|qu|[bcdđghklmnprstvx])?([aăâeêioôơuưy]{1,3})(ch|ng|nh|[cmnpt])?$""")
    private val TONE_MARKS = Regex("""[̣̀́̃̉]""")

    /** True when [token] is an abbreviation the app already reads by its meaning ("HLV", "UBND"). */
    fun isKnownAbbreviation(token: String): Boolean = token.trim() in Lexicon.ABBREVIATIONS

    fun normalize(input: String): String {
        var t = Normalizer.normalize(input, Normalizer.Form.NFC)

        t = ABBREVIATION.replace(t) { Lexicon.ABBREVIATIONS.getValue(it.value) }
        t =
            NUMBERED_PREFIX.replace(
                t,
            ) { "${Lexicon.NUMBERED_PREFIXES.getValue(it.groupValues[1])} ${number(it.groupValues[2])}" }

        t = DATE_DMY.replace(t) { m -> dateDmy(m) ?: m.value }
        t =
            DATE_DM.replace(t) { m ->
                val (prefix, d, mo) = m.destructured
                val day = d.toInt()
                val month = mo.toInt()
                if (day in 1..31 && month in 1..12) {
                    val lead = if (prefix.trim().equals("ngày", ignoreCase = true)) "ngày" else "${prefix.trim()} ngày"
                    "$lead ${number(d)} tháng ${NumberReader.month(month)}"
                } else {
                    m.value
                }
            }
        t =
            DATE_MY.replace(t) { m ->
                val month = m.groupValues[2].toInt()
                if (month in 1..12) "tháng ${NumberReader.month(month)} năm ${number(m.groupValues[3])}" else m.value
            }

        t = TIME_HM.replace(t) { "${number(it.groupValues[1])} giờ ${number(it.groupValues[2])} phút" }
        t =
            TIME_COLON.replace(t) { m ->
                val sec =
                    m.groupValues[3]
                        .takeIf { it.isNotEmpty() }
                        ?.let { " ${number(it)} giây" }
                        .orEmpty()
                "${number(m.groupValues[1])} giờ ${number(m.groupValues[2])} phút$sec"
            }
        t = TIME_H.replace(t) { "${number(it.groupValues[1])} giờ" }

        t = RANGE_DASH.replace(t) { "${it.groupValues[1]} đến ${it.groupValues[2]}" }
        t = YEAR_RANGE.replace(t) { "${it.groupValues[1]} đến ${it.groupValues[2]}" }

        t = APPROX.replace(t) { "khoảng ${it.groupValues[1]}" }
        t =
            PREFIX_MONEY.replace(
                t,
            ) { "${number(it.groupValues[2])} ${Lexicon.PREFIX_CURRENCIES.getValue(it.groupValues[1])}" }
        t =
            NUMBER_UNIT.replace(t) { m ->
                val (num, unit, per) = m.destructured
                val perPart =
                    when {
                        per.isEmpty() -> ""
                        per in Lexicon.UNITS -> " một ${Lexicon.UNITS.getValue(per)}"
                        per.lowercase() in Lexicon.PER_WORDS -> " một ${per.lowercase()}"
                        else -> "/$per"
                    }
                "${number(num)} ${Lexicon.UNITS.getValue(unit)}$perPart"
            }

        t =
            ORDINAL.replace(t) { m ->
                val word = m.groupValues[1]
                if (word.equals(
                        "thứ",
                        ignoreCase = true,
                    )
                ) {
                    "$word ${NumberReader.ordinal(m.groupValues[2])}"
                } else {
                    "$word ${number(m.groupValues[2])}"
                }
            }
        t =
            ROMAN_AFTER_KEYWORD.replace(t) { m ->
                RomanNumerals
                    .parse(
                        m.groupValues[2],
                    )?.let { "${m.groupValues[1]} ${NumberReader.integer(it.toLong())}" }
                    ?: m.value
            }
        ROMAN_ALONE.matchEntire(t)?.let { m ->
            RomanNumerals.parse(m.groupValues[1])?.let {
                t =
                    NumberReader.integer(it.toLong())
            }
        }

        t = ALNUM_ACRONYM.replace(t) { spellMixed(it.value) }
        t = FRACTION.replace(t) { "${number(it.groupValues[1])} phần ${number(it.groupValues[2])}" }
        t = TIMES.replace(t) { "${it.groupValues[1]} nhân ${it.groupValues[2]}" }
        t = PLUS.replace(t) { "${it.groupValues[1]} cộng ${it.groupValues[2]}" }
        t = EQUALS.replace(t) { "${it.groupValues[1]} bằng ${it.groupValues[2]}" }
        t = NUMBER.replace(t) { number(it.groupValues[1]) }

        t = LOANWORD.replace(t) { Lexicon.LOANWORDS.getValue(it.value.lowercase()) }
        t = CAPS_WORD.replace(t) { m -> if (isVietnameseSyllable(m.value)) m.value else spellLetters(m.value) }

        t = t.replace("&", " và ").replace("@", " a còng ").replace("%", " phần trăm")
        return t.replace(SPACES, " ").trim()
    }

    /** Reads one numeric token: "1.250.000", "3,5", "3.5", "0912345678", "2026". */
    fun number(token: String): String =
        when {
            token.matches(Regex("""\d{1,3}(?:\.\d{3})+(?:,\d+)?""")) -> {
                val (int, frac) = token.split(',').let { it[0].replace(".", "") to it.getOrNull(1) }
                if (frac == null) NumberReader.integer(int) else NumberReader.decimal(int, frac)
            }
            ',' in token -> token.split(',').let { NumberReader.decimal(it[0], it[1]) }
            '.' in token -> token.split('.').let { NumberReader.decimal(it[0], it[1], "chấm") }
            token.length >= 2 && token.startsWith('0') && token.length > 3 -> NumberReader.digitByDigit(token)
            token.length > MAX_GROUPED_DIGITS -> NumberReader.digitByDigit(token)
            else -> NumberReader.integer(token)
        }

    private fun dateDmy(m: MatchResult): String? {
        val (_, d, _, mo, y) = m.destructured
        val day = d.toInt()
        val month = mo.toInt()
        if (day !in 1..31 || month !in 1..12) return null
        return "ngày ${number(d)} tháng ${NumberReader.month(month)} năm ${number(y)}"
    }

    /** "SE3" → "ét e ba", "4G" → "bốn giê", "H2O" → "hát hai ô". */
    private fun spellMixed(token: String): String =
        Regex("""\d+|[A-ZĐ]+""")
            .findAll(token)
            .joinToString(" ") { part -> if (part.value[0].isDigit()) number(part.value) else spellLetters(part.value) }

    private fun spellLetters(word: String): String = word.map { Lexicon.LETTERS[it] ?: it.toString() }.joinToString(" ")

    /** True for words that read as one Vietnamese syllable (so "CON", "HÀ" are not spelled out). */
    internal fun isVietnameseSyllable(word: String): Boolean {
        val bare =
            Normalizer.normalize(
                TONE_MARKS.replace(Normalizer.normalize(word.lowercase(), Normalizer.Form.NFD), ""),
                Normalizer.Form.NFC,
            )
        return SYLLABLE.matches(bare)
    }

    private const val MAX_GROUPED_DIGITS = 12
}
