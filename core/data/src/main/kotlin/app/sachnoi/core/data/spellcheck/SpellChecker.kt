package app.sachnoi.core.data.spellcheck

import app.sachnoi.core.data.ai.AiActivity
import app.sachnoi.core.data.ai.AiException
import app.sachnoi.core.data.ai.OpenRouterClient
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/** What kind of mistake a suggestion fixes. */
enum class SpellFixKind(
    val label: String,
) {
    TEXT("Chữ"),
    NUMBER("Số"),
}

/**
 * One suggested correction: in paragraph [paragraph] (0-based line of the chapter text), the exact
 * text [original] should read [corrected].
 */
data class SpellFix(
    val paragraph: Int,
    val original: String,
    val corrected: String,
    val kind: SpellFixKind,
    val reason: String,
)

/**
 * What a check found. When the AI failed part way, [fixes] holds what was found up to there (also in
 * earlier, interrupted runs), [checked] of [total] paragraphs are done and [error] says why it
 * stopped; [retryAt] is when the AI can be used again, if known. [note] tells when a fallback
 * model was used.
 */
data class SpellCheckResult(
    val fixes: List<SpellFix>,
    val checked: Int,
    val total: Int,
    val error: String? = null,
    val note: String? = null,
    val retryAt: Long? = null,
) {
    val complete: Boolean get() = checked >= total
}

/** Applies accepted suggestions to a chapter; pure, so it can be tested without the network. */
object SpellFixes {
    /**
     * Keeps only suggestions that can be applied: a real paragraph, [SpellFix.original] present in it,
     * and an actual change. The same fix is kept at most as many times as its text occurs there.
     */
    fun valid(
        paragraphs: List<String>,
        fixes: List<SpellFix>,
    ): List<SpellFix> {
        val used = HashMap<Pair<Int, String>, Int>()
        return fixes.filter { f ->
            val p = paragraphs.getOrNull(f.paragraph) ?: return@filter false
            if (f.original.isBlank() || f.original == f.corrected) return@filter false
            val key = f.paragraph to f.original
            val n = used.getOrDefault(key, 0)
            if (n >= occurrences(p, f.original)) return@filter false
            used[key] = n + 1
            true
        }
    }

    private fun occurrences(
        text: String,
        part: String,
    ): Int {
        var n = 0
        var at = text.indexOf(part)
        while (at >= 0) {
            n++
            at = text.indexOf(part, at + part.length)
        }
        return n
    }

    /**
     * Applies [accepted] in order. Each replaces the first occurrence of its original text in its
     * paragraph that the user has not just corrected, so a word fixed twice is fixed in two places.
     */
    fun apply(
        paragraphs: List<String>,
        accepted: List<SpellFix>,
    ): List<String> {
        val out = paragraphs.toMutableList()
        for (f in accepted) {
            val p = out.getOrNull(f.paragraph) ?: continue
            val at = p.indexOf(f.original)
            if (at < 0) continue
            out[f.paragraph] = p.substring(0, at) + f.corrected + p.substring(at + f.original.length)
        }
        return out
    }

    /** "…words before [original] words after…" for showing a suggestion in context. */
    fun context(
        paragraph: String,
        original: String,
        around: Int = CONTEXT_CHARS,
    ): Triple<String, String, String> {
        val at = paragraph.indexOf(original).coerceAtLeast(0)
        val start = (at - around).coerceAtLeast(0)
        val end = (at + original.length + around).coerceAtMost(paragraph.length)
        val before = (if (start > 0) "…" else "") + paragraph.substring(start, at)
        val after =
            paragraph.substring((at + original.length).coerceAtMost(paragraph.length), end) +
                if (end < paragraph.length) "…" else ""
        return Triple(before, original, after)
    }

    /** Groups paragraphs into requests of at most [maxChars] characters (a long paragraph goes alone). */
    fun chunks(
        paragraphs: List<String>,
        maxChars: Int,
    ): List<IntRange> {
        val out = mutableListOf<IntRange>()
        var start = 0
        var size = 0
        paragraphs.forEachIndexed { i, p ->
            if (i > start && size + p.length > maxChars) {
                out += start until i
                start = i
                size = 0
            }
            size += p.length + 1
        }
        if (start < paragraphs.size) out += start until paragraphs.size
        return out
    }

    private const val CONTEXT_CHARS = 30
}

/**
 * Spelling and number check through OpenRouter (the reader's own key; the only features that send
 * book text off the phone are this and the dictionary's transliteration, and only when asked).
 * The model returns suggestions; nothing changes until the reader accepts them.
 *
 * Progress is saved after every part ([SpellCheckProgress]): when the AI stops (daily quota, rate
 * limit, no network) the next check of the chapter goes on from there, keeping what was found.
 */
@Singleton
class SpellChecker
    @Inject
    constructor(
        private val ai: OpenRouterClient,
        private val activity: AiActivity,
        private val progress: SpellCheckProgress,
    ) {
        /** What an earlier check of this chapter got to, if it still fits [paragraphs]. */
        fun saved(
            bookId: String,
            chapter: Int,
            paragraphs: List<String>,
        ): SpellProgress? = progress.load(bookId, chapter, paragraphs)

        /**
         * Checks [paragraphs] (one chapter, one paragraph each), going on from saved progress unless
         * [restart]; [onProgress] gets the share of the chapter checked (0..1).
         * Throws [AiException] only when nothing at all could be checked.
         */
        suspend fun check(
            bookId: String,
            chapter: Int,
            paragraphs: List<String>,
            restart: Boolean = false,
            onProgress: (Float) -> Unit = {},
        ): SpellCheckResult =
            activity.track("AI đang soát chính tả chương này…") { shown ->
                if (restart) progress.clear(bookId, chapter)
                checkFrom(bookId, chapter, paragraphs, if (restart) null else saved(bookId, chapter, paragraphs)) { p ->
                    shown(p)
                    onProgress(p)
                }
            }

        /**
         * After the reader applied suggestions: [paragraphs] is the corrected chapter. The checked part
         * stays checked; the suggestions shown are done with.
         */
        fun applied(
            bookId: String,
            chapter: Int,
            checked: Int,
            paragraphs: List<String>,
        ) {
            if (checked >= paragraphs.size) {
                progress.clear(bookId, chapter)
            } else {
                progress.save(bookId, chapter, paragraphs, SpellProgress(checked, paragraphs.size, emptyList()))
            }
        }

        private suspend fun checkFrom(
            bookId: String,
            chapter: Int,
            paragraphs: List<String>,
            from: SpellProgress?,
            onProgress: (Float) -> Unit,
        ): SpellCheckResult {
            val total = paragraphs.size
            var checked = from?.checked ?: 0
            val fixes = from?.fixes.orEmpty().toMutableList()
            var note: String? = null
            if (total == 0) return SpellCheckResult(emptyList(), 0, 0)
            onProgress(checked.toFloat() / total)
            val chunks =
                SpellFixes
                    .chunks(paragraphs.subList(checked, total), MAX_CHARS_PER_REQUEST)
                    .map { (it.first + checked)..(it.last + checked) }
            for (range in chunks) {
                coroutineContext.ensureActive()
                val text = range.joinToString("\n") { "[$it] ${paragraphs[it]}" }
                val answer =
                    try {
                        ai.completeJson(PROMPT, text) { used -> note = "Model đang bận nên đã dùng $used." }
                    } catch (e: AiException) {
                        // Nothing checked or found yet: a plain error. Otherwise keep what was done.
                        if (checked == 0 && fixes.isEmpty()) throw e
                        return SpellCheckResult(
                            SpellFixes.valid(paragraphs, fixes),
                            checked,
                            total,
                            e.message,
                            note,
                            e.retryAt,
                        )
                    }
                fixes += parse(answer)
                checked = range.last + 1
                progress.save(
                    bookId,
                    chapter,
                    paragraphs,
                    SpellProgress(checked, total, SpellFixes.valid(paragraphs, fixes)),
                )
                onProgress(checked.toFloat() / total)
            }
            return SpellCheckResult(SpellFixes.valid(paragraphs, fixes), checked, total, note = note)
        }

        private fun parse(answer: JSONObject): List<SpellFix> {
            val array = answer.optJSONArray("fixes") ?: return emptyList()
            return (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                SpellFix(
                    paragraph = o.optInt("p", -1),
                    original = o.optString("original"),
                    corrected = o.optString("corrected"),
                    kind = if (o.optString("type") == "so") SpellFixKind.NUMBER else SpellFixKind.TEXT,
                    reason = o.optString("reason"),
                )
            }
        }

        private companion object {
            const val MAX_CHARS_PER_REQUEST = 6_000

            val PROMPT =
                """
                Bạn là biên tập viên tiếng Việt, soát lỗi cho một cuốn sách (thường là chữ chuyển từ PDF/ảnh scan nên có lỗi nhận dạng).
                Mỗi đoạn có dạng "[số đoạn] nội dung". Tìm các lỗi thật sự:
                - Lỗi chữ: sai chính tả, sai hoặc thiếu dấu thanh, dấu mũ (ví dụ "nguời" → "người", "đươc" → "được"),
                  chữ bị dính hoặc tách sai, ký tự nhận dạng nhầm ("rn" ↔ "m", "l" ↔ "I", "0" ↔ "o"/"O" trong chữ).
                - Lỗi số: chữ cái lẫn trong số ("2O19" → "2019", "l5" → "15"), dấu phân cách sai, số rõ ràng bị nhận dạng sai.
                Không sửa: văn phong, từ địa phương, từ cổ, tên riêng có chủ ý, cách viết hoa của tác giả, dấu câu theo phong cách.
                Không viết lại câu. Nếu không chắc chắn thì bỏ qua.
                Chỉ trả về một đối tượng JSON, không viết gì khác:
                {"fixes": [{"p": số đoạn, "original": "chữ sai chép NGUYÊN VĂN, ngắn nhất có thể (một hoặc vài từ)",
                "corrected": "chữ đúng", "type": "chu" hoặc "so", "reason": "lý do ngắn bằng tiếng Việt"}]}
                Nếu một lỗi lặp lại nhiều lần trong cùng đoạn, liệt kê mỗi lần một mục. Không có lỗi thì trả về {"fixes": []}.
                """.trimIndent()
        }
    }
