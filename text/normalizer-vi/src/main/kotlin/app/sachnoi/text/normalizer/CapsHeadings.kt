package app.sachnoi.text.normalizer

import java.text.Normalizer

/** How sure the detector is that it found a heading (and where it ends). */
enum class HeadingConfidence {
    /** Not acted on: the text stays as it is. */
    LOW,

    /** Not acted on by itself: offered to the reader to check. */
    MEDIUM,

    /** Split / read as a heading automatically. */
    HIGH,
}

/**
 * A capital heading at the start of a line. The heading is `line[0, headEnd)`; when [glued], the
 * paragraph it is glued to starts at [bodyStart] (only whitespace in between).
 */
data class HeadingMatch(
    val headEnd: Int,
    val bodyStart: Int,
    val glued: Boolean,
    val confidence: HeadingConfidence,
    /** Why the confidence is not high, for the reader (Vietnamese). */
    val reasons: List<String> = emptyList(),
)

/**
 * Topic headings written in capitals ("C. RONALDO ÁM ẢNH VỀ SỰ HOÀN HẢO", "PHẦN MỘT: TUỔI THƠ"),
 * on a line of their own or glued to the start of a paragraph
 * ("LỜI KHUYÊN CỦA VAN BASTEN Ở Ajax, tôi đã…").
 *
 * Rules, not a model, and cautious: a line that could be split in more than one sensible way, or
 * whose capitals may be names or abbreviations, gets [HeadingConfidence.MEDIUM] or LOW and is left
 * for the reader to decide (see [HeadingLayout]).
 *
 * Where a glued heading ends is not simply "the last capital word": a heading does not end on a
 * preposition or conjunction ("… VAN BASTEN Ở" → the paragraph starts at "Ở Ajax"), and the text
 * after it must read like an ordinary sentence (mostly lower-case words).
 */
object CapsHeadings {
    private const val MIN_WORDS = 3
    private const val MIN_LETTERS = 10
    private const val MIN_STANDALONE_WORDS = 2
    private const val MIN_STANDALONE_LETTERS = 5
    private const val MAX_WORDS = 20
    private const val LONG_WORDS = 14
    private const val LONG_CHARS = 100
    private const val MAX_CHARS = 140
    private const val SHORT_SENTENCE_WORDS = 8
    private const val MEDIUM_SENTENCE_WORDS = 12
    private const val BODY_WINDOW = 8
    private const val MIN_LOWER_IN_BODY = 2
    private const val LIST_COMMAS = 2

    private val TOKEN = Regex("""\S+""")
    private val OPENING = "“\"«‘'([–—-…"
    private val TRAILING = ".,:;!?…–—-”\"»’)]"
    private val SENTENCE_END = ".!?…"

    /** Words a heading does not end on: prepositions, conjunctions, articles, auxiliaries. */
    private val FUNCTION_WORDS =
        setOf(
            "Ở",
            "CỦA",
            "VÀ",
            "VỚI",
            "CHO",
            "TẠI",
            "TỪ",
            "VỀ",
            "NHỮNG",
            "CÁC",
            "MỘT",
            "LÀ",
            "ĐỂ",
            "KHI",
            "NHƯ",
            "THEO",
            "BỞI",
            "VÌ",
            "MÀ",
            "THÌ",
            "NÊN",
            "HAY",
            "HOẶC",
            "CÙNG",
            "ĐẾN",
            "TỚI",
            "VÀO",
            "ĐÃ",
            "ĐANG",
            "SẼ",
            "RẤT",
            "NHƯNG",
            "NẾU",
            "DO",
            "BẰNG",
            "CÒN",
            "CŨNG",
            "CHỈ",
            "TUY",
            "DÙ",
            "BỊ",
        )

    /** One-letter words that can open a sentence, written as a capital: "Ở Ajax, …", "Ý tôi là…". */
    private val ONE_LETTER_STARTERS = setOf("Ở", "À", "Ồ", "Ừ", "Ơ", "Ô", "Ê", "Ý", "A", "Ạ")

    /** A sentence that is (almost) all capitals and reads as a heading. Kept for older callers. */
    fun isCapsHeading(sentence: String): Boolean =
        analyze(sentence)?.let { !it.glued && it.confidence == HeadingConfidence.HIGH } == true

    /** Puts capital headings glued to the start of a line on a line of their own (high confidence only). */
    fun splitGlued(text: String): String = HeadingLayout.apply(text).text

    /** The heading at the start of [line], or null if nothing there looks like one. */
    fun analyze(line: String): HeadingMatch? {
        val tokens = TOKEN.findAll(line).toList()
        if (tokens.isEmpty()) return null
        var run = 0
        while (run < tokens.size && isCapsToken(tokens[run].value)) run++
        if (run == 0) return null
        return if (run == tokens.size) standalone(line, tokens) else glued(tokens, run)
    }

    // ------------------------------------------------------------------ a heading on its own line

    private fun standalone(
        line: String,
        tokens: List<MatchResult>,
    ): HeadingMatch? {
        val words = tokens.filter { t -> t.value.any { it.isLetter() } }
        val letters = words.sumOf { t -> t.value.count { it.isLetter() } }
        if (words.size < MIN_STANDALONE_WORDS || letters < MIN_STANDALONE_LETTERS) return null
        // Two words ("MỞ ĐẦU") only when neither is an abbreviation ("UBND TP").
        if (words.size < MIN_WORDS && words.any { looksAbbreviated(it.value) }) return null
        val text = line.trimEnd()
        val reasons = mutableListOf<String>()
        val endsSentence = text.trimEnd(*CLOSERS).lastOrNull()?.let { it in SENTENCE_END } == true
        val sentences = 1 + sentenceBreaks(tokens)
        var level =
            when {
                words.size > MAX_WORDS || text.length > MAX_CHARS -> {
                    reasons += "dài như một đoạn văn"
                    HeadingConfidence.LOW
                }
                sentences > 1 && words.size > SHORT_SENTENCE_WORDS -> {
                    reasons += "gồm nhiều câu"
                    HeadingConfidence.LOW
                }
                endsSentence && words.size > MEDIUM_SENTENCE_WORDS -> {
                    reasons += "là một câu dài có dấu kết câu"
                    HeadingConfidence.LOW
                }
                endsSentence && words.size > SHORT_SENTENCE_WORDS -> {
                    reasons += "khá dài và có dấu kết câu"
                    HeadingConfidence.MEDIUM
                }
                words.size > LONG_WORDS -> {
                    reasons += "khá dài"
                    HeadingConfidence.MEDIUM
                }
                else -> HeadingConfidence.HIGH
            }
        if (tokens.count { it.value.endsWith(',') } >= LIST_COMMAS) {
            reasons += "giống một danh sách (nhiều dấu phẩy)"
            level = minOf(level, HeadingConfidence.MEDIUM)
        }
        return HeadingMatch(text.length, line.length, glued = false, confidence = level, reasons = reasons)
    }

    /** Sentence ends inside the line ("CHẠY ĐI. ĐỪNG DỪNG LẠI."), not an initial ("C. RONALDO"). */
    private fun sentenceBreaks(tokens: List<MatchResult>): Int =
        tokens.dropLast(1).count { t ->
            val word = t.value.trimEnd(*CLOSERS)
            word.lastOrNull()?.let { it in SENTENCE_END } == true && word.count { it.isLetter() } >= 2
        }

    // ------------------------------------------------------------------ a heading glued to a paragraph

    private fun glued(
        tokens: List<MatchResult>,
        run: Int,
    ): HeadingMatch? {
        val first = tokens[run].value
        val shape = shapeOf(first)
        // Where the paragraph may start: at the first non-capital word, or one word earlier when
        // that word is a one-letter sentence opener ("Ở Ajax") or an abbreviation ("HLV Park").
        val cuts = mutableListOf<Int>()
        when (shape) {
            Shape.TITLE, Shape.OTHER -> {
                cuts += run
                if (run - 1 >= 1 && canOpenSentence(tokens[run - 1].value)) cuts += run - 1
            }
            // "… LỚN NHẤT Ý tưởng của tôi": only a one-letter opener can start it.
            Shape.LOWER -> if (run - 1 >= 1 && isOneLetterStarter(tokens[run - 1].value)) cuts += run - 1
        }
        val valid = cuts.filter { validHeading(tokens, it) }
        if (valid.isEmpty()) {
            // A long capital run before a sentence that we cannot place: show it, do not split it.
            if (shape == Shape.TITLE && headWords(tokens, run) >= MIN_WORDS) {
                return match(tokens, run, HeadingConfidence.LOW, listOf("không xác định được chỗ kết thúc tiêu đề"))
            }
            return null
        }
        // Prefer a heading that does not end on an abbreviation or a lone letter.
        val cut = valid.minBy { k -> if (looksAbbreviated(tokens[k - 1].value)) 1 else 0 }
        val reasons = mutableListOf<String>()
        var level = HeadingConfidence.HIGH
        if (valid.size > 1) {
            reasons += "có hơn một chỗ có thể là ranh giới"
            level = HeadingConfidence.MEDIUM
        }
        if (shape == Shape.OTHER) {
            reasons += "từ đầu đoạn viết hoa lạ (${first.take(MAX_SHOWN)})"
            level = HeadingConfidence.LOW
        }
        val head = tokens.subList(0, cut)
        val words = headWords(tokens, cut)
        if (words > LONG_WORDS || head.last().range.last - head.first().range.first + 1 > LONG_CHARS) {
            reasons += "tiêu đề khá dài"
            level = minOf(level, HeadingConfidence.MEDIUM)
        }
        if (looksAbbreviated(head.last().value)) {
            reasons += "cuối tiêu đề là chữ viết tắt"
            level = minOf(level, HeadingConfidence.MEDIUM)
        }
        val explicit =
            head
                .last()
                .value
                .trimEnd(*CLOSERS)
                .lastOrNull()
                ?.let { it == ':' || it == '.' } == true
        if (!explicit && !readsLikeSentence(tokens, cut)) {
            reasons += "phần sau không giống câu văn thường"
            level = minOf(level, HeadingConfidence.MEDIUM)
        }
        return match(tokens, cut, level, reasons)
    }

    private fun match(
        tokens: List<MatchResult>,
        cut: Int,
        level: HeadingConfidence,
        reasons: List<String>,
    ) = HeadingMatch(
        headEnd = tokens[cut - 1].range.last + 1,
        bodyStart = tokens[cut].range.first,
        glued = true,
        confidence = level,
        reasons = reasons,
    )

    /** At least [MIN_WORDS] words and [MIN_LETTERS] letters (2 words with a colon), not ending on a function word. */
    private fun validHeading(
        tokens: List<MatchResult>,
        cut: Int,
    ): Boolean {
        if (cut < 1 || cut > MAX_WORDS) return false
        val last = tokens[cut - 1].value
        if (last.trimEnd(*CLOSERS).endsWith(',') || last.endsWith(';')) return false
        if (bare(last).uppercase() in FUNCTION_WORDS) return false
        val words = headWords(tokens, cut)
        val letters = tokens.subList(0, cut).sumOf { t -> t.value.count { it.isLetter() } }
        val colon = last.endsWith(':')
        return (words >= MIN_WORDS && letters >= MIN_LETTERS) || (colon && words >= 2)
    }

    private fun headWords(
        tokens: List<MatchResult>,
        cut: Int,
    ) = tokens.subList(0, cut).count { t -> t.value.any { it.isLetter() } }

    /** Mostly lower-case words right after the cut, as in running text. */
    private fun readsLikeSentence(
        tokens: List<MatchResult>,
        cut: Int,
    ): Boolean {
        val words =
            tokens
                .drop(cut)
                .map { bare(it.value) }
                .filter { w -> w.any { it.isLetter() } }
                .take(BODY_WINDOW)
        return words.count { w -> w.first { it.isLetter() }.isLowerCase() } >= MIN_LOWER_IN_BODY
    }

    private enum class Shape { TITLE, LOWER, OTHER }

    /** "Ajax," "“Trong" → TITLE; "và" → LOWER; "McDONALD'S", "iPhone" → OTHER. */
    private fun shapeOf(token: String): Shape {
        val letters = token.trimStart(*OPENING.toCharArray()).filter { it.isLetter() }
        if (letters.isEmpty()) return Shape.OTHER
        return when {
            letters.first().isLowerCase() -> Shape.LOWER
            letters.drop(1).all { it.isLowerCase() } -> Shape.TITLE
            else -> Shape.OTHER
        }
    }

    /** Capitals only (one or more letters), or a number / punctuation inside a heading ("II:", "–"). */
    private fun isCapsToken(token: String): Boolean {
        val letters = token.filter { it.isLetter() }
        return letters.all { it.isUpperCase() }
    }

    private fun canOpenSentence(token: String) = isOneLetterStarter(token) || looksAbbreviated(token)

    private fun isOneLetterStarter(token: String) = bare(token) in ONE_LETTER_STARTERS

    /** "HLV", "CLB", "TP.", "HCM": capitals without a vowel. */
    private fun looksAbbreviated(token: String): Boolean {
        val letters = bare(token).filter { it.isLetter() }
        if (letters.length < 2) return false
        val plain = Normalizer.normalize(letters, Normalizer.Form.NFD).filter { it.isLetter() }.uppercase()
        return plain.none { it in VOWELS }
    }

    private fun bare(token: String) = token.trim(*(OPENING + TRAILING).toCharArray())

    private val CLOSERS = "”\"»’)]".toCharArray()
    private const val MAX_SHOWN = 20
    private const val VOWELS = "AEIOUY"
}
