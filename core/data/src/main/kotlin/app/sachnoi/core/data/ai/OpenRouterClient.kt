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
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/** Key and model for OpenRouter (the reader's own key; nothing is sent until they use a feature). */
data class AiSettings(
    val apiKey: String = "",
    val model: String = OpenRouterClient.DEFAULT_MODEL,
) {
    val configured: Boolean get() = apiKey.isNotBlank()
}

/**
 * Chat completions through OpenRouter, free models only (ids ending in ":free"), used for the
 * spelling check and for transliterating foreign words. Answers are asked for as JSON.
 *
 * Failures are read by [AiErrors]: a busy model (its provider's 429, 5xx, timeout) is retried with
 * growing waits, then the request moves to [FALLBACK_MODELS]; the account's per-minute limit is
 * waited for in place; the daily free quota, a bad key or no credit stop at once (other models
 * would fail the same way), and the daily quota is remembered so later requests fail without
 * calling until it resets. A model that rejects JSON mode is asked again without it.
 */
@Singleton
class OpenRouterClient
    @Inject
    constructor(
        @param:ApplicationContext context: Context,
    ) {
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
                .apply { if (!apiKey.isNullOrBlank()) remove(QUOTA_UNTIL) } // another key: its own quota
                .apply()
            _settings.value = read()
            return true
        }

        fun clearKey() {
            prefs
                .edit()
                .remove(KEY)
                .remove(QUOTA_UNTIL)
                .apply()
            _settings.value = read()
        }

        /**
         * Sends [system] and [user] and returns the JSON object of the answer. [onFallback] is told
         * when another model had to answer because the chosen one was busy.
         */
        suspend fun completeJson(
            system: String,
            user: String,
            temperature: Double = 0.0,
            onFallback: (String) -> Unit = {},
        ): JSONObject {
            val s = _settings.value
            if (!s.configured) throw AiException("Chưa nhập khoá API OpenRouter.", AiErrorKind.BAD_KEY)
            quotaUntil()?.let { at ->
                throw AiException(
                    "Đã hết lượt dùng AI miễn phí hôm nay. Dùng lại được lúc ${AiErrors.clock(at)}.",
                    AiErrorKind.DAILY_QUOTA,
                    at,
                )
            }
            val chosen = s.model.takeIf(::isFree) ?: DEFAULT_MODEL
            // Free models only: the chosen one, then the other free ones OpenRouter lists now.
            val models =
                listOf(chosen) +
                    (_freeModels.value + FALLBACK_MODELS).distinct().filter { it != chosen }.take(MAX_FALLBACKS)
            var last: AiException? = null
            var rateWaits = 0
            for ((m, model) in models.withIndex()) {
                var jsonMode = true
                var attempt = 0
                while (true) {
                    coroutineContext.ensureActive()
                    try {
                        val content =
                            withContext(Dispatchers.IO) { post(s.apiKey, model, system, user, jsonMode, temperature) }
                        if (m > 0) onFallback(model)
                        return parseJson(content)
                    } catch (e: AiException) {
                        last = e
                        if (jsonMode && e.message?.contains("response_format", ignoreCase = true) == true) {
                            jsonMode = false // the model has no JSON mode: ask plainly, the prompt says JSON
                            continue
                        }
                        when (e.kind) {
                            AiErrorKind.DAILY_QUOTA -> {
                                e.retryAt?.let { prefs.edit().putLong(QUOTA_UNTIL, it).apply() }
                                throw e
                            }
                            AiErrorKind.BAD_KEY, AiErrorKind.OUT_OF_CREDIT, AiErrorKind.OFFLINE -> throw e
                            AiErrorKind.RATE_LIMIT -> {
                                // The limit is the account's: another model would not help. Wait it out here.
                                val wait = (e.retryAt ?: 0L) - System.currentTimeMillis()
                                if (wait > AiErrors.MAX_WAIT_MS || rateWaits >= MAX_RATE_WAITS) throw e
                                rateWaits++
                                delay(wait.coerceAtLeast(MIN_RATE_WAIT_MS))
                            }
                            AiErrorKind.NO_MODEL -> break
                            AiErrorKind.BUSY -> {
                                RETRY_WAITS_MS.getOrNull(attempt)?.let { delay(it) } ?: break
                                attempt++
                            }
                            AiErrorKind.REJECTED -> if (m == 0) throw e else break
                        }
                    }
                }
            }
            throw AiException(
                (last?.message?.trimEnd('.') ?: "OpenRouter không trả lời") +
                    ". Các model miễn phí khác cũng bận; thử lại sau ít phút hoặc đổi model.",
                AiErrorKind.BUSY,
            )
        }

        /** When the daily free quota resets, while it is used up; null otherwise. */
        fun quotaUntil(): Long? = prefs.getLong(QUOTA_UNTIL, 0L).takeIf { it > System.currentTimeMillis() }

        private fun post(
            key: String,
            model: String,
            system: String,
            user: String,
            jsonMode: Boolean,
            temperature: Double,
        ): String {
            val body =
                JSONObject()
                    .put("model", model)
                    .put("temperature", temperature)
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
                val headers =
                    conn.headerFields
                        .filterKeys { it != null }
                        .mapKeys { it.key!! }
                        .mapValues { it.value?.joinToString(",") }
                if (code !in 200..299) throw AiErrors.classify(code, response, headers, model)
                val root = JSONObject(response)
                // Some providers report errors inside a 200 answer.
                root
                    .optJSONObject(
                        "error",
                    )?.let { throw AiErrors.classify(it.optInt("code", 500), response, headers, model) }
                return root
                    .optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.takeIf { it.isNotBlank() }
                    ?: throw AiException("Model $model không trả lời gì.", AiErrorKind.BUSY)
            } catch (e: java.net.UnknownHostException) {
                throw AiException("Không có mạng: cần Internet để dùng OpenRouter.", AiErrorKind.OFFLINE)
            } catch (e: java.net.SocketTimeoutException) {
                throw AiException("OpenRouter trả lời quá lâu.", AiErrorKind.BUSY)
            } finally {
                conn.disconnect()
            }
        }

        /** The answer's JSON object, also when the model wrapped it in a code block or in prose. */
        private fun parseJson(content: String): JSONObject {
            val start = content.indexOf('{')
            val end = content.lastIndexOf('}')
            if (start < 0 || end <= start) throw AiException("Model trả lời không đúng định dạng.", AiErrorKind.BUSY)
            return runCatching { JSONObject(content.substring(start, end + 1)) }
                .getOrElse { throw AiException("Model trả lời không đúng định dạng.", AiErrorKind.BUSY) }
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
            private const val CONNECT_TIMEOUT_MS = 20_000
            private const val READ_TIMEOUT_MS = 180_000
            private val RETRY_WAITS_MS = listOf(3_000L, 8_000L, 15_000L)
            private const val QUOTA_UNTIL = "quota_until"
            private const val MAX_RATE_WAITS = 3
            private const val MIN_RATE_WAIT_MS = 1_000L
        }
    }
