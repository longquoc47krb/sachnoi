package app.sachnoi.text.normalizer

/**
 * Bilingual books: a page split in two halves or two columns, one per language (Vietnamese and
 * English, French, Chinese…), or paragraphs alternating between the two. The text arrives in
 * reading order (left column then right, top half then bottom), so each language forms runs of
 * paragraphs. This finds the language of each paragraph so the player can read one language only,
 * or pair each paragraph with its translation.
 */
object Bilingual {
    enum class Side { VIETNAMESE, FOREIGN, NEUTRAL }

    private val WORD = Regex("""\p{L}+""")
    private val CJK = Regex("""[\p{IsHan}\p{IsHiragana}\p{IsKatakana}\p{IsHangul}]""")

    /** Fewest words for a paragraph without Vietnamese letters to count as foreign (not a heading or a name). */
    private const val MIN_FOREIGN_WORDS = 4

    /** Share of words with Vietnamese letters above which a paragraph is Vietnamese. */
    private const val VIETNAMESE_SHARE = 0.15

    /**
     * The side of each paragraph. A heading belongs to the language of the paragraph after it
     * ("Chương 1" before Vietnamese text, "Chapter 1" before English); lines without a clear
     * language and nothing after them (numbers, names) are [Side.NEUTRAL] and always read.
     */
    fun classify(paragraphs: List<String>): List<Side> {
        val sides = paragraphs.map(::sideOf).toMutableList()
        var next = Side.NEUTRAL
        for (i in paragraphs.indices.reversed()) {
            if (isHeading(paragraphs[i])) {
                if (next != Side.NEUTRAL) sides[i] = next
            } else if (sides[i] != Side.NEUTRAL) {
                next = sides[i]
            }
        }
        return sides
    }

    /** A short line without final punctuation: a title, which goes with the paragraph after it. */
    fun isHeading(paragraph: String): Boolean =
        PauseRules.kindOf(paragraph) == PauseKind.HEADING && WORD.findAll(paragraph).count() < MIN_FOREIGN_WORDS * 2

    fun sideOf(paragraph: String): Side {
        val cjk = CJK.findAll(paragraph).count()
        val words = WORD.findAll(paragraph).map { it.value }.toList()
        if (cjk >= MIN_CJK_CHARS && cjk * 2 >= paragraph.count { it.isLetter() }) return Side.FOREIGN
        if (words.isEmpty()) return Side.NEUTRAL
        val vietnamese = words.count { w -> LanguageGuesser.guess(w) == LanguageGuesser.Language.VIETNAMESE }
        if (vietnamese >= 1 && vietnamese >= words.size * VIETNAMESE_SHARE) return Side.VIETNAMESE
        if (isHeading(paragraph)) return Side.NEUTRAL
        return if (words.size >= MIN_FOREIGN_WORDS) Side.FOREIGN else Side.NEUTRAL
    }

    /** True when both languages make up a real share of the text (not a few English quotes). */
    fun isBilingual(sides: List<Side>): Boolean {
        val vi = sides.count { it == Side.VIETNAMESE }
        val foreign = sides.count { it == Side.FOREIGN }
        val known = vi + foreign
        return vi >= MIN_PARAGRAPHS && foreign >= MIN_PARAGRAPHS && minOf(vi, foreign) >= known * MIN_SHARE
    }

    /**
     * Paragraph order for reading each paragraph next to its translation. Consecutive runs of the
     * two languages (a column or half-page each) with the same number of paragraphs are paired
     * paragraph by paragraph, in the order the runs appear: A1 B1 A2 B2… Runs that do not match
     * (a translation split differently) keep their order: A1 A2 B1 B2. Headings and neutral lines
     * go with the paragraph after them.
     */
    fun interleaveOrder(paragraphs: List<String>): List<Int> {
        val sides = classify(paragraphs)
        // Groups: one body paragraph with the headings and neutral lines just before it.
        val groups = mutableListOf<Pair<Side, List<Int>>>()
        val pending = mutableListOf<Int>()
        sides.forEachIndexed { i, side ->
            pending += i
            if (side != Side.NEUTRAL && !isHeading(paragraphs[i])) {
                groups += side to pending.toList()
                pending.clear()
            }
        }
        // Runs of groups of the same language.
        val runs = mutableListOf<MutableList<Pair<Side, List<Int>>>>()
        for (g in groups) {
            if (runs.lastOrNull()?.first()?.first == g.first) runs.last() += g else runs += mutableListOf(g)
        }
        val order = mutableListOf<Int>()
        var r = 0
        while (r < runs.size) {
            val a = runs[r]
            val b = runs.getOrNull(r + 1)
            if (b != null && a.size == b.size) {
                for (k in a.indices) {
                    order += a[k].second
                    order += b[k].second
                }
                r += 2
            } else {
                a.forEach { order += it.second }
                r++
            }
        }
        order += pending
        return order
    }

    private const val MIN_CJK_CHARS = 4
    private const val MIN_PARAGRAPHS = 2
    private const val MIN_SHARE = 0.2
}
