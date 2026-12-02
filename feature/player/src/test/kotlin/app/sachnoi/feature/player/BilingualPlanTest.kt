package app.sachnoi.feature.player

import app.sachnoi.core.model.BilingualMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BilingualPlanTest {
    private val english = "The quick brown fox jumps over the lazy dog while the sun is shining brightly today."
    private val vietnamese =
        "Con cáo nâu nhanh nhẹn nhảy qua con chó lười biếng trong khi mặt trời đang chiếu sáng rực rỡ."

    // One sentence per paragraph.
    private fun plan(
        paragraphs: List<String>,
        mode: BilingualMode,
    ) = BilingualPlan.of(paragraphs, paragraphs.indices.toList(), mode)

    @Test
    fun `only Vietnamese skips a single English paragraph in front of the Vietnamese`() {
        val p = plan(listOf(english, vietnamese, vietnamese), BilingualMode.VIETNAMESE)
        assertEquals(setOf(0), p.skip)
        assertEquals(setOf(0), p.skippedParagraphs)
    }

    @Test
    fun `only Vietnamese skips a translated paragraph's original`() {
        val p = plan(listOf(english, vietnamese), BilingualMode.VIETNAMESE)
        assertEquals(setOf(0), p.skip)
    }

    @Test
    fun `a chapter with no Vietnamese is read whole`() {
        assertTrue(plan(listOf(english, english), BilingualMode.VIETNAMESE).skip.isEmpty())
    }

    @Test
    fun `foreign only stays strict about a single English quote`() {
        assertTrue(plan(listOf(vietnamese, vietnamese, english), BilingualMode.FOREIGN).skip.isEmpty())
    }
}
