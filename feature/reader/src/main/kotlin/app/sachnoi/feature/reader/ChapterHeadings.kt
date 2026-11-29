package app.sachnoi.feature.reader

import java.text.Normalizer

/**
 * The heading shown at the top of a chapter.
 *
 * @property fromContent true when the heading is the chapter's own first paragraph (it stays part
 *   of the text: spoken, highlightable, counted in sentence indexes); false when it comes only from
 *   the book's table of contents and is drawn above the text without being read.
 */
data class ChapterHeading(
    val text: String,
    val fromContent: Boolean,
)

/**
 * Decides the chapter heading from the book's structure without inventing one:
 * - the first paragraph is the heading when it looks like one (short, no sentence punctuation)
 *   and either matches the TOC title or reads like a chapter heading ("Chương 3", "Hồi IX",
 *   "Chapter 7", a lone Roman numeral);
 * - otherwise the TOC title is used, unless it is a placeholder the app generated itself
 *   ("Phần 3", "Trang 1–10", "Mở đầu");
 * - otherwise there is no heading.
 * Only the first paragraph is considered, so sub-headings or bold lines inside a chapter are
 * never taken for the chapter title.
 */
object ChapterHeadings {
    private const val MAX_HEADING_CHARS = 100

    private val GENERATED = listOf(Regex("""^Phần \d+$"""), Regex("""^Trang \d+[–-]\d+$"""), Regex("""^Mở đầu$"""))
    private val HEADING_WORDS =
        Regex(
            """^(chương|hồi|phần|quyển|tập|chapter|part|book|lời nói đầu|lời tựa|lời giới thiệu|lời bạt|vĩ thanh|phần kết|prologue|epilogue|preface)(\s|$|[:.\-–—]).*""",
            setOf(RegexOption.IGNORE_CASE),
        )
    private val ROMAN = Regex("""^[IVXLCDM]+\.?$""")
    private val SENTENCE_END = Regex("""[.!?…;,]["”’»)]*$""")

    fun detect(
        tocTitle: String?,
        firstParagraph: String?,
    ): ChapterHeading? {
        val toc = tocTitle?.trim()?.takeIf { it.isNotEmpty() && GENERATED.none { g -> g.matches(it) } }
        val first = firstParagraph?.trim()?.takeIf { it.isNotEmpty() }
        if (first != null && looksLikeHeading(first)) {
            val matchesToc = toc != null && sameTitle(first, toc)
            if (matchesToc ||
                HEADING_WORDS.matches(first) ||
                ROMAN.matches(first)
            ) {
                return ChapterHeading(first, fromContent = true)
            }
        }
        return toc?.let { ChapterHeading(it, fromContent = false) }
    }

    private fun looksLikeHeading(s: String): Boolean =
        s.length <= MAX_HEADING_CHARS &&
            !(SENTENCE_END.containsMatchIn(s) && !ROMAN.matches(s)) &&
            !s.first().isLowerCase()

    /**
     * Same title ignoring case, spacing and punctuation; or one is the other plus more words
     * ("Chương I: Gặp gỡ" / "Chương I"), but not a mere prefix of a word ("I" / "Im lặng").
     */
    private fun sameTitle(
        a: String,
        b: String,
    ): Boolean {
        if (key(a).isEmpty() || key(b).isEmpty()) return false
        if (key(a) == key(b)) return true
        val (long, short) = if (a.length >= b.length) a to b else b to a
        val l = Normalizer.normalize(long, Normalizer.Form.NFC).lowercase()
        val sh = Normalizer.normalize(short, Normalizer.Form.NFC).lowercase()
        return l.startsWith(sh) && l.getOrNull(sh.length)?.isLetterOrDigit() != true
    }

    private fun key(s: String): String =
        Normalizer
            .normalize(s, Normalizer.Form.NFC)
            .lowercase()
            .filter { it.isLetterOrDigit() }
}
