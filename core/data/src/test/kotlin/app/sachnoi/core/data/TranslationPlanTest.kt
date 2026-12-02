package app.sachnoi.core.data

import app.sachnoi.core.data.ai.TranslationPlan
import org.junit.Assert.assertEquals
import org.junit.Test

class TranslationPlanTest {
    private val english =
        "The quick brown fox jumps over the lazy dog while the sun is shining brightly today."
    private val vietnamese =
        "Con cáo nâu nhanh nhẹn nhảy qua con chó lười biếng trong khi mặt trời đang chiếu sáng rực rỡ."

    @Test
    fun `only foreign paragraphs without a Vietnamese one right after are translated`() {
        val paragraphs = listOf(vietnamese, english, "", english, vietnamese, english)
        assertEquals(listOf(1, 5), TranslationPlan.targets(paragraphs))
    }

    @Test
    fun `a chapter with no foreign text has nothing to translate`() {
        assertEquals(emptyList<Int>(), TranslationPlan.targets(listOf(vietnamese, vietnamese)))
    }

    @Test
    fun `each translation follows its paragraph and the original stays`() {
        val merged = TranslationPlan.merge(listOf("a", "b", "c"), mapOf(1 to " bản dịch b ", 2 to "  "))
        assertEquals(listOf("a", "b", "bản dịch b", "c"), merged)
    }
}
