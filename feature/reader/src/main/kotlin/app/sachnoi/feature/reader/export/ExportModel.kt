package app.sachnoi.feature.reader.export

/** The two file types a book can be exported to. */
enum class ExportFormat(
    val label: String,
    val description: String,
    val extension: String,
    val mimeType: String,
) {
    EPUB("EPUB", "Sách điện tử, đọc bằng ứng dụng đọc sách", "epub", "application/epub+zip"),
    DOCX(
        "DOCX",
        "Tài liệu Microsoft Word, để sửa, lưu trữ, in",
        "docx",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    ),
}

/** A JPEG or PNG image with its size in pixels (for the Word layout). */
class ExportImage(
    val bytes: ByteArray,
    val mimeType: String,
    val width: Int,
    val height: Int,
) {
    val extension: String get() = if (mimeType == "image/png") "png" else "jpeg"
}

/** What a book file says about itself. */
data class ExportMeta(
    val id: String,
    val title: String,
    val authors: List<String>,
    val language: String = "vi",
    val cover: ExportImage? = null,
    /** How the text was produced (OCR, AI spelling check), or null for text as extracted. */
    val processingNote: String? = null,
)

/** One paragraph of a chapter; [heading] marks a topic heading inside the chapter. */
data class ExportBlock(
    val text: String,
    val heading: Boolean = false,
)

/**
 * One chapter as the reader shows it.
 *
 * @property tocTitle the entry in the file's table of contents.
 * @property heading the heading shown at the top of the chapter, or null when the book gives none.
 */
data class ExportChapter(
    val tocTitle: String,
    val heading: String?,
    val blocks: List<ExportBlock>,
)

/** Writes a book to a stream; chapters are asked for one at a time so a long book is never held whole. */
interface BookWriter {
    /**
     * @param chapter the chapter at an index, or null to leave it out (no text).
     * @param onChapter called after each chapter with the number done.
     */
    suspend fun write(
        out: java.io.OutputStream,
        meta: ExportMeta,
        chapterCount: Int,
        chapter: suspend (Int) -> ExportChapter?,
        onChapter: (Int) -> Unit = {},
    )
}

internal object Xml {
    /** Text safe inside an XML element or a double-quoted attribute; drops characters XML forbids. */
    fun escape(text: String): String {
        val sb = StringBuilder(text.length + 16)
        for (c in text) {
            when {
                c == '&' -> sb.append("&amp;")
                c == '<' -> sb.append("&lt;")
                c == '>' -> sb.append("&gt;")
                c == '"' -> sb.append("&quot;")
                c == '\t' -> sb.append(' ')
                c < ' ' || c == '￾' || c == '￿' -> Unit
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }
}

/** A file name from a book title: characters file systems refuse are dropped. */
object ExportFileName {
    private val INVALID = Regex("""[\\/:*?"<>|\p{Cntrl}]""")
    private val SPACES = Regex("""\s+""")
    private const val MAX_CHARS = 100

    fun of(
        title: String,
        format: ExportFormat,
    ): String {
        val base =
            title
                .replace(INVALID, " ")
                .replace(SPACES, " ")
                .trim()
                .trim('.')
                .take(MAX_CHARS)
                .trim()
                .ifEmpty { "Sach" }
        return "$base.${format.extension}"
    }
}
