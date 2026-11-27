package app.sachnoi.core.model

enum class BookFormat(
    val extensions: Set<String>,
) {
    EPUB(setOf("epub")),
    PDF(setOf("pdf")),
    MOBI(setOf("mobi", "azw", "azw3")),
    TXT(setOf("txt")),
    DOCX(setOf("docx")),
    FB2(setOf("fb2")),
    HTML(setOf("html", "htm", "xhtml")),
    RTF(setOf("rtf")),
    ;

    companion object {
        fun fromFileName(name: String): BookFormat? {
            val ext = name.substringAfterLast('.', missingDelimiterValue = "").lowercase()
            return entries.firstOrNull { ext in it.extensions }
        }
    }
}

data class BookMetadata(
    val title: String,
    val authors: List<String> = emptyList(),
    val language: String? = null,
)

data class TocEntry(
    val title: String,
    val chapterIndex: Int,
    val depth: Int = 0,
)

/**
 * Reading position is tracked by sentence, never by audio time,
 * so changing voice or speed keeps the listener at the same place.
 */
data class ReadingPosition(
    val chapterIndex: Int,
    val sentenceIndex: Int,
)
