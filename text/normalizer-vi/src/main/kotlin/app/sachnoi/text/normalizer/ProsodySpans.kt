package app.sachnoi.text.normalizer

import app.sachnoi.text.normalizer.ProsodySpan.Kind
import java.util.TreeMap

/**
 * One stretch of a sentence that is read with its own prosody. The multipliers are relative to
 * the sentence's [ProsodyStyle]. The spans of a sentence, joined, are exactly the sentence:
 * nothing is added, removed or reordered, only how each stretch is voiced changes.
 */
data class ProsodySpan(
    val text: String,
    val speed: Float = 1f,
    val pitch: Float = 1f,
    val volume: Float = 1f,
    /** Silence after the span at normal speed (hesitation, a break, the end of an aside). */
    val pauseAfterMs: Int = 0,
    val kind: Kind = Kind.PLAIN,
) {
    enum class Kind { PLAIN, DIALOGUE, THOUGHT, QUOTE, EMPHASIS, ASIDE, TAG }

    /** [intensity] 0 = flat reading, 1 = the values above. */
    fun scaled(intensity: Float): ProsodySpan {
        fun s(v: Float) = 1f + (v - 1f) * intensity
        return copy(
            speed = s(speed),
            pitch = s(pitch),
            volume = s(volume),
            pauseAfterMs = (pauseAfterMs * intensity).toInt(),
        )
    }
}

/**
 * Splits a sentence by what its punctuation and context say, so each part gets its own voice:
 * - quotes are told apart by context: speech after "hỏi:", a thought ("nghĩ thầm"), a term
 *   ("gọi là “nghiệp”") or a citation;
 * - a parenthesis or a pair of dashes is an aside, read lower and quieter;
 * - an ellipsis inside the sentence is a hesitation whose length depends on how long it is and
 *   on what comes before and after it;
 * - a single dash is a break; the tag after a line of dialogue ("– Đi ngay! – ông quát.") is
 *   narration again;
 * - a word in capitals inside a lower-case sentence is stressed.
 */
object ProsodySpans {
    private class Mark(
        val start: Int,
        val end: Int,
        val kind: Kind,
        val light: Boolean = false,
    )

    private val QUOTE =
        Regex("""“[^“”]{1,300}”|«[^«»]{1,300}»|„[^„“”]{1,300}[“”]|"[^"]{1,300}"""")
    private val PAREN = Regex("""\([^()]{1,200}\)""")
    private val ELLIPSIS = Regex("""\.{3,}|…+""")
    private val DASH = Regex("""\s[–—-]\s""")
    private val DASH_START = Regex("""^\s*[-–—]\s""")
    private val CAPS = Regex("""(?<![\p{L}\p{N}])\p{Lu}{3,}(?![\p{L}\p{N}])""")
    private val WORD = Regex("""\p{L}+""")
    private val CLOSERS = "”»)\"’]"

    private val THOUGHT_BEFORE =
        listOf("nghĩ", "nghĩ thầm", "thầm nghĩ", "tự nhủ", "nhủ thầm", "tự hỏi", "nghĩ bụng")
    private val THOUGHT_AFTER =
        listOf("nghĩ", "tự nhủ", "nghĩ thầm", "thầm nghĩ", "nghĩ bụng", "tự hỏi", "nhủ thầm")
    private val SPEECH_BEFORE =
        listOf(
            "nói",
            "hỏi",
            "đáp",
            "kêu",
            "bảo",
            "thưa",
            "trả lời",
            "la",
            "hét",
            "quát",
            "reo",
            "thì thầm",
            "thốt",
            "rằng",
            "cho biết",
            "kể",
            "dặn",
        )
    private val TERM_BEFORE =
        listOf("gọi là", "tên là", "từ", "chữ", "mang tên", "hai chữ", "hai từ", "thuật ngữ", "khái niệm", "biệt danh")
    private val CITE_BEFORE =
        listOf("viết", "câu", "theo", "ca dao", "tục ngữ", "châm ngôn", "từng nói", "có câu", "khẩu hiệu", "dòng chữ")
    private val FILLERS = setOf("ừm", "ờ", "à", "ừ", "thì", "là", "mà", "hừm", "ơ")

    private data class Mod(
        val speed: Float,
        val pitch: Float,
        val volume: Float,
        val before: Int,
        val after: Int,
    )

    private val MODS =
        mapOf(
            Kind.DIALOGUE to Mod(1.03f, 1.03f, 1f, 0, 120),
            Kind.THOUGHT to Mod(0.95f, 0.96f, 0.85f, 0, 150),
            Kind.QUOTE to Mod(0.97f, 1f, 1f, 150, 150),
            Kind.EMPHASIS to Mod(0.94f, 1.04f, 1.1f, 50, 0),
            Kind.ASIDE to Mod(1.05f, 0.96f, 0.85f, 0, 100),
            Kind.TAG to Mod(0.97f, 0.96f, 0.9f, 100, 0),
        )
    private val ASIDE_LIGHT = Mod(1.02f, 0.98f, 0.92f, 0, 60)

    /**
     * The spans of [sentence]. [dialogue]: the sentence is already read as speech (a quotation
     * or a dialogue dash), so a quote that is the speech itself is not set apart again.
     * A single span means there is nothing to set apart.
     */
    fun of(
        sentence: String,
        dialogue: Boolean = false,
    ): List<ProsodySpan> {
        val n = sentence.length
        if (n == 0) return emptyList()
        val marks = ArrayList<Mark>()
        val cuts = TreeMap<Int, Int>()
        val trail = HashMap<Int, Float>()

        fun free(
            s: Int,
            e: Int,
        ) = marks.none { s < it.end && e > it.start }

        fun cut(
            at: Int,
            pause: Int,
        ) {
            if (at in 1 until n) cuts.merge(at, pause, ::maxOf)
        }

        val dashLine =
            DASH_START.find(sentence)?.let { sentence.getOrNull(it.range.last + 1)?.isLowerCase() == false } == true
        var tagStart = -1

        // The speech at the start of the sentence ("“Mẹ ơi,” nó khóc") and the narration after it.
        val lead = leadQuoteEnd(sentence, dialogue)
        if (lead > 0) {
            marks += Mark(0, lead, Kind.DIALOGUE, light = dialogue)
            if (isTag(sentence.substring(lead))) tagStart = lead
        }
        if (dashLine) {
            DASH
                .findAll(sentence)
                .firstOrNull { m ->
                    m.range.first > 0 && sentence.getOrNull(m.range.last + 1)?.isLowerCase() == true
                }?.let { m ->
                    val at = m.range.first + 1
                    if (isTag(sentence.substring(at))) tagStart = at
                }
        }

        for (m in QUOTE.findAll(sentence)) {
            val s = m.range.first
            val e = m.range.last + 1
            if (!free(s, e)) continue
            if (s == 0 && sentence.substring(e).none { it.isLetterOrDigit() }) continue // the sentence itself
            val kind = classifyQuote(sentence.substring(0, s), sentence.substring(s + 1, e - 1), sentence.substring(e))
            marks += Mark(s, e, kind, light = kind == Kind.DIALOGUE && dialogue)
        }
        for (m in PAREN.findAll(sentence)) {
            val s = m.range.first
            val e = m.range.last + 1
            if (!free(s, e)) continue
            val inner = sentence.substring(s + 1, e - 1)
            marks += Mark(s, e, Kind.ASIDE, light = WORD.findAll(inner).count() <= 2)
        }
        if (!dashLine) {
            val dashes =
                DASH
                    .findAll(
                        sentence,
                    ).filter { it.range.first > 0 && free(it.range.first, it.range.last + 1) }
                    .toList()
            var singles = dashes
            if (dashes.size >= 2) {
                val a = dashes[0]
                val b = dashes[1]
                val inner = sentence.substring(a.range.last, b.range.first)
                if (inner.length <= 120 && WORD.containsMatchIn(inner) && free(a.range.first + 1, b.range.first + 2)) {
                    marks += Mark(a.range.first + 1, b.range.first + 2, Kind.ASIDE)
                    singles = dashes.drop(2)
                }
            }
            for (d in singles) {
                if (!free(d.range.first, d.range.last + 1)) continue
                cut(d.range.last + 1, 250)
                trail[d.range.last + 1] = 0.98f
            }
        }
        for (m in CAPS.findAll(sentence)) {
            val s = m.range.first
            val e = m.range.last + 1
            if (!free(s, e) || !isWord(m.value)) continue
            if (sentence.count { it.isLowerCase() } < MIN_LOWER_FOR_CAPS) continue
            marks += Mark(s, e, Kind.EMPHASIS)
        }

        // An ellipsis inside the sentence: how long depends on its length and on its surroundings.
        for (m in ELLIPSIS.findAll(sentence)) {
            var e = m.range.last + 1
            while (e < n && sentence[e] in CLOSERS) e++
            if (sentence.substring(e).none { it.isLetterOrDigit() }) continue // at the end: the sentence's own pause
            val before = WORD.findAll(sentence.substring(0, m.range.first)).map { it.value.lowercase() }.toList()
            val long = m.value.length >= LONG_ELLIPSIS
            val fragment =
                WORD
                    .findAll(
                        sentence.substring(0, m.range.first).substringAfterLast(',').substringAfterLast(';'),
                    ).count()
            val next = sentence.substring(e).firstOrNull { it.isLetter() }
            val pause =
                when {
                    long -> 800
                    before.lastOrNull() in FILLERS -> 550
                    fragment <= 2 -> 350 // stutter: "Anh… anh xin lỗi"
                    next?.isLowerCase() == true -> 400
                    else -> 550
                }
            cut(e, pause)
            trail[e] = if (long) 0.9f else 0.95f
        }

        for (mk in marks) {
            val mod = if (mk.light) ASIDE_LIGHT.takeIf { mk.kind == Kind.ASIDE } ?: NEUTRAL else MODS.getValue(mk.kind)
            cut(mk.start, mod.before)
            cut(mk.end, mod.after)
        }
        if (tagStart > 0) cut(tagStart, MODS.getValue(Kind.TAG).before)

        val points = sortedSetOf(0, n)
        points += cuts.keys
        points += trail.keys.filter { it in 1 until n }
        val raw = ArrayList<ProsodySpan>()
        val list = points.toList()
        for (i in 0 until list.lastIndex) {
            val a = list[i]
            val b = list[i + 1]
            val mark = marks.firstOrNull { it.start <= a && b <= it.end }
            val tag = mark == null && tagStart in 0..a
            val kind = mark?.kind ?: if (tag) Kind.TAG else Kind.PLAIN
            val mod =
                when {
                    mark != null && mark.light -> if (mark.kind == Kind.ASIDE) ASIDE_LIGHT else NEUTRAL
                    mark != null || tag -> MODS.getValue(kind)
                    else -> NEUTRAL
                }
            val slow = trail[b] ?: 1f
            raw +=
                ProsodySpan(
                    text = sentence.substring(a, b),
                    speed = mod.speed * slow,
                    pitch = mod.pitch,
                    volume = mod.volume,
                    pauseAfterMs = if (b < n) cuts[b] ?: 0 else 0,
                    kind = kind,
                )
        }
        return merge(raw)
    }

    private val NEUTRAL = Mod(1f, 1f, 1f, 0, 0)

    /** Pieces without a letter or digit join a neighbour; equal neighbours with no pause between join. */
    private fun merge(spans: List<ProsodySpan>): List<ProsodySpan> {
        fun ProsodySpan.bare() = text.none { it.isLetterOrDigit() }
        val out = ArrayList<ProsodySpan>()
        for (s in spans) {
            val last = out.lastOrNull()
            val same =
                last != null &&
                    last.pauseAfterMs == 0 &&
                    last.kind == s.kind &&
                    last.speed == s.speed &&
                    last.pitch == s.pitch &&
                    last.volume == s.volume
            when {
                last == null -> out += s
                s.bare() ->
                    out[out.lastIndex] =
                        last.copy(text = last.text + s.text, pauseAfterMs = maxOf(last.pauseAfterMs, s.pauseAfterMs))
                last.bare() -> out[out.lastIndex] = s.copy(text = last.text + s.text)
                same -> out[out.lastIndex] = last.copy(text = last.text + s.text, pauseAfterMs = s.pauseAfterMs)
                else -> out += s
            }
        }
        return out
    }

    /** End of the speech that opens the sentence: its quote, or the closing quote of a quotation begun earlier. */
    private fun leadQuoteEnd(
        sentence: String,
        dialogue: Boolean,
    ): Int {
        val first = sentence.indexOfFirst { it in "“«„\"”»" }
        if (first < 0) return 0
        val c = sentence[first]
        if (c in "”»" && dialogue && sentence.substring(0, first).any { it.isLetterOrDigit() }) return first + 1
        val m = QUOTE.find(sentence) ?: return 0
        return if (sentence.substring(0, m.range.first).none { it.isLetterOrDigit() }) m.range.last + 1 else 0
    }

    /** A short narration after speech ("nó khóc nức nở.") that is not itself speech. */
    private fun isTag(rest: String): Boolean {
        val text = rest.trimStart(' ', '–', '—', '-')
        if (text.none { it.isLetter() }) return false
        if (text.firstOrNull { it.isLetter() }?.isLowerCase() != true) return false
        return WORD.findAll(text).count() <= TAG_MAX_WORDS
    }

    private fun classifyQuote(
        before: String,
        inner: String,
        after: String,
    ): Kind {
        val words = WORD.findAll(inner).count()
        val endsPunct = inner.trimEnd().lastOrNull()?.let { it in ".?!…," } == true
        val ctx = padded(before, last = 4)
        val following = padded(after, first = 5)

        fun has(
            cues: List<String>,
            text: String,
        ) = cues.any { " $it " in text }
        return when {
            has(THOUGHT_BEFORE, ctx) || has(THOUGHT_AFTER, following) -> Kind.THOUGHT
            before.trimEnd().endsWith(":") || has(SPEECH_BEFORE, ctx) -> Kind.DIALOGUE
            has(TERM_BEFORE, ctx) && words <= 4 && !endsPunct -> Kind.EMPHASIS
            has(CITE_BEFORE, ctx) && words >= 4 -> Kind.QUOTE
            words <= 3 && !endsPunct -> Kind.EMPHASIS
            endsPunct && words >= 2 -> Kind.DIALOGUE
            words >= 4 -> Kind.QUOTE
            else -> Kind.EMPHASIS
        }
    }

    private fun padded(
        text: String,
        last: Int = 0,
        first: Int = 0,
    ): String {
        val words = WORD.findAll(text.lowercase()).map { it.value }.toList()
        val picked = if (last > 0) words.takeLast(last) else words.take(first)
        return " " + picked.joinToString(" ") + " "
    }

    /** Capitals that are a stressed word, not an acronym: they hold a vowel. */
    private fun isWord(caps: String) = caps.any { it in "AEIOUY" || it.code > 127 && it != 'Đ' }

    private const val TAG_MAX_WORDS = 10
    private const val LONG_ELLIPSIS = 4
    private const val MIN_LOWER_FOR_CAPS = 8
}
