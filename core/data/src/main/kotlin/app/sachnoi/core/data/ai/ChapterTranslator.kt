package app.sachnoi.core.data.ai

import app.sachnoi.core.data.spellcheck.SpellFixes
import app.sachnoi.text.normalizer.Bilingual
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/** Which paragraphs of a chapter to translate, and how the translations join the text. Pure. */
object TranslationPlan {
    /**
     * Paragraphs in a foreign language that have no Vietnamese right after them (a bilingual page
     * already gives the translation next to the original, so it is left alone).
     */
    fun targets(paragraphs: List<String>): List<Int> {
        val sides = Bilingual.classify(paragraphs)
        return paragraphs.indices.filter { i ->
            if (paragraphs[i].isBlank() || sides[i] != Bilingual.Side.FOREIGN) return@filter false
            val next = (i + 1 until paragraphs.size).firstOrNull { paragraphs[it].isNotBlank() }
            next == null || sides[next] != Bilingual.Side.VIETNAMESE
        }
    }

    /** Each translated paragraph followed by its translation; the original stays, so no text is lost. */
    fun merge(
        paragraphs: List<String>,
        translations: Map<Int, String>,
    ): List<String> =
        buildList {
            paragraphs.forEachIndexed { i, p ->
                add(p)
                translations[i]?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
            }
        }
}

/** What a translation run got: [translations] by paragraph index, even when it stopped early. */
data class TranslationResult(
    val translations: Map<Int, String>,
    val total: Int,
    val error: String? = null,
    val note: String? = null,
    val retryAt: Long? = null,
)

/**
 * Translates the foreign paragraphs of a chapter into Vietnamese through OpenRouter (free models,
 * the reader's own key), a few paragraphs per request. Only runs when the reader asks; the book
 * text is sent to the AI service for that.
 */
@Singleton
class ChapterTranslator
    @Inject
    constructor(
        private val ai: OpenRouterClient,
        private val activity: AiActivity,
    ) {
        /**
         * Translates paragraphs [targets] of [paragraphs]. Throws [AiException] only when nothing at
         * all could be translated; after a partial run the result carries what was done and why it stopped.
         */
        suspend fun translate(
            paragraphs: List<String>,
            targets: List<Int>,
            onProgress: (Float) -> Unit = {},
        ): TranslationResult =
            activity.track("AI đang dịch chương này sang tiếng Việt…") { shown ->
                val out = LinkedHashMap<Int, String>()
                var note: String? = null
                val texts = targets.map { paragraphs[it] }
                val ranges = SpellFixes.chunks(texts, MAX_CHARS_PER_REQUEST)
                shown(0f)
                for (range in ranges) {
                    coroutineContext.ensureActive()
                    val wanted = range.map { targets[it] }.toSet()
                    val user = range.joinToString("\n") { "[${targets[it]}] ${paragraphs[targets[it]]}" }
                    val answer =
                        try {
                            ai.completeJson(PROMPT, user, TEMPERATURE) { used ->
                                note = "Model đang bận nên đã dùng $used."
                            }
                        } catch (e: AiException) {
                            if (out.isEmpty()) throw e
                            return@track TranslationResult(out, targets.size, e.message, note, e.retryAt)
                        }
                    out += parse(answer, wanted)
                    onProgress(out.size.toFloat() / targets.size)
                    shown(out.size.toFloat() / targets.size)
                }
                TranslationResult(out, targets.size, note = note)
            }

        private fun parse(
            answer: JSONObject,
            wanted: Set<Int>,
        ): Map<Int, String> {
            val array = answer.optJSONArray("translations") ?: return emptyMap()
            val out = LinkedHashMap<Int, String>()
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val p = o.optInt("p", -1)
                val vi = o.optString("vi").trim()
                if (p in wanted && vi.isNotEmpty()) out[p] = vi
            }
            return out
        }

        private companion object {
            const val MAX_CHARS_PER_REQUEST = 3_000
            const val TEMPERATURE = 0.2

            val PROMPT =
                """
                Bạn là dịch giả. Dịch từng đoạn sách dưới đây sang tiếng Việt tự nhiên, trôi chảy, trung thành với nghĩa gốc.
                Mỗi đoạn có dạng "[số đoạn] nội dung". Giữ nguyên tên riêng, số và dấu câu quan trọng; không thêm lời giải thích,
                không bỏ sót, không gộp hay tách đoạn.
                Chỉ trả về một đối tượng JSON, không viết gì khác:
                {"translations": [{"p": số đoạn, "vi": "bản dịch tiếng Việt của đoạn đó"}]}
                """.trimIndent()
        }
    }
