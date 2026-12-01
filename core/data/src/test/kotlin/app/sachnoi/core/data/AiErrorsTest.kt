package app.sachnoi.core.data

import app.sachnoi.core.data.ai.AiErrorKind
import app.sachnoi.core.data.ai.AiErrors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class AiErrorsTest {
    private val now = 1_764_550_800_000L // 2025-12-01 01:00 UTC

    private fun body(
        message: String,
        headers: String = "",
    ) = """{"error":{"code":429,"message":"$message","metadata":{"headers":{$headers}}}}"""

    @Test
    fun `daily free quota stops with the reset time`() {
        val reset = now + 6 * 3_600_000L
        val e =
            AiErrors.classify(
                429,
                body(
                    "Rate limit exceeded: free-models-per-day. Add 10 credits to unlock 1000 free model requests per day",
                    """"X-RateLimit-Limit":"50","X-RateLimit-Remaining":"0","X-RateLimit-Reset":"$reset"""",
                ),
                emptyMap(),
                "m:free",
                now,
            )
        assertEquals(AiErrorKind.DAILY_QUOTA, e.kind)
        assertEquals(reset, e.retryAt)
        assertTrue(e.kind.stopsAll)
        assertTrue(e.message!!.contains("50 lượt/ngày"))
    }

    @Test
    fun `daily quota without a reset time waits for 00h00 UTC`() {
        val e = AiErrors.classify(429, body("Rate limit exceeded: free-models-per-day"), emptyMap(), "m:free", now)
        assertEquals(AiErrorKind.DAILY_QUOTA, e.kind)
        assertEquals(1_764_633_600_000L, e.retryAt) // 2025-12-02 00:00 UTC
    }

    @Test
    fun `per-minute limit waits until the reset given in the HTTP headers`() {
        val e =
            AiErrors.classify(
                429,
                body("Rate limit exceeded: free-models-per-min."),
                mapOf("x-ratelimit-reset" to "${now + 30_000}", "X-RateLimit-Remaining" to "0"),
                "m:free",
                now,
            )
        assertEquals(AiErrorKind.RATE_LIMIT, e.kind)
        assertEquals(now + 30_000, e.retryAt)
    }

    @Test
    fun `a provider's 429 only means this model is busy`() {
        val e =
            AiErrors.classify(
                429,
                """{"error":{"code":429,"message":"Provider returned error","metadata":{"provider_name":"X","raw":"temporarily rate-limited upstream"}}}""",
                mapOf("Retry-After" to "5"),
                "m:free",
                now,
            )
        assertEquals(AiErrorKind.BUSY, e.kind)
        assertEquals(now + 5_000, e.retryAt)
    }

    @Test
    fun `bad key, spending limit and negative credit are told apart`() {
        assertEquals(
            AiErrorKind.BAD_KEY,
            AiErrors.classify(401, body("No auth credentials found"), emptyMap(), "m", now).kind,
        )
        assertEquals(
            AiErrorKind.OUT_OF_CREDIT,
            AiErrors.classify(403, body("Key limit exceeded"), emptyMap(), "m", now).kind,
        )
        assertEquals(AiErrorKind.REJECTED, AiErrors.classify(403, body("Input was flagged"), emptyMap(), "m", now).kind)
        assertEquals(
            AiErrorKind.OUT_OF_CREDIT,
            AiErrors.classify(402, body("Insufficient credits"), emptyMap(), "m", now).kind,
        )
        assertEquals(
            AiErrorKind.NO_MODEL,
            AiErrors.classify(402, body("This model requires payment"), emptyMap(), "m", now).kind,
        )
        assertEquals(AiErrorKind.BUSY, AiErrors.classify(503, "", emptyMap(), "m", now).kind)
    }

    @Test
    fun `clock shows the day when it is not today`() {
        val utc = TimeZone.getTimeZone("UTC")
        assertEquals("01:05", AiErrors.clock(now + 5 * 60_000, now, utc))
        assertEquals("00:00 ngày 02/12", AiErrors.clock(1_764_633_600_000L, now, utc))
    }
}
