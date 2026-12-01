package app.sachnoi.parser.pdf

/**
 * Turns raw per-page PDF text into clean paragraphs (one per line). Pure Kotlin, unit-tested.
 *
 * Input pages use `\n` between visual lines. PdfBox writes [PARAGRAPH_END] after a paragraph,
 * usually on a line of its own right after the paragraph's last line.
 *
 * - Repeated running headers/footers are dropped: a short line among the first/last
 *   [EDGE_LINES] of a page whose shape repeats on ≥ [MIN_REPEAT] pages (and ≥ 30% of the pages
 *   looked at). Shapes are compared loosely ([HeaderKey]) so OCR'd headers count too.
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
    private const val MIN_TRAILER_REPEAT = 2

    /** A line that is only a web address (an e-book site's watermark): never read aloud. */
    internal val URL_ONLY = Regex("""^(?:https?://|www\.)\S+$""", RegexOption.IGNORE_CASE)
    private const val MIN_STAMP_CHARS = 12
    private const val MAX_STAMP_CHARS = 60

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
        val all = parsed + contextPages.map(::lines)
        val boilerplate = boilerplateKeys(all)
        val stamps = stampKeys(all, MIN_REPEAT)
        val kept =
            dropTrailer(parsed, stampKeys(all, MIN_TRAILER_REPEAT)).map { page ->
                page.filterIndexed { i, line ->
                    val atEdge = i < EDGE_LINES || i >= page.size - EDGE_LINES
                    val isBoilerplate = (atEdge || line.glued) && boilerplate.matches(line.text)
                    !(
                        (atEdge && (isBoilerplate || PAGE_NUMBER.matches(line.text))) ||
                            (line.glued && isBoilerplate) ||
                            key(line.text) in stamps ||
                            URL_ONLY.matches(line.text)
                    )
                }
            }
        // OCR'd pages and scanned PDFs' own text layers misread digits ("1ooo"): put them right.
        return DigitConfusions.fix(joinParagraphs(kept).joinToString("\n"))
    }

    /**
     * The block an e-book site prints after every chapter ("Đào Tiểu Vũ eBook", "Không có tiêu
     * đề", "Tác giả: …"): the chapter's last lines, going back while each is a short non-sentence
     * line that also appears on another page around it (trailers repeat once per chapter, so in
     * short chapters they are seen only twice; that is enough at the very end of a chapter).
     * When the run of short lines at the end starts at the site's web address, all of it goes,
     * repeated or not.
     */
    private fun dropTrailer(
        pages: List<List<Line>>,
        repeated: Set<String>,
    ): List<List<Line>> {
        val out = pages.map { it.toMutableList() }
        val tail = ArrayList<Pair<Int, Int>>() // (page, line) from the end backwards
        loop@ for (p in out.indices.reversed()) {
            for (i in out[p].indices.reversed()) {
                val t = out[p][i].text
                if (!URL_ONLY.matches(t) && !(t.length <= MAX_STAMP_CHARS && isHeaderLike(t))) break@loop
                tail += p to i
            }
        }
        val anchored = tail.indexOfLast { (p, i) -> URL_ONLY.matches(out[p][i].text) }
        val drop =
            if (anchored >= 0) {
                tail.take(anchored + 1)
            } else {
                tail.takeWhile { (p, i) -> key(out[p][i].text) in repeated }
            }
        // Indexes run backwards, so removing in this order keeps the rest valid.
        for ((p, i) in drop) out[p].removeAt(i)
        return out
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
        // Only glued to text: a caps run after nothing but an opening quote is a quoted heading.
        val matches =
            GLUED_CAPS
                .findAll(text)
                .filter { m -> !opensQuote(text, m.range.first) }
                .toList()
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

    /** The caps run starts right after an opening quote (at the line start or after a space). */
    private fun opensQuote(
        text: String,
        start: Int,
    ): Boolean {
        val before = text.substring(0, start)
        if (before.none { it.isLetterOrDigit() }) return true
        return before.last() in "\"“«" && before.dropLast(1).lastOrNull()?.isWhitespace() == true
    }

    private fun key(text: String) = text.lowercase().replace(DIGITS, "#").replace(SPACES, " ")

    /** Running headers/footers found on enough pages; matches a line however OCR misread it. */
    private class Boilerplate(
        private val keys: Set<String>,
    ) {
        fun matches(text: String): Boolean {
            if (keys.isEmpty()) return false
            val k = HeaderKey.of(text)
            return k in keys || keys.any { HeaderKey.similar(it, k) }
        }
    }

    /**
     * A header/footer is a short edge line that repeats on ≥ [MIN_REPEAT] pages (and ≥ 30% of
     * them). Lines are compared by [HeaderKey]: without diacritics, digits as `#`, and allowing a
     * few wrong letters, because OCR reads the same running head a little differently on each
     * page ("TẮT ĐÈN 23", "TAT ĐÉN 25", "TẮT ĐẺN 27").
     */
    private fun boilerplateKeys(pages: List<List<Line>>): Boilerplate {
        if (pages.size < MIN_REPEAT) return Boilerplate(emptySet())
        val pagesOfKey = HashMap<String, MutableSet<Int>>()
        for ((p, page) in pages.withIndex()) {
            (page.take(EDGE_LINES) + page.takeLast(EDGE_LINES) + page.filter { it.glued })
                .filter { isHeaderLike(it.text) }
                .map { HeaderKey.of(it.text) }
                .filter { it.isNotEmpty() }
                .forEach { pagesOfKey.getOrPut(it) { HashSet() } += p }
        }
        val threshold = maxOf(MIN_REPEAT, (pages.size * MIN_REPEAT_RATIO).toInt())
        val keys = pagesOfKey.keys.toList()
        val accepted =
            keys.filterTo(HashSet()) { k ->
                val seen = HashSet(pagesOfKey.getValue(k))
                for (other in keys) {
                    if (seen.size >= threshold) break
                    if (other != k && HeaderKey.similar(k, other)) seen += pagesOfKey.getValue(other)
                }
                seen.size >= threshold
            }
        return Boilerplate(accepted)
    }

    /**
     * Source stamps an e-book site prints between chapters ("Đào Tiểu Vũ eBook", "Tác giả: …"):
     * a short line that is not a sentence and recurs verbatim on ≥ [MIN_REPEAT] pages, wherever
     * on the page. Real headings and dialogue do not repeat like that; lines shorter than
     * [MIN_STAMP_CHARS] (speaker names in a play) are left alone.
     */
    private fun stampKeys(
        pages: List<List<Line>>,
        minPages: Int,
    ): Set<String> {
        val pagesWithKey = HashMap<String, Int>()
        for (page in pages) {
            page
                .filter { it.text.length in MIN_STAMP_CHARS..MAX_STAMP_CHARS && isHeaderLike(it.text) }
                .map { key(it.text) }
                .toSet()
                .forEach { pagesWithKey[it] = (pagesWithKey[it] ?: 0) + 1 }
        }
        return pagesWithKey.filterValues { it >= minPages }.keys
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
