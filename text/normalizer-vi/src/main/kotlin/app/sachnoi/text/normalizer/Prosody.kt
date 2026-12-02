package app.sachnoi.text.normalizer

/**
 * How one sentence should be voiced: a small, offline, rule-based stand-in for an expressive
 * narrator. The values are multipliers applied to the synthesized audio (1 = unchanged).
 *
 * Pitch moves are kept within a few percent for the whole sentence: Vietnamese tones are pitch
 * contours, and shifting the whole sentence a little keeps them intact.
 */
data class ProsodyStyle(
    val label: Label,
    val speed: Float = 1f,
    val pitch: Float = 1f,
    val volume: Float = 1f,
    /** Multiplies the pause after the sentence. */
    val pauseAfter: Float = 1f,
) {
    enum class Label {
        NARRATION,
        DIALOGUE,
        QUESTION,
        EXCLAMATION,
        SUSPENSE,
        HEADING,
        ANGRY,
        SAD,
        HAPPY,
        WHISPER,
        SCARED,
    }

    /** [intensity] 0 = flat reading, 1 = the values above, more = stronger. */
    fun scaled(intensity: Float): ProsodyStyle {
        fun s(v: Float) = 1f + (v - 1f) * intensity
        return copy(speed = s(speed), pitch = s(pitch), volume = s(volume), pauseAfter = s(pauseAfter))
    }

    companion object {
        val NEUTRAL = ProsodyStyle(Label.NARRATION)
    }
}

/**
 * Reads the cues a human narrator reacts to: quotation marks and dialogue dashes, sentence
 * punctuation (? ! …), and words describing how something is said ("quát", "thì thầm", "khóc")
 * in the sentence or in the short tag right after a line of dialogue ("– Đi ngay! – ông quát.").
 */
object ProsodyAnalyzer {
    private val OPEN_QUOTES = setOf('“', '"', '«', '„', '‘')
    private val CLOSE_QUOTES = setOf('”', '"', '»', '’')
    private val DASH_START = Regex("""^\s*[-–—]\s""")
    private val WORD = Regex("""\p{L}+""")

    /** Emotion words, matched on whole words (multi-word cues as phrases). */
    private val EMOTIONS: Map<ProsodyStyle.Label, List<String>> =
        mapOf(
            ProsodyStyle.Label.ANGRY to
                listOf(
                    "quát",
                    "gắt",
                    "hét",
                    "thét",
                    "gầm",
                    "nạt",
                    "cáu",
                    "giận dữ",
                    "tức giận",
                    "chửi",
                    "mắng",
                    "gằn giọng",
                    "rít lên",
                ),
            ProsodyStyle.Label.SAD to
                listOf(
                    "khóc",
                    "nức nở",
                    "thở dài",
                    "rưng rưng",
                    "nghẹn ngào",
                    "sụt sùi",
                    "buồn bã",
                    "đau đớn",
                    "thổn thức",
                    "nghẹn giọng",
                ),
            ProsodyStyle.Label.HAPPY to
                listOf("cười", "reo", "hớn hở", "vui vẻ", "mừng rỡ", "phấn khởi", "hồ hởi", "reo lên", "tươi cười"),
            ProsodyStyle.Label.WHISPER to
                listOf("thì thầm", "thì thào", "nói khẽ", "khẽ nói", "nói nhỏ", "rỉ tai", "thầm thì"),
            ProsodyStyle.Label.SCARED to
                listOf("run rẩy", "hoảng hốt", "hốt hoảng", "sợ hãi", "kinh hãi", "lắp bắp", "run giọng", "hoảng sợ"),
        )

    private val STYLES: Map<ProsodyStyle.Label, ProsodyStyle> =
        mapOf(
            ProsodyStyle.Label.NARRATION to ProsodyStyle.NEUTRAL,
            ProsodyStyle.Label.DIALOGUE to ProsodyStyle(ProsodyStyle.Label.DIALOGUE, speed = 1.03f, pitch = 1.03f),
            ProsodyStyle.Label.QUESTION to ProsodyStyle(ProsodyStyle.Label.QUESTION, pitch = 1.04f),
            ProsodyStyle.Label.EXCLAMATION to
                ProsodyStyle(ProsodyStyle.Label.EXCLAMATION, speed = 1.05f, pitch = 1.05f, volume = 1.12f),
            ProsodyStyle.Label.SUSPENSE to ProsodyStyle(ProsodyStyle.Label.SUSPENSE, speed = 0.92f, pauseAfter = 1.6f),
            ProsodyStyle.Label.HEADING to ProsodyStyle(ProsodyStyle.Label.HEADING, speed = 0.92f, pauseAfter = 2f),
            ProsodyStyle.Label.ANGRY to
                ProsodyStyle(ProsodyStyle.Label.ANGRY, speed = 1.08f, pitch = 1.06f, volume = 1.18f),
            ProsodyStyle.Label.SAD to
                ProsodyStyle(ProsodyStyle.Label.SAD, speed = 0.9f, pitch = 0.95f, volume = 0.88f, pauseAfter = 1.3f),
            ProsodyStyle.Label.HAPPY to
                ProsodyStyle(ProsodyStyle.Label.HAPPY, speed = 1.05f, pitch = 1.05f, volume = 1.05f),
            ProsodyStyle.Label.WHISPER to
                ProsodyStyle(ProsodyStyle.Label.WHISPER, speed = 0.94f, pitch = 0.98f, volume = 0.65f),
            ProsodyStyle.Label.SCARED to
                ProsodyStyle(ProsodyStyle.Label.SCARED, speed = 1.1f, pitch = 1.04f, volume = 0.95f),
        )

    fun style(label: ProsodyStyle.Label): ProsodyStyle = STYLES.getValue(label)

    /** Which sentences are speech: inside a quotation (which can span sentences) or a dialogue line. */
    private fun dialogueFlags(sentences: List<String>): BooleanArray {
        var inQuote = false
        val dialogue = BooleanArray(sentences.size)
        for ((i, s) in sentences.withIndex()) {
            val startsInQuote = inQuote
            for (c in s) {
                when {
                    c in OPEN_QUOTES && c !in CLOSE_QUOTES -> inQuote = true
                    c in CLOSE_QUOTES && c !in OPEN_QUOTES -> inQuote = false
                    c == '"' -> inQuote = !inQuote
                }
            }
            val trimmed = s.trimStart()
            // "– Đi ngay!" is a line of dialogue; "– ông quát." (lower case after the dash) is the tag after it.
            val dashLine =
                DASH_START.find(s)?.let { m -> s.getOrNull(m.range.last + 1)?.isLowerCase() == false } == true
            dialogue[i] =
                startsInQuote ||
                dashLine ||
                (trimmed.firstOrNull()?.let { it in OPEN_QUOTES } == true)
        }
        return dialogue
    }

    /**
     * Per sentence, the parts that are voiced differently inside it (see [ProsodySpans]): quotes by
     * context, asides, ellipses, dashes and stressed words. The text of a sentence's spans, joined,
     * is the sentence.
     */
    fun spans(sentences: List<String>): List<List<ProsodySpan>> {
        val dialogue = dialogueFlags(sentences)
        return sentences.mapIndexed { i, s -> ProsodySpans.of(s, dialogue[i]) }
    }

    /** One style per sentence of a chapter (quotes can span sentences). */
    fun analyze(sentences: List<String>): List<ProsodyStyle> {
        val dialogue = dialogueFlags(sentences)
        return sentences.mapIndexed { i, s ->
            // A short narration tag right after dialogue tells how it was said ("– ông quát.").
            val tag =
                sentences
                    .getOrNull(
                        i + 1,
                    )?.takeIf { dialogue[i] && !dialogue[i + 1] && words(it) <= TAG_MAX_WORDS }
            styleOf(s, dialogue[i], tag)
        }
    }

    private fun styleOf(
        sentence: String,
        dialogue: Boolean,
        tag: String?,
    ): ProsodyStyle {
        val text = sentence.trim()
        if (text.isEmpty()) return ProsodyStyle.NEUTRAL
        emotion(text + " " + tag.orEmpty())?.let { return style(it) }
        val end = text.trimEnd('”', '"', '»', '’', ')', ' ')
        return style(
            when {
                end.endsWith("?!") || end.endsWith("!?") || end.endsWith("!") -> ProsodyStyle.Label.EXCLAMATION
                end.endsWith("?") -> ProsodyStyle.Label.QUESTION
                end.endsWith("…") || end.endsWith("...") -> ProsodyStyle.Label.SUSPENSE
                dialogue -> ProsodyStyle.Label.DIALOGUE
                isHeading(end) -> ProsodyStyle.Label.HEADING
                else -> ProsodyStyle.Label.NARRATION
            },
        )
    }

    private fun emotion(text: String): ProsodyStyle.Label? {
        val padded = " " + WORD.findAll(text.lowercase()).joinToString(" ") { it.value } + " "
        return EMOTIONS.entries.firstOrNull { (_, cues) -> cues.any { " $it " in padded } }?.key
    }

    /** "Chương 1", "PHẦN HAI": short, no closing punctuation. */
    private fun isHeading(text: String): Boolean = words(text) in 1..HEADING_MAX_WORDS && text.last().isLetterOrDigit()

    private fun words(text: String) = WORD.findAll(text).count()

    private const val TAG_MAX_WORDS = 8
    private const val HEADING_MAX_WORDS = 8
}
