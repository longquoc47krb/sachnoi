package app.sachnoi.core.data

/**
 * Chooses the title shown in the library.
 *
 * Parsers fall back to the file's name when the book has no title, but the app stores files
 * under a random id, so that fallback is useless here: it, and the junk titles PDF tools write
 * ("Untitled", "Microsoft Word - abc.docx", "Document1"), are replaced by the name of the file
 * the user picked.
 */
object BookTitle {
    private val OFFICE_PREFIX = Regex("""^(?i:microsoft\s+(?:word|powerpoint|excel)\s*-\s*)""")
    private val FILE_EXTENSION = Regex("""\.(?i:pdf|docx?|odt|rtf|txt|epub|fb2|html?|pptx?|xlsx?)$""")
    private val UUID = Regex("""^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$""")
    private val JUNK =
        Regex("""^(?i:untitled|untitled document|document\s*\d*|no title|unknown|title|new document|\d+)$""")

    fun choose(
        metadataTitle: String,
        internalName: String,
        pickedFileName: String?,
    ): String {
        clean(metadataTitle)?.takeUnless { it.equals(internalName, ignoreCase = true) }?.let { return it }
        pickedFileName?.let { fromFileName(it) }?.let { return it }
        return "Sách không tên"
    }

    /** True if [title] is not something to show (blank, an internal id, a placeholder). */
    fun isUnusable(title: String): Boolean = clean(title) == null

    private fun clean(raw: String): String? {
        val t =
            raw
                .replace(OFFICE_PREFIX, "")
                .replace(FILE_EXTENSION, "")
                .replace(Regex("""\s+"""), " ")
                .trim()
        return t.takeUnless { it.isEmpty() || UUID.matches(it) || JUNK.matches(it) || it.none(Char::isLetter) }
    }

    private fun fromFileName(name: String): String? =
        clean(
            name
                .substringAfterLast('/')
                .substringAfterLast(':')
                .let { if ('.' in it) it.substringBeforeLast('.') else it }
                .replace('_', ' '),
        )
}
