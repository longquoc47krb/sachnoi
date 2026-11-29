package app.sachnoi.core.data.ai

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/** Key and model for OpenRouter (the reader's own key; nothing is sent until they use a feature). */
data class AiSettings(
    val apiKey: String = "",
    val model: String = OpenRouterClient.DEFAULT_MODEL,
    /** Transliterate a book's foreign words as soon as it is first scanned. */
    val autoTransliterate: Boolean = true,
) {
    val configured: Boolean get() = apiKey.isNotBlank()
}

/**
 * Chat completions through OpenRouter, free models only (ids ending in ":free"), used for the
 * spelling check and for transliterating foreign words. Answers are asked for as JSON. A busy model
 * (429, 5xx, timeout) is retried with growing waits, then the request moves to [FALLBACK_MODELS];
 * a model that rejects JSON mode is asked again without it.
 */
@Singleton
class OpenRouterClient
    @Inject
    constructor(
        @param:ApplicationContext context: Context,
    ) {
        class AiException(
            message: String,
            val retryable: Boolean = false,
            val noModel: Boolean = false,
        ) : IOException(message)

        private val prefs = context.getSharedPreferences("openrouter", Context.MODE_PRIVATE)
        private val _settings = MutableStateFlow(read())
        val settings: StateFlow<AiSettings> = _settings.asStateFlow()

        private val _freeModels = MutableStateFlow(cachedFreeModels())

        /** The free models OpenRouter offers now (refreshed at most daily), largest context first. */
        val freeModels: StateFlow<List<String>> = _freeModels.asStateFlow()

        private fun cachedFreeModels(): List<String> =
            prefs
                .getString(FREE_LIST, null)
                ?.split(',')
                ?.filter { it.endsWith(FREE_SUFFIX) }
                ?.takeIf { it.isNotEmpty() } ?: FALLBACK_MODELS

        /** Fetches the free model list (no key needed); keeps the last one when offline. */
        suspend fun refreshFreeModels() {
            if (System.currentTimeMillis() - prefs.getLong(FREE_AT, 0) < DAY_MS && prefs.contains(FREE_LIST)) return
            val list =
                withContext(Dispatchers.IO) {
                    runCatching {
                        val conn = URL(MODELS).openConnection() as HttpURLConnection
                        conn.connectTimeout = CONNECT_TIMEOUT_MS
                        conn.readTimeout = CONNECT_TIMEOUT_MS
                        val data =
                            conn.inputStream.bufferedReader().use {
                                JSONObject(
                                    it.readText(),
                                ).getJSONArray("data")
                            }
                        (0 until data.length())
                            .map { data.getJSONObject(it) }
                            .filter { it.optString("id").endsWith(FREE_SUFFIX) }
                            .sortedByDescending { it.optLong("context_length") }
                            .map { it.getString("id") }
                    }.getOrNull()
                } ?: return
            if (list.isEmpty()) return
            prefs
                .edit()
                .putString(
                    FREE_LIST,
                    list.joinToString(","),
                ).putLong(FREE_AT, System.currentTimeMillis())
                .apply()
            _freeModels.value = list
        }

        private fun read() =
            AiSettings(
                apiKey = prefs.getString(KEY, "").orEmpty(),
                model = prefs.getString(MODEL, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_MODEL,
                autoTransliterate = prefs.getBoolean(AUTO, true),
            )

        /** Saves the key and model; only a free model (":free") is accepted. False if [model] is not free. */
        fun save(
            apiKey: String?,
            model: String,
        ): Boolean {
            if (!isFree(model.trim())) return false
            prefs
                .edit()
                .apply { if (!apiKey.isNullOrBlank()) putString(KEY, apiKey.trim()) }
                .putString(MODEL, model.trim().ifEmpty { DEFAULT_MODEL })
                .apply()
            _settings.value = read()
            return true
        }

        fun clearKey() {
            prefs.edit().remove(KEY).apply()
            _settings.value = read()
        }

        fun setAutoTransliterate(enabled: Boolean) {
            prefs.edit().putBoolean(AUTO, enabled).apply()
            _settings.value = read()
        }

        /**
         * Sends [system] and [user] and returns the JSON object of the answer. [onFallback] is told
         * when another model had to answer because the chosen one was busy.
         */
        suspend fun completeJson(
            system: String,
            user: String,
            onFallback: (String) -> Unit = {},
        ): JSONObject {
            val s = _settings.value
            if (!s.configured) throw AiException("Chưa nhập khoá API OpenRouter")
            val chosen = s.model.takeIf(::isFree) ?: DEFAULT_MODEL
            // Free models only: the chosen one, then the other free ones OpenRouter lists now.
            val models =
                listOf(chosen) +
                    (_freeModels.value + FALLBACK_MODELS).distinct().filter { it != chosen }.take(MAX_FALLBACKS)
            var last: AiException? = null
            for ((m, model) in models.withIndex()) {
                var jsonMode = true
                var attempt = 0
                while (attempt <= RETRY_WAITS_MS.size) {
                    coroutineContext.ensureActive()
                    try {
                        val content = withContext(Dispatchers.IO) { post(s.apiKey, model, system, user, jsonMode) }
                        if (m > 0) onFallback(model)
                        return parseJson(content)
                    } catch (e: AiException) {
                        last = e
                        if (jsonMode && e.message?.contains("response_format", ignoreCase = true) == true) {
                            jsonMode = false // the model has no JSON mode: ask plainly, the prompt says JSON
                            continue
                        }
                        if (!e.retryable && !e.noModel) {
                            if (m == 0) throw e
                            break
                        }
                        if (e.noModel) break
                        RETRY_WAITS_MS.getOrNull(attempt)?.let { delay(it) } ?: break
                        attempt++
                    }
                }
            }
            throw AiException((last?.message ?: "OpenRouter không trả lời") + ". Thử lại sau ít phút hoặc đổi model.")
        }

        private fun post(
            key: String,
            model: String,
            system: String,
            user: String,
            jsonMode: Boolean,
        ): String {
            val body =
                JSONObject()
                    .put("model", model)
                    .put("temperature", 0)
                    .put(
                        "messages",
                        JSONArray()
                            .put(JSONObject().put("role", "system").put("content", system))
                            .put(JSONObject().put("role", "user").put("content", user)),
                    ).apply { if (jsonMode) put("response_format", JSONObject().put("type", "json_object")) }
            val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = CONNECT_TIMEOUT_MS
                conn.readTimeout = READ_TIMEOUT_MS
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("Authorization", "Bearer $key")
                conn.setRequestProperty("X-Title", "Sach Noi")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) throw error(code, response, model)
                val root = JSONObject(response)
                // Some providers report errors inside a 200 answer.
                root.optJSONObject("error")?.let { throw error(it.optInt("code", 500), response, model) }
                return root
                    .optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.takeIf { it.isNotBlank() }
                    ?: throw AiException("Model $model không trả lời gì", retryable = true)
            } catch (e: java.net.UnknownHostException) {
                throw AiException("Không có mạng: cần Internet để dùng OpenRouter")
            } catch (e: java.net.SocketTimeoutException) {
                throw AiException("OpenRouter trả lời quá lâu", retryable = true)
            } finally {
                conn.disconnect()
            }
        }

        private fun error(
            code: Int,
            response: String,
            model: String,
        ): AiException {
            val detail = runCatching { JSONObject(response).getJSONObject("error").getString("message") }.getOrNull()
            return when (code) {
                401, 403 -> AiException("Khoá API OpenRouter không hợp lệ hoặc hết hạn mức (${detail ?: code})")
                402 -> AiException("Model $model đòi trả phí; chọn một model “:free”", noModel = true)
                404 -> AiException("Không có model “$model” trên OpenRouter", noModel = true)
                408, 429, 500, 502, 503, 504 -> AiException("Model $model đang bận ($code)", retryable = true)
                else -> AiException("OpenRouter từ chối ($code): ${detail ?: "không rõ"}")
            }
        }

        /** The answer's JSON object, also when the model wrapped it in a code block or in prose. */
        private fun parseJson(content: String): JSONObject {
            val start = content.indexOf('{')
            val end = content.lastIndexOf('}')
            if (start < 0 || end <= start) throw AiException("Model trả lời không đúng định dạng", retryable = true)
            return runCatching { JSONObject(content.substring(start, end + 1)) }
                .getOrElse { throw AiException("Model trả lời không đúng định dạng", retryable = true) }
        }

        companion object {
            const val DEFAULT_MODEL = "google/gemma-4-31b-it:free"
            const val FREE_SUFFIX = ":free"

            fun isFree(model: String): Boolean = model.endsWith(FREE_SUFFIX)

            private const val MODELS = "https://openrouter.ai/api/v1/models"
            private const val FREE_LIST = "free_models"
            private const val FREE_AT = "free_models_at"
            private const val DAY_MS = 24 * 60 * 60 * 1000L
            private const val MAX_FALLBACKS = 4

            /** Free models tried in turn when the chosen one stays busy (a missing one is skipped). */
            val FALLBACK_MODELS =
                listOf(
                    "nvidia/nemotron-3-ultra-550b-a55b:free",
                    "google/gemma-4-26b-a4b-it:free",
                    "baidu/ernie-5.5-flash-preview:free",
                )
            private const val ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"
            private const val KEY = "api_key"
            private const val MODEL = "model"
            private const val AUTO = "auto_transliterate"
            private const val CONNECT_TIMEOUT_MS = 20_000
            private const val READ_TIMEOUT_MS = 180_000
            private val RETRY_WAITS_MS = listOf(3_000L, 8_000L, 15_000L)
        }
    }
