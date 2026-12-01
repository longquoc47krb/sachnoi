package app.sachnoi.core.data.ai

import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Why an AI request failed, which decides what to do next (see [OpenRouterClient.completeJson]). */
enum class AiErrorKind {
    /** This model is busy or failed (upstream 429, 5xx, timeout, bad answer): retry, then another model. */
    BUSY,

    /** This model cannot be used (not found, not free): try another model. */
    NO_MODEL,

    /** The account's per-minute limit: wait until [AiException.retryAt], then try the same model again. */
    RATE_LIMIT,

    /** The account's free requests for today are used up: every model refuses until [AiException.retryAt]. */
    DAILY_QUOTA,

    /** The API key is wrong or revoked. */
    BAD_KEY,

    /** The key reached the spending limit set on it, or the account has no credit left. */
    OUT_OF_CREDIT,

    /** No Internet. */
    OFFLINE,

    /** Refused for another reason (e.g. the text was flagged). */
    REJECTED,
    ;

    /** Every model will fail the same way: stop instead of trying the others. */
    val stopsAll: Boolean get() = this in setOf(DAILY_QUOTA, BAD_KEY, OUT_OF_CREDIT, OFFLINE)
}

/**
 * An AI request that failed; [message] is for the reader.
 *
 * @property retryAt when the request can succeed again (epoch ms), if known.
 */
class AiException(
    message: String,
    val kind: AiErrorKind = AiErrorKind.REJECTED,
    val retryAt: Long? = null,
) : IOException(message)

/**
 * Reads OpenRouter's errors. Its own limits answer 429 with `X-RateLimit-Limit/Remaining/Reset`
 * (reset in epoch ms), in the HTTP headers or in `error.metadata.headers`; the daily limit on free
 * models says "free-models-per-day" (50 a day, 1000 once 10 credits were bought). A 429 without
 * these comes from the model's provider: that model is busy, another may answer.
 */
object AiErrors {
    /** A per-minute limit is waited for in place when it resets within this; longer waits stop the run. */
    const val MAX_WAIT_MS = 65_000L

    /** Limits that reset later than this are treated as the daily quota. */
    private const val DAILY_AFTER_MS = 15 * 60_000L

    fun classify(
        code: Int,
        body: String,
        headers: Map<String, String?>,
        model: String,
        now: Long = System.currentTimeMillis(),
    ): AiException {
        val error = runCatching { JSONObject(body).optJSONObject("error") }.getOrNull()
        val detail = error?.optString("message")?.takeIf { it.isNotBlank() }
        val metaHeaders = error?.optJSONObject("metadata")?.optJSONObject("headers")

        fun header(name: String): String? =
            headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
                ?: metaHeaders?.keys()?.asSequence()?.firstOrNull { it.equals(name, ignoreCase = true) }?.let {
                    metaHeaders.optString(it)
                }
        val text = detail.orEmpty().lowercase()
        return when (code) {
            401 ->
                AiException(
                    "Khoá API OpenRouter không đúng hoặc đã bị thu hồi. Kiểm tra lại trong Cài đặt AI.",
                    AiErrorKind.BAD_KEY,
                )
            402 ->
                if ("credit" in text || "balance" in text) {
                    AiException(
                        "Tài khoản OpenRouter đang âm tín dụng nên bị chặn cả model miễn phí. Nạp thêm hoặc chờ số dư về 0.",
                        AiErrorKind.OUT_OF_CREDIT,
                    )
                } else {
                    AiException("Model $model đòi trả phí; chọn một model “:free”.", AiErrorKind.NO_MODEL)
                }
            403 ->
                if ("limit" in text) {
                    AiException(
                        "Khoá API đã dùng hết hạn mức đặt cho nó trên OpenRouter. Tăng hạn mức của khoá hoặc dùng khoá khác.",
                        AiErrorKind.OUT_OF_CREDIT,
                    )
                } else {
                    AiException(
                        "OpenRouter từ chối nội dung (403): ${detail ?: "không rõ lý do"}.",
                        AiErrorKind.REJECTED,
                    )
                }
            404 -> AiException("Không có model “$model” trên OpenRouter.", AiErrorKind.NO_MODEL)
            429 -> rateLimit(text, ::header, model, now)
            408, 500, 502, 503, 504 -> AiException("Model $model đang bận ($code).", AiErrorKind.BUSY)
            else -> AiException("OpenRouter từ chối ($code): ${detail ?: "không rõ"}.", AiErrorKind.REJECTED)
        }
    }

    private fun rateLimit(
        text: String,
        header: (String) -> String?,
        model: String,
        now: Long,
    ): AiException {
        val reset = resetAt(header, now)
        val remaining = header("X-RateLimit-Remaining")?.trim()?.toIntOrNull()
        val limit = header("X-RateLimit-Limit")?.trim()?.toIntOrNull()
        val daily =
            "per-day" in text ||
                "per day" in text ||
                (remaining == 0 && reset != null && reset - now > DAILY_AFTER_MS)
        val accountLimit = daily || "per-min" in text || "rate limit exceeded" in text || remaining != null
        return when {
            daily -> {
                val at = reset?.takeIf { it > now } ?: nextUtcMidnight(now)
                val count = limit?.let { " ($it lượt/ngày)" }.orEmpty()
                AiException(
                    "Đã hết lượt dùng AI miễn phí hôm nay$count. Dùng lại được lúc ${clock(at, now)}.",
                    AiErrorKind.DAILY_QUOTA,
                    at,
                )
            }
            accountLimit -> {
                val at = reset?.takeIf { it > now } ?: (now + DEFAULT_WAIT_MS)
                AiException(
                    "Gọi AI quá nhiều lần trong một phút. Dùng lại được lúc ${clock(at, now)}.",
                    AiErrorKind.RATE_LIMIT,
                    at,
                )
            }
            else -> AiException("Model $model đang bận (429).", AiErrorKind.BUSY, reset)
        }
    }

    /** `X-RateLimit-Reset` (epoch ms, or s) or `Retry-After` (seconds). */
    private fun resetAt(
        header: (String) -> String?,
        now: Long,
    ): Long? {
        header("X-RateLimit-Reset")?.trim()?.toLongOrNull()?.let { v ->
            return if (v < 10_000_000_000L) v * 1000 else v
        }
        header("Retry-After")?.trim()?.toDoubleOrNull()?.let { s -> return now + (s * 1000).toLong() }
        return null
    }

    /** OpenRouter's daily counts start again at 00:00 UTC. */
    private fun nextUtcMidnight(now: Long): Long =
        Calendar
            .getInstance(TimeZone.getTimeZone("UTC"))
            .apply {
                timeInMillis = now
                add(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis

    /** "14:05", or "07:00 ngày 02/12" when it is not today. */
    fun clock(
        at: Long,
        now: Long = System.currentTimeMillis(),
        zone: TimeZone = TimeZone.getDefault(),
    ): String {
        val day = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = zone }
        val time = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = zone }.format(Date(at))
        return if (day.format(Date(at)) == day.format(Date(now))) {
            time
        } else {
            "$time ngày " + SimpleDateFormat("dd/MM", Locale.US).apply { timeZone = zone }.format(Date(at))
        }
    }

    private const val DEFAULT_WAIT_MS = 20_000L
}
