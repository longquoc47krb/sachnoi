package app.sachnoi.core.data

/** The pages of one PDF chapter and the first sentence read from each of them. */
class PdfChapterPages(
    /** 0-based index of the chapter's first page in the PDF. */
    val firstPage: Int,
    /** Sentence index where each page of the chapter starts, never decreasing. */
    val startSentences: List<Int>,
) {
    val pageCount: Int get() = startSentences.size

    /** Page (0-based inside the chapter) that [sentence] is read from. */
    fun pageOf(sentence: Int): Int {
        val i = startSentences.indexOfLast { it <= sentence }
        return if (i < 0) 0 else i
    }
}

/**
 * Places the pages of a PDF chapter in its sentences, so the page view can follow the narration.
 *
 * The chapter text is the cleaned one (running heads dropped, lines joined), so a page is found by
 * the first lines of its own text inside it. A page whose text cannot be found (a scan, a page of
 * pictures, a header that was cut) is placed by spreading it between the pages around it.
 */
object PdfPageMap {
    /** Shorter lines are page numbers or labels: too common to identify a page. */
    private const val MIN_KEY = 8
    private const val KEY = 40

    /**
     * @param firstLines for each page, its first few non-blank lines.
     * @param sentences the chapter's sentences, with [paragraphStarts] the first sentence of each paragraph.
     */
    fun starts(
        firstLines: List<List<String>>,
        sentences: List<String>,
        paragraphStarts: List<Int>,
    ): List<Int> {
        val pages = firstLines.size
        if (pages == 0) return emptyList()
        if (sentences.isEmpty()) return List(pages) { 0 }

        val full = StringBuilder()
        val sentenceAt = IntArray(sentences.size)
        for (i in sentences.indices) {
            sentenceAt[i] = full.length
            full.append(squash(sentences[i])).append(' ')
        }
        val text = full.toString()

        // Offset of each page in the text, where its first lines are found (in reading order).
        val found = arrayOfNulls<Int>(pages)
        var from = 0
        for (page in 0 until pages) {
            for (line in firstLines[page]) {
                val key = squash(line).take(KEY)
                if (key.length < MIN_KEY) continue
                val at = text.indexOf(key, from)
                if (at >= 0) {
                    found[page] = at
                    from = at + 1
                    break
                }
            }
        }

        // Spread the pages not found between the ones that were (the chapter starts at 0 and ends at its length).
        val known = mutableListOf(0 to 0)
        for (page in 1 until pages) found[page]?.let { known += page to it }
        if (found[0] != null && found[0]!! > 0) known[0] = 0 to found[0]!!
        known += pages to text.length
        val offsets = IntArray(pages)
        for (k in 0 until known.lastIndex) {
            val (p0, o0) = known[k]
            val (p1, o1) = known[k + 1]
            for (p in p0 until minOf(p1, pages)) {
                offsets[p] = o0 + ((o1 - o0).toLong() * (p - p0) / (p1 - p0)).toInt()
            }
        }

        var last = 0
        return offsets.map { offset ->
            val i = sentenceAt.indexOfLast { it <= offset }.coerceAtLeast(0)
            last = maxOf(last, i)
            last
        }
    }

    private fun squash(text: String): String = text.trim().replace(Regex("\\s+"), " ")
}
