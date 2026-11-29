package app.sachnoi.parser.pdf

/**
 * Turns raw per-page PDF text into clean paragraphs (one per line). Pure Kotlin, unit-tested.
 *
 * Input pages use `\n` between visual lines. PdfBox writes [PARAGRAPH_END] after a paragraph,
 * usually on a line of its own right after the paragraph's last line.
 *
 * - Repeated running headers/footers are dropped: a short line among the first/last
 *   [EDGE_LINES] of a page whose shape (digits → `#`) repeats on ≥ [MIN_REPEAT] pages
 *   (and ≥ 30% of the pages looked at).
 * - Some generators draw the header last, so PdfBox glues it to body text
 *   ("…trâu lên.TẮT ĐÈN", "câyTẮT ĐÈN gậy"). An ALL-CAPS run glued to lower-case text or
 *   punctuation is split into its own line; if it is a known header it is dropped wherever
 *   it sits on the page.
 * - Lines that are only a page number at a page edge are dropped.
 * - A word hyphenated at a line end is re-joined; other wrapped lines are joined with a space.
 * - A paragraph continues across a page break when the page ends mid-sentence and the next
 *   page starts in lower case.
 */
object PdfTextCleaner {
    const val PARAGRAPH_END = ' '
    private const val SOFT_HYPHEN = '­'
    private const val EDGE_LINES = 2
    private const val MIN_REPEAT = 3
    private const val MIN_REPEAT_RATIO = 0.3
    private const val MAX_HEADER_CHARS = 100

    private val PAGE_NUMBER =
        Regex(
            """^[\s\-–—•·|\[(]*(?:(?:trang|page|tr\.)\s*)?(?:\d{1,4}|[ivxlcdm]{1,7})(?:\s*(?:/|of|trên)\s*\d{1,4})?[\s\-–—•·|\])]*$""",
            RegexOption.IGNORE_CASE,
        )
    private val SENTENCE_END = Regex("""[.!?…:;"”»)\]]$""")
    private val DIGITS = Regex("""\d+""")
    private val SPACES = Regex("""\s+""")

    /** An ALL-CAPS run (≥ 2 letters per word) glued to a preceding lower-case letter, digit or punctuation. */
    private val GLUED_CAPS = Regex("""(?<=[\p{Ll}\p{Nd}.,;:!?…"”)])(\p{Lu}{2,}(?: \p{Lu}{2,})*)(?= |$)""")

    private data class Line(
        val text: String,
        val endsParagraph: Boolean,
        /** Split out of a longer line by [GLUED_CAPS]. */
        val glued: Boolean = false,
    )

    /**
     * @param pages the pages to clean, in order.
     * @param contextPages extra neighbouring pages used only to recognise headers/footers when
     *   [pages] are too few (e.g. a 2-page chapter); they are not part of the output.
     */
    fun clean(
        pages: List<String>,
        contextPages: List<String> = emptyList(),
    ): String {
        val parsed = pages.map(::lines)
        val boilerplate = boilerplateKeys(parsed + contextPages.map(::lines))
        val kept =
            parsed.map { page ->
                page.filterIndexed { i, line ->
                    val atEdge = i < EDGE_LINES || i >= page.size - EDGE_LINES
                    val isBoilerplate = key(line.text) in boilerplate
                    !((atEdge && (isBoilerplate || PAGE_NUMBER.matches(line.text))) || (line.glued && isBoilerplate))
                }
            }
        // OCR'd pages and scanned PDFs' own text layers misread digits ("1ooo"): put them right.
        return DigitConfusions.fix(joinParagraphs(kept).joinToString("\n"))
    }

    private fun lines(page: String): List<Line> {
        val out = mutableListOf<Line>()
        for (raw in page.split('\n')) {
            val ends = raw.contains(PARAGRAPH_END)
            val text = raw.replace(PARAGRAPH_END, ' ').replace(SPACES, " ").trim()
            if (text.isEmpty()) {
                // A paragraph mark on its own line closes the previous line's paragraph.
                if (ends && out.isNotEmpty()) out[out.lastIndex] = out.last().copy(endsParagraph = true)
                continue
            }
            out += splitGlued(text, ends)
        }
        return out
    }

    private fun splitGlued(
        text: String,
        endsParagraph: Boolean,
    ): List<Line> {
        val matches = GLUED_CAPS.findAll(text).toList()
        if (matches.isEmpty()) return listOf(Line(text, endsParagraph))
        val pieces = mutableListOf<Line>()
        var start = 0
        for (m in matches) {
            text
                .substring(start, m.range.first)
                .trim()
                .takeIf { it.isNotEmpty() }
                ?.let { pieces += Line(it, false) }
            pieces += Line(m.value, false, glued = true)
            start = m.range.last + 1
        }
        text
            .substring(start)
            .trim()
            .takeIf { it.isNotEmpty() }
            ?.let { pieces += Line(it, false) }
        pieces[pieces.lastIndex] = pieces.last().copy(endsParagraph = endsParagraph)
        return pieces
    }

    private fun key(text: String) = text.lowercase().replace(DIGITS, "#").replace(SPACES, " ")

    private fun boilerplateKeys(pages: List<List<Line>>): Set<String> {
        if (pages.size < MIN_REPEAT) return emptySet()
        val pagesWithKey = HashMap<String, Int>()
        for (page in pages) {
            val candidates =
                (page.take(EDGE_LINES) + page.takeLast(EDGE_LINES) + page.filter { it.glued })
                    .filter { isHeaderLike(it.text) }
                    .map { key(it.text) }
                    .toSet()
            for (k in candidates) pagesWithKey[k] = (pagesWithKey[k] ?: 0) + 1
        }
        val threshold = maxOf(MIN_REPEAT, (pages.size * MIN_REPEAT_RATIO).toInt())
        return pagesWithKey.filterValues { it >= threshold }.keys
    }

    /** Running headers/footers are short and rarely end like a sentence; body lines usually do. */
    private fun isHeaderLike(text: String) = text.length <= MAX_HEADER_CHARS && !SENTENCE_END.containsMatchIn(text)

    private fun joinParagraphs(pages: List<List<Line>>): List<String> {
        val out = mutableListOf<String>()
        val current = StringBuilder()

        fun flush() {
            if (current.isNotEmpty()) out += current.toString().trim()
            current.clear()
        }

        fun append(text: String) {
            when {
                current.isEmpty() -> current.append(text)
                endsWithHyphenatedWord(current) && text.first().isLowerCase() -> {
                    current.setLength(current.length - 1)
                    current.append(text)
                }
                else -> current.append(' ').append(text)
            }
        }
        for ((p, page) in pages.withIndex()) {
            for ((i, line) in page.withIndex()) {
                append(line.text)
                val lastOnPage = i == page.lastIndex
                val next = if (lastOnPage) pages.getOrNull(p + 1)?.firstOrNull() else page[i + 1]
                val continues =
                    next != null && !SENTENCE_END.containsMatchIn(current) && next.text.first().isLowerCase()
                if ((line.endsParagraph || lastOnPage) && !continues) flush()
            }
        }
        flush()
        return out.filter { p -> p.any { it.isLetterOrDigit() } }
    }

    private fun endsWithHyphenatedWord(sb: StringBuilder): Boolean =
        sb.length >= 2 && (sb.last() == '-' || sb.last() == SOFT_HYPHEN) && sb[sb.length - 2].isLetter()
}
