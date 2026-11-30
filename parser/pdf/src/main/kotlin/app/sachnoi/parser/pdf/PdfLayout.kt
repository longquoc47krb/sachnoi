package app.sachnoi.parser.pdf

import kotlin.math.abs

/** One glyph as PDFBox places it: x grows rightwards, [baseline] grows downwards (top = 0). */
class LayoutGlyph(
    val text: String,
    val x0: Float,
    val x1: Float,
    val baseline: Float,
    val size: Float,
)

/** A word as the text stripper emits it; [text] keeps PDFBox's merged diacritics. */
class LayoutWord(
    val text: String,
    val glyphs: List<LayoutGlyph>,
)

class LayoutLine(
    val words: List<LayoutWord>,
    /** PDFBox saw a paragraph end after this line. */
    var endsParagraph: Boolean,
) {
    private val glyphs get() = words.flatMap { it.glyphs }
    val x0: Float get() = glyphs.minOfOrNull { it.x0 } ?: 0f
    val x1: Float get() = glyphs.maxOfOrNull { it.x1 } ?: 0f

    /** Character-weighted median size and baseline: superscripts do not move them. */
    val size: Float by lazy { weightedMedian(glyphs.map { it.size }) }
    val baseline: Float by lazy { weightedMedian(glyphs.map { it.baseline }) }

    /** Text as extracted, before note markers are removed (footnote detection needs them). */
    val rawText: String = words.joinToString(" ") { it.text }
    var text: String = rawText

    private fun weightedMedian(values: List<Float>): Float =
        values.sorted().let {
            if (it.isEmpty()) {
                0f
            } else {
                it[
                    it.size /
                        2,
                ]
            }
        }
}

class LayoutPage(
    val width: Float,
    val height: Float,
    val lines: List<LayoutLine>,
)

/**
 * Reading-order text of a PDF page for a listener: keeps body text and headings, drops what
 * should not be read aloud between sentences:
 *
 * - superscript note markers inside words ("MPH1,2", "mortality*");
 * - footnote blocks (smaller type, low on the page, starting with *, †, §, ¹, (1)…);
 * - table rows (several cells separated by wide gaps, or mostly numbers);
 * - figure labels and other small, short text; figure/table captions;
 * - two columns whose lines the PDF interleaves are put back in column order.
 *
 * Output is the format [PdfTextCleaner] reads: lines separated by `\n`, with a
 * [PdfTextCleaner.PARAGRAPH_END] line after each paragraph.
 */
object PdfLayout {
    private val FOOTNOTE_START = Regex("""^\s*(?:[*†‡§¶#]+|\(?\d{1,3}\)|\d{1,3}[.\s]|[¹²³⁴⁵⁶⁷⁸⁹⁰]+)""")
    private val CAPTION =
        Regex("""^\s*(?:figure|fig\.|table|hình|bảng|biểu đồ|sơ đồ)\s*\d+[.:\-–—]?(?:\s|$)""", RegexOption.IGNORE_CASE)
    private val NUMERIC = Regex("""^[\p{Sc}(+\-–−]?[\d.,%:/≥≤<>±–\-]+[)%]?$""")
    private val SENTENCE_END = Regex("""[.!?…:;"”»)\]]$""")
    private val NL = Char(10).toString()

    /** A line that is only a web address (an e-book site's watermark): not body text. */
    private val URL_ONLY = PdfTextCleaner.URL_ONLY
    private val DASH_START = Regex("""^[-–—]\s""")

    /**
     * @param bodySize size of the document's body text; measure it over several pages
     *   ([bodySize]): a page holding a big table would otherwise take the table's type for body.
     */
    fun text(
        page: LayoutPage,
        bodySize: Float = bodySize(page.lines),
    ): String {
        val lines = page.lines.filter { it.words.isNotEmpty() }
        if (lines.isEmpty()) return ""
        val body = bodySize
        lines.forEach { stripSuperscripts(it) }
        val ordered = if (interleavedColumns(lines, page.width)) columnOrder(lines, page.width) else lines
        val keep = BooleanArray(ordered.size) { true }

        // Footnote blocks: a smaller line low on the page that starts with a note marker, and the
        // smaller lines that follow it.
        var i = 0
        while (i < ordered.size) {
            val l = ordered[i]
            if (isSmall(l, body) &&
                l.baseline > page.height * FOOTNOTE_ZONE &&
                FOOTNOTE_START.containsMatchIn(l.rawText)
            ) {
                var j = i
                while (j < ordered.size && isSmall(ordered[j], body)) keep[j++] = false
                i = j
            } else {
                i++
            }
        }
        // Table rows: runs of at least two, widened to the smaller-type lines around them
        // (column headings, row labels, "see table notes").
        val tableRow = BooleanArray(ordered.size) { isTableRow(ordered[it]) }
        for (k in ordered.indices) {
            if (!tableRow[k] || !(tableRow.getOrElse(k - 1) { false } || tableRow.getOrElse(k + 1) { false })) continue
            keep[k] = false
            var up = k - 1
            while (up >= 0 && (tableRow[up] || isSmall(ordered[up], body))) keep[up--] = false
            var down = k + 1
            while (down < ordered.size && (tableRow[down] || isSmall(ordered[down], body))) keep[down++] = false
        }
        // Figure labels and other tiny short text; captions (to the end of their paragraph).
        var inCaption = false
        for ((k, l) in ordered.withIndex()) {
            if (l.size < body * TINY && l.text.length < TINY_MAX_CHARS) keep[k] = false
            if (CAPTION.containsMatchIn(l.text)) inCaption = true
            if (inCaption) {
                keep[k] = false
                if (l.endsParagraph) inCaption = false
            }
        }

        markParagraphs(ordered.filterIndexed { k, _ -> keep[k] && !URL_ONLY.matches(ordered[k].text.trim()) }, body)
        // Web-address lines stay in the output: PdfTextCleaner uses them to spot a site's trailer.
        val kept = ordered.filterIndexed { k, _ -> keep[k] }.filter { it.text.isNotBlank() }
        // A paragraph cut by a removed footnote or a column change continues when the text runs on.
        for ((a, b) in kept.zipWithNext()) {
            if (a.endsParagraph &&
                !SENTENCE_END.containsMatchIn(a.text.trimEnd()) &&
                b.text
                    .trimStart()
                    .firstOrNull()
                    ?.isLowerCase() == true
            ) {
                a.endsParagraph = false
            }
        }
        return buildString {
            for (l in kept) {
                append(l.text).append(NL)
                if (l.endsParagraph) append(PdfTextCleaner.PARAGRAPH_END).append(NL)
            }
        }
    }

    /**
     * Paragraph ends PDFBox misses (it only looks at vertical gaps, and many converted e-books
     * separate paragraphs with an empty text line instead):
     * - an empty line between text lines ends the paragraph before it, unless empty lines are
     *   so common they are just double spacing;
     * - a line stopping well short of the right margin ends one when it has sentence
     *   punctuation or the next line starts in upper case (the last line of a justified
     *   paragraph, a dialogue line, a byline);
     * - a short ALL-CAPS line is a heading: a paragraph of its own;
     * - a line starting with a dash after a short line opens a new paragraph (dialogue).
     */
    private fun markParagraphs(
        lines: List<LayoutLine>,
        body: Float,
    ) {
        val text = lines.filter { it.text.isNotBlank() }
        if (text.isEmpty()) return
        val blanks = lines.size - text.size
        if (blanks in 1..text.size / 2 + 1) {
            var prev: LayoutLine? = null
            var gap = false
            for (l in lines) {
                if (l.text.isBlank()) {
                    gap = true
                } else {
                    if (gap) prev?.endsParagraph = true
                    gap = false
                    prev = l
                }
            }
        }
        val normal = text.filter { abs(it.size - body) <= body * (1 - SMALL) }.ifEmpty { text }
        val left = normal.minOf { it.x0 }
        val right = normal.maxOf { it.x1 }
        val minFull = right - (right - left) * SHORT_LINE

        fun short(l: LayoutLine) = l.x1 < minFull

        for ((k, l) in text.withIndex()) {
            val t = l.text.trim()
            val prev = text.getOrNull(k - 1)
            val nextStartsUpper =
                text
                    .getOrNull(k + 1)
                    ?.text
                    ?.trim()
                    ?.firstOrNull()
                    ?.isUpperCase() == true
            if (short(l) && (SENTENCE_END.containsMatchIn(t) || nextStartsUpper)) l.endsParagraph = true
            if (short(l) && t.length <= MAX_HEADING_CHARS && isAllCaps(t)) {
                l.endsParagraph = true
                prev?.endsParagraph = true
            }
            if (prev != null && short(prev) && DASH_START.containsMatchIn(t)) prev.endsParagraph = true
        }
    }

    private fun isAllCaps(t: String): Boolean {
        val letters = t.filter { it.isLetter() }
        return letters.length >= 2 && letters.all { it.isUpperCase() }
    }

    /** Size of most of the text on the page (character-weighted mode, half-point buckets). */
    internal fun bodySize(lines: List<LayoutLine>): Float =
        lines
            .flatMap { l -> l.words.flatMap { it.glyphs } }
            .groupingBy { Math.round(it.size * 2) / 2f }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key ?: 0f

    private fun isSmall(
        l: LayoutLine,
        body: Float,
    ) = l.size < body * SMALL

    /** Removes raised, smaller glyphs (note markers) from words of normal-size lines. */
    private fun stripSuperscripts(l: LayoutLine) {
        val size = l.size
        val base = l.baseline
        var changed = false
        val words =
            l.words.mapNotNull { w ->
                val raised =
                    w.glyphs.map {
                        it.size < size * SUPERSCRIPT_SIZE &&
                            it.baseline < base - size * SUPERSCRIPT_RISE
                    }
                when {
                    raised.none { it } -> w.text
                    raised.all { it } -> {
                        changed = true
                        null
                    }
                    else -> {
                        changed = true
                        w.glyphs.filterIndexed { i, _ -> !raised[i] }.joinToString("") { it.text }
                    }
                }
            }
        if (changed) l.text = words.joinToString(" ")
    }

    private fun isTableRow(l: LayoutLine): Boolean {
        // Cells from glyph gaps: PDFBox often hands over a whole line as one "word".
        val glyphs =
            l.words
                .flatMap { it.glyphs }
                .filter { it.text.isNotBlank() }
                .sortedBy { it.x0 }
        val gap = l.size * CELL_GAP
        var cells = if (glyphs.isEmpty()) 0 else 1
        for ((a, b) in glyphs.zipWithNext()) if (b.x0 - a.x1 > gap) cells++
        val tokens = l.text.split(' ', '\t').filter { it.isNotBlank() }
        val numeric = tokens.count { NUMERIC.matches(it) }
        return cells >= 3 || (numeric >= 3 && numeric * 10 >= tokens.size * 6)
    }

    // ------------------------------------------------------------------ columns

    /** Lines of two columns alternating in the content stream (left, right, left… at the same height). */
    private fun interleavedColumns(
        lines: List<LayoutLine>,
        width: Float,
    ): Boolean {
        val narrow = lines.filter { it.x1 - it.x0 < width * NARROW }
        if (narrow.size < MIN_COLUMN_LINES) return false
        val mid = width / 2
        val switches =
            lines.zipWithNext().count { (a, b) ->
                abs(a.baseline - b.baseline) < a.size * 0.5f && (a.x1 <= mid) != (b.x1 <= mid)
            }
        return switches * 4 >= narrow.size
    }

    /** Top to bottom in bands split by full-width lines; inside a band the left column, then the right. */
    private fun columnOrder(
        lines: List<LayoutLine>,
        width: Float,
    ): List<LayoutLine> {
        val gutter = gutter(lines, width)
        val result = ArrayList<LayoutLine>(lines.size)
        val band = ArrayList<LayoutLine>()

        fun flush() {
            result += band.filter { it.x1 <= gutter }.sortedBy { it.baseline }
            result += band.filter { it.x1 > gutter }.sortedBy { it.baseline }
            band.clear()
        }
        for (l in lines.sortedBy { it.baseline }) {
            val spans = l.x0 < gutter - 1 && l.x1 > gutter + 1
            if (spans) {
                flush()
                result += l
            } else {
                band += l
            }
        }
        flush()
        return result
    }

    /** The x with the least text coverage in the middle third of the page. */
    private fun gutter(
        lines: List<LayoutLine>,
        width: Float,
    ): Float {
        val buckets = IntArray(GUTTER_BUCKETS)
        for (l in lines) {
            if (l.x1 - l.x0 > width * NARROW) continue
            val from = (l.x0 / width * GUTTER_BUCKETS).toInt().coerceIn(0, GUTTER_BUCKETS - 1)
            val to = (l.x1 / width * GUTTER_BUCKETS).toInt().coerceIn(0, GUTTER_BUCKETS - 1)
            for (b in from..to) buckets[b]++
        }
        val range = GUTTER_BUCKETS / 3 until GUTTER_BUCKETS * 2 / 3
        val best = range.minByOrNull { buckets[it] } ?: (GUTTER_BUCKETS / 2)
        return (best + 0.5f) / GUTTER_BUCKETS * width
    }

    private const val SMALL = 0.9f
    private const val TINY = 0.75f
    private const val TINY_MAX_CHARS = 80
    private const val SUPERSCRIPT_SIZE = 0.85f
    private const val SUPERSCRIPT_RISE = 0.2f
    private const val CELL_GAP = 1.6f
    private const val FOOTNOTE_ZONE = 0.3f
    private const val NARROW = 0.55f
    private const val MIN_COLUMN_LINES = 8
    private const val GUTTER_BUCKETS = 60

    /** A line ending more than this share of the text width before the right margin is short. */
    private const val SHORT_LINE = 0.2f
    private const val MAX_HEADING_CHARS = 80
}
