package app.sachnoi.core.data

/**
 * The genres of a book ("Văn học", "Tài chính"…): a book can have several. Stored in one column, one
 * per line (a single genre saved before books could have several reads as a list of one).
 */
object BookGenres {
    const val MAX_PER_BOOK = 5
    const val MAX_CHARS = 40

    /** The genres in [stored] (the column), or typed by the reader (separated by commas, semicolons or lines). */
    fun parse(stored: String?): List<String> = clean(stored.orEmpty().split('\n', ',', ';'))

    /** [genres] cleaned: NFC, single spaces, no empty or repeated one (ignoring case), at most [MAX_PER_BOOK]. */
    fun clean(genres: List<String>): List<String> {
        val seen = HashSet<String>()
        return genres
            .map { FolderNames.clean(it).take(MAX_CHARS).trim() }
            .filter { it.isNotEmpty() && seen.add(it.lowercase()) }
            .take(MAX_PER_BOOK)
    }

    /** What goes in the column: null when there is none. */
    fun store(genres: List<String>): String? = clean(genres).takeIf { it.isNotEmpty() }?.joinToString("\n")

    /** [current] with [added] after them. */
    fun union(
        current: List<String>,
        added: List<String>,
    ): List<String> = clean(current + added)
}
