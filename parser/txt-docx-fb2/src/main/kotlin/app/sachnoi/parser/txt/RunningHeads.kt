package app.sachnoi.parser.txt

import java.text.Normalizer

/**
 * Running heads of a scanned (OCR) book that ended up in the text: "42 ! CHẾT VÌ CHỨNG KHOÁN" at the
 * start of the paragraph where a page began. Read aloud they interrupt the sentence every page.
 *
 * A head is a page number, maybe a stray mark, then a run of capital words; the same words (ignoring
 * accents, which OCR gets wrong) must open at least [MIN_REPEAT] paragraphs. The head is cut off, and
 * when what is left continues the previous paragraph (lower case, which did not end a sentence) it is
 * joined back to it: the page break fell inside a paragraph.
 */
internal object RunningHeads {
    private const val MIN_REPEAT = 8
    private const val KEY_WORDS = 3
    private const val MAX_TYPOS = 2

    /** The page number and the marks OCR makes of the rule beside it ("!", "¡", "l", "Ì"): up to two, of one or two characters. */
    private const val PAGE_MARK = """^\s*\d{1,4}\s*(?:[^\p{N}\s]{1,2}\s+){0,2}"""

    private val HEAD = Regex(PAGE_MARK + """((?:\p{Lu}[\p{Lu}\p{M}]*\s+){2,7}\p{Lu}[\p{Lu}\p{M}]*)(?!\p{L})""")

    /** The other page of the spread prints it the other way round: "HOÀN THIỆN LÝ THUYẾT THỊ TRƯỜNG I 317". */
    private val TAIL_HEAD =
        Regex("""^\s*((?:\p{Lu}[\p{Lu}\p{M}]*\s+){1,8}\p{Lu}[\p{Lu}\p{M}]*[.…]{0,3})\s*(?:[^\p{N}\s]{1,2}\s*)?\d{1,4}(?!\p{N})""")
    private val PAGE_MARK_AT_START = Regex(PAGE_MARK)
    private val SENTENCE_END = Regex("""[.!?…:;"”»)\]]\s*$""")

    /**
     * Keys (see [keyOf]) of the heads printed "TITLE page-number": a chapter's title repeated on its pages.
     * A short paragraph with such a key, ahead of the first page that carries it, is the chapter's title.
     */
    fun chapterHeadKeys(paragraphs: List<DocxParser.Paragraph>): Set<String> {
        val counts =
            paragraphs
                .mapNotNull { p -> if (HEAD.find(p.text) == null) TAIL_HEAD.find(p.text) else null }
                .groupingBy { key(it.groupValues[1]) }
                .eachCount()
        // OCR misreads the head differently on each page: keys a letter or two apart are one head.
        val clusters = mutableMapOf<String, Int>()
        for ((k, n) in counts.entries.sortedByDescending { it.value }) {
            val center = clusters.keys.firstOrNull { distance(it, k) <= MAX_TYPOS }
            clusters.merge(center ?: k, n, Int::plus)
        }
        return clusters.filterValues { it >= MIN_REPEAT }.keys
    }

    /** Whether two keys are the same head, give or take OCR's typos. */
    fun sameHead(
        a: String,
        b: String,
    ): Boolean = distance(a, b) <= MAX_TYPOS

    /** The key of the first words of [text], blind to accents and case. */
    fun keyOf(text: String): String = key(text)

    fun strip(paragraphs: List<DocxParser.Paragraph>): List<DocxParser.Paragraph> {
        // OCR tools often style running heads as headings too: they are looked at whatever their level.
        val found = paragraphs.map { p -> HEAD.find(p.text) }
        val tails = paragraphs.mapIndexed { i, p -> if (found[i] == null) TAIL_HEAD.find(p.text) else null }
        val all = found.filterNotNull() + tails.filterNotNull()
        val counts = all.groupingBy { key(it.groupValues[1]) }.eachCount()
        val anchors = counts.filterValues { it >= MIN_REPEAT }.keys
        if (anchors.isEmpty()) return paragraphs
        // OCR misreads the head differently on each page ("VÌ" / "VĨÌ"): a key a letter or two off an
        // anchor is the same head.
        val canon = counts.keys.mapNotNull { k -> nearest(k, anchors)?.let { k to it } }.toMap()
        val byKey = all.filter { canon.containsKey(key(it.groupValues[1])) }.groupBy { canon.getValue(key(it.groupValues[1])) }
        // How many words the head has: the commonest length of its capital run.
        val words =
            byKey.mapValues { (_, matches) ->
                matches.groupingBy { it.groupValues[1].trim().split(Regex("\\s+")).size }.eachCount().maxBy { it.value }.key
            }
        val out = mutableListOf<DocxParser.Paragraph>()
        // A head that stood alone: the paragraph after it may be the rest of the one before.
        var headAlone = false
        for ((i, p) in paragraphs.withIndex()) {
            val match = found[i] ?: tails[i]
            val n = match?.let { canon[key(it.groupValues[1])]?.let(words::get) }
            val wasAlone = headAlone
            headAlone = false
            val rest =
                when {
                    match == null || n == null -> p.text
                    found[i] != null -> dropWords(p.text.substring(match.range.first), n)
                    else -> p.text.substring(match.range.last + 1).trim()
                }
            if (rest.isBlank()) {
                headAlone = true
                continue
            }
            val cut = match != null && n != null
            val previous = out.lastOrNull()
            val continues =
                (cut || wasAlone) && previous != null && previous.level == 0 && p.level == 0 &&
                    rest.first().isLowerCase() && !SENTENCE_END.containsMatchIn(previous.text)
            if (continues) {
                out[out.lastIndex] = previous!!.copy(text = previous.text + " " + rest)
            } else {
                out += if (cut) p.copy(text = rest) else p
            }
        }
        return out
    }

    private fun nearest(
        key: String,
        anchors: Set<String>,
    ): String? =
        if (key in anchors) key else anchors.filter { distance(key, it) <= MAX_TYPOS }.minByOrNull { distance(key, it) }

    /** Edit distance of two short strings. */
    private fun distance(
        a: String,
        b: String,
    ): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            prev = cur
        }
        return prev[b.length]
    }

    /** Drops the page number, the stray mark and the first [n] words of [text]. */
    private fun dropWords(
        text: String,
        n: Int,
    ): String {
        var rest = text.replaceFirst(PAGE_MARK_AT_START, "")
        repeat(n) { rest = rest.replaceFirst(Regex("""^\S+\s*"""), "") }
        return rest.trim()
    }

    /** First words without accents and case: "CHỦNG" and "CHỨNG" are the same head. */
    private fun key(run: String): String =
        Normalizer
            .normalize(run.trim(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace('Đ', 'D')
            .replace('đ', 'd')
            .uppercase()
            .split(Regex("\\s+"))
            .take(KEY_WORDS)
            .joinToString(" ")
}
