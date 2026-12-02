package app.sachnoi.core.model

/** How a quote card looks: the template's own colours unless the reader changed them. */
data class QuoteStyle(
    val fontFamily: QuoteFont? = null,
    /** Largest text size in sp; the card shrinks long text below it so nothing overflows. */
    val fontSizeSp: Float = 26f,
    val bold: Boolean = false,
    val italic: Boolean? = null,
    val align: QuoteAlign = QuoteAlign.CENTER,
    val lineSpacing: Float = 1.45f,
    /** Background as ARGB, or null for the template's. */
    val backgroundArgb: Long? = null,
    val aspect: QuoteAspect = QuoteAspect.PORTRAIT,
    val showTitle: Boolean = true,
    val showAuthor: Boolean = true,
    val showChapter: Boolean = false,
    val showBranding: Boolean = true,
)

enum class QuoteFont(
    val label: String,
) {
    SERIF("Serif"),
    PLAYFAIR("Playfair Display"),
    LORA("Lora"),
    SANS("Sans-serif"),
    BE_VIETNAM("Be Vietnam Pro"),
    DANCING("Dancing Script"),
    PACIFICO("Pacifico"),
    MONO("Monospace"),
}

enum class QuoteAlign { LEFT, CENTER, RIGHT }

enum class QuoteAspect(
    val label: String,
    val ratio: Float,
) {
    SQUARE("1:1", 1f),
    PORTRAIT("4:5", 4f / 5f),
    STORY("9:16", 9f / 16f),
}

/** A passage the reader turned into a card and saved. The book's text is never changed by it. */
data class Quote(
    val id: String,
    val bookId: String,
    val bookTitle: String,
    val author: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    /** First sentence of the passage, to return to it in the book. */
    val sentenceIndex: Int,
    val content: String,
    val templateId: String,
    val style: QuoteStyle,
    /** Name of the collection it is filed in, or blank. */
    val collection: String,
    val favorite: Boolean,
    val createdAtMillis: Long,
)
