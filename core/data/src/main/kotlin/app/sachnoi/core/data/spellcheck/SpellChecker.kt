package app.sachnoi.core.data.spellcheck

import app.sachnoi.core.data.ai.AiActivity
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
 * What a check found. When Gemini failed part way, [fixes] holds what the parts before found and
 * [error] says why it stopped; [note] tells when a fallback model was used.
 */
data class SpellCheckResult(
    val fixes: List<SpellFix>,
    val checkedParts: Int,
    val totalParts: Int,
    val error: String? = null,
    val note: String? = null,
)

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
 */
@Singleton
class SpellChecker
    @Inject
    constructor(
        private val ai: OpenRouterClient,
        private val activity: AiActivity,
    ) {
        /** Checks [paragraphs] (one chapter, one paragraph each); [onProgress] gets 0..1. */
        suspend fun check(
            paragraphs: List<String>,
            onProgress: (Float) -> Unit = {},
        ): SpellCheckResult =
            activity.track("AI đang soát chính tả chương này…") { shown ->
                checkChunks(paragraphs) { p ->
                    shown(p)
                    onProgress(p)
                }
            }

        private suspend fun checkChunks(
            paragraphs: List<String>,
            onProgress: (Float) -> Unit,
        ): SpellCheckResult {
            val chunks = SpellFixes.chunks(paragraphs, MAX_CHARS_PER_REQUEST)
            val fixes = mutableListOf<SpellFix>()
            var note: String? = null
            chunks.forEachIndexed { n, range ->
                coroutineContext.ensureActive()
                val text = range.joinToString("\n") { "[$it] ${paragraphs[it]}" }
                val answer =
                    try {
                        ai.completeJson(PROMPT, text) { used -> note = "Model đang bận nên đã dùng $used." }
                    } catch (e: OpenRouterClient.AiException) {
                        // Nothing found yet: plain error. Otherwise keep what the earlier parts found.
                        if (n == 0) throw e
                        return SpellCheckResult(SpellFixes.valid(paragraphs, fixes), n, chunks.size, e.message, note)
                    }
                fixes += parse(answer)
                onProgress((n + 1f) / chunks.size)
            }
            return SpellCheckResult(SpellFixes.valid(paragraphs, fixes), chunks.size, chunks.size, note = note)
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
