package app.sachnoi.core.data.spellcheck

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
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
 * Spelling and number check with Google Gemini (the only feature that sends book text off the
 * phone; it runs only when the user asks, with the user's own API key). Gemini returns suggestions;
 * nothing changes until the user accepts them.
 */
@Singleton
class GeminiSpellChecker
    @Inject
    constructor(
        @param:ApplicationContext context: Context,
    ) {
        class GeminiException(
            message: String,
            /** Worth trying again: server busy or down (5xx), rate limit (429), timeout. */
            val retryable: Boolean = false,
            /** The model does not exist (404): try another one. */
            val noModel: Boolean = false,
        ) : IOException(message)

        private val prefs = context.getSharedPreferences("gemini", Context.MODE_PRIVATE)

        var apiKey: String
            get() = prefs.getString(KEY_API, "").orEmpty()
            set(value) = prefs.edit().putString(KEY_API, value.trim()).apply()

        var model: String
            get() = prefs.getString(KEY_MODEL, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_MODEL
            set(value) = prefs.edit().putString(KEY_MODEL, value.trim()).apply()

        val isConfigured: Boolean get() = apiKey.isNotBlank()

        /** Checks [paragraphs] (one chapter, one paragraph each); [onProgress] gets 0..1. */
        suspend fun check(
            paragraphs: List<String>,
            onProgress: (Float) -> Unit = {},
        ): SpellCheckResult {
            if (!isConfigured) throw GeminiException("Chưa nhập khoá API Gemini")
            val chunks = SpellFixes.chunks(paragraphs, MAX_CHARS_PER_REQUEST)
            val fixes = mutableListOf<SpellFix>()
            var note: String? = null
            chunks.forEachIndexed { n, range ->
                coroutineContext.ensureActive()
                val body = request(range.associateWith { paragraphs[it] })
                val response =
                    try {
                        send(body) { used -> note = "Model $model đang quá tải nên đã dùng $used." }
                    } catch (e: GeminiException) {
                        // Nothing found yet: plain error. Otherwise keep what the earlier parts found.
                        if (n == 0) throw e
                        return SpellCheckResult(SpellFixes.valid(paragraphs, fixes), n, chunks.size, e.message, note)
                    }
                fixes += parse(response)
                onProgress((n + 1f) / chunks.size)
            }
            return SpellCheckResult(SpellFixes.valid(paragraphs, fixes), chunks.size, chunks.size, note = note)
        }

        /**
         * Sends [body] to the chosen model, retrying with growing waits while Gemini is busy (503, 500,
         * 429, timeouts); if it stays busy, the same request goes to the [FALLBACK_MODELS] in turn.
         */
        private suspend fun send(
            body: String,
            onFallback: (String) -> Unit,
        ): String {
            val models = listOf(model) + FALLBACK_MODELS.filter { it != model }
            var last: GeminiException? = null
            for ((m, name) in models.withIndex()) {
                for (attempt in 0..RETRY_WAITS_MS.size) {
                    coroutineContext.ensureActive()
                    try {
                        val response = withContext(Dispatchers.IO) { post(body, name) }
                        if (m > 0) onFallback(name)
                        return response
                    } catch (e: GeminiException) {
                        last = e
                        // A wrong key or a bad request will not get better by waiting.
                        if (!e.retryable && !(e.noModel && m > 0)) {
                            if (m == 0) throw e
                            break
                        }
                        if (e.noModel) break
                        RETRY_WAITS_MS.getOrNull(attempt)?.let { delay(it) } ?: break
                    }
                }
            }
            throw GeminiException(
                (last?.message ?: "Gemini không trả lời") + ". Gemini đang quá tải, hãy thử lại sau ít phút.",
            )
        }

        private fun request(numbered: Map<Int, String>): String {
            val text = numbered.entries.joinToString("\n") { (i, p) -> "[$i] $p" }
            val schema =
                JSONObject()
                    .put("type", "ARRAY")
                    .put(
                        "items",
                        JSONObject()
                            .put("type", "OBJECT")
                            .put(
                                "properties",
                                JSONObject()
                                    .put("p", JSONObject().put("type", "INTEGER"))
                                    .put("original", JSONObject().put("type", "STRING"))
                                    .put("corrected", JSONObject().put("type", "STRING"))
                                    .put(
                                        "type",
                                        JSONObject().put("type", "STRING").put("enum", JSONArray(listOf("chu", "so"))),
                                    ).put("reason", JSONObject().put("type", "STRING")),
                            ).put("required", JSONArray(listOf("p", "original", "corrected", "type", "reason"))),
                    )
            return JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", PROMPT))))
                .put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", text))),
                    ),
                ).put(
                    "generationConfig",
                    JSONObject()
                        .put("temperature", 0)
                        .put("responseMimeType", "application/json")
                        .put("responseSchema", schema),
                ).toString()
        }

        private fun post(
            body: String,
            model: String,
        ): String {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            val conn = url.openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = CONNECT_TIMEOUT_MS
                conn.readTimeout = READ_TIMEOUT_MS
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("x-goog-api-key", apiKey)
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    throw GeminiException(
                        errorMessage(code, response, model),
                        retryable = code == 429 || code >= 500,
                        noModel = code == 404,
                    )
                }
                return response
            } catch (e: java.net.UnknownHostException) {
                throw GeminiException("Không có mạng: cần Internet để kiểm tra bằng Gemini")
            } catch (e: java.net.SocketTimeoutException) {
                throw GeminiException("Gemini trả lời quá lâu", retryable = true)
            } finally {
                conn.disconnect()
            }
        }

        private fun errorMessage(
            code: Int,
            response: String,
            model: String,
        ): String {
            val detail = runCatching { JSONObject(response).getJSONObject("error").getString("message") }.getOrNull()
            return when (code) {
                400, 401, 403 ->
                    if (detail?.contains("API key", ignoreCase = true) ==
                        true
                    ) {
                        "Khoá API không hợp lệ"
                    } else {
                        "Gemini từ chối: ${detail ?: code}"
                    }
                404 -> "Không có model \"$model\". Đổi tên model (vd: $DEFAULT_MODEL)"
                429 -> "Gửi quá nhiều hoặc hết hạn mức Gemini (429)"
                500, 502, 503, 504 -> "Máy chủ Gemini đang quá tải ($code)"
                else -> "Lỗi Gemini ($code): ${detail ?: "không rõ"}"
            }
        }

        private fun parse(response: String): List<SpellFix> {
            val root = JSONObject(response)
            val candidate = root.optJSONArray("candidates")?.optJSONObject(0) ?: return emptyList()
            val parts = candidate.optJSONObject("content")?.optJSONArray("parts") ?: return emptyList()
            val text = (0 until parts.length()).joinToString("") { parts.getJSONObject(it).optString("text") }
            val array =
                runCatching { JSONArray(text.trim().removePrefix("```json").removeSuffix("```")) }.getOrNull()
                    ?: return emptyList()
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

        companion object {
            const val DEFAULT_MODEL = "gemini-3.8-flash"
            private const val KEY_API = "api_key"
            private const val KEY_MODEL = "model"
            private const val MAX_CHARS_PER_REQUEST = 6_000
            private const val CONNECT_TIMEOUT_MS = 20_000
            private const val READ_TIMEOUT_MS = 120_000

            /** Waits before each retry of a busy model. */
            private val RETRY_WAITS_MS = listOf(2_000L, 5_000L, 12_000L)

            /** Tried in turn when the chosen model stays busy (a missing one is skipped). */
            private val FALLBACK_MODELS = listOf("gemini-3.6-flash", "gemini-3.5-flash-lite", "gemini-2.5-flash")

            private val PROMPT =
                """
                Bạn là biên tập viên tiếng Việt, soát lỗi cho một cuốn sách (thường là chữ chuyển từ PDF/ảnh scan nên có lỗi nhận dạng).
                Mỗi đoạn có dạng "[số đoạn] nội dung". Tìm các lỗi thật sự:
                - Lỗi chữ: sai chính tả, sai hoặc thiếu dấu thanh, dấu mũ (ví dụ "nguời" → "người", "đươc" → "được"),
                  chữ bị dính hoặc tách sai, ký tự nhận dạng nhầm ("rn" ↔ "m", "l" ↔ "I", "0" ↔ "o"/"O" trong chữ).
                - Lỗi số: chữ cái lẫn trong số ("2O19" → "2019", "l5" → "15"), dấu phân cách sai, số rõ ràng bị nhận dạng sai.
                Không sửa: văn phong, từ địa phương, từ cổ, tên riêng có chủ ý, cách viết hoa của tác giả, dấu câu theo phong cách.
                Không viết lại câu. Nếu không chắc chắn thì bỏ qua.
                Với mỗi lỗi trả về: p = số đoạn; original = đoạn chữ sai, chép NGUYÊN VĂN từ đoạn đó (ngắn nhất có thể, chỉ một từ
                hoặc vài từ để không nhầm chỗ); corrected = chữ đúng thay cho original; type = "chu" hoặc "so"; reason = lý do ngắn bằng tiếng Việt.
                Nếu một lỗi lặp lại nhiều lần trong cùng đoạn, liệt kê mỗi lần một mục. Không có lỗi thì trả về [].
                """.trimIndent()
        }
    }
