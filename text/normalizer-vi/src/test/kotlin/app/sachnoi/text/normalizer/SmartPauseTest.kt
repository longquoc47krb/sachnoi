package app.sachnoi.text.normalizer

import org.junit.Assert.assertEquals
import org.junit.Test

class SmartPauseTest {
    @Test
    fun `pause kind follows the last punctuation, closing quotes ignored`() {
        assertEquals(PauseKind.PERIOD, PauseRules.kindOf("Trời sáng."))
        assertEquals(PauseKind.QUESTION, PauseRules.kindOf("Ai đấy?”"))
        assertEquals(PauseKind.EXCLAMATION, PauseRules.kindOf("Cháu về rồi!"))
        assertEquals(PauseKind.ELLIPSIS, PauseRules.kindOf("Rồi hắn đi..."))
        assertEquals(PauseKind.ELLIPSIS, PauseRules.kindOf("Im lặng…"))
        assertEquals(PauseKind.SEMICOLON, PauseRules.kindOf("bà nhóm lửa;"))
        assertEquals(PauseKind.COLON, PauseRules.kindOf("Bà thì thầm:"))
        assertEquals(PauseKind.COMMA, PauseRules.kindOf("Mùa thu năm ấy,"))
        assertEquals(PauseKind.HEADING, PauseRules.kindOf("Chương 1"))
    }

    @Test
    fun `clauses split at inner punctuation followed by a space`() {
        val c = Clauses.split("Anh đi đâu, về đâu, làm gì; chẳng ai biết cả.")
        assertEquals(listOf("Anh đi đâu,", "về đâu,", "làm gì;", "chẳng ai biết cả."), c.map { it.text })
        assertEquals(listOf(PauseKind.COMMA, PauseKind.COMMA, PauseKind.SEMICOLON, null), c.map { it.pause })
    }

    @Test
    fun `numbers and times are not split`() {
        assertEquals(1, Clauses.split("Giá tăng 2,5% lúc 10:30 sáng nay.").size)
    }

    @Test
    fun `one-word fragments stay with their neighbour`() {
        assertEquals(listOf("Ừ, thì thôi vậy."), Clauses.split("Ừ, thì thôi vậy.").map { it.text })
        assertEquals(listOf("Anh ấy đến, đi."), Clauses.split("Anh ấy đến, đi.").map { it.text })
        assertEquals(listOf("Anh ấy đến,", "rồi đi."), Clauses.split("Anh ấy đến, rồi đi.").map { it.text })
    }

    @Test
    fun `a repeated heading is skipped, the first one read`() {
        val sentences = listOf("CHƯƠNG I", "Gặp gỡ", "Họ gặp nhau ở ga.", "Chương I", "Không ai để ý.")
        assertEquals(setOf(3), RepeatedHeadings.skipped(sentences, bookTitle = null, firstChapter = false))
    }

    @Test
    fun `the book title is skipped outside the first chapter`() {
        val sentences = listOf("Bỉ vỏ", "Chương hai", "Năm Sài Gòn bước vào.")
        assertEquals(setOf(0), RepeatedHeadings.skipped(sentences, "Bỉ Vỏ", firstChapter = false))
        assertEquals(emptySet<Int>(), RepeatedHeadings.skipped(sentences, "Bỉ Vỏ", firstChapter = true))
    }

    @Test
    fun `sentences that end with punctuation are never taken for headings`() {
        val sentences = listOf("Ga đông người.", "Ga đông người.")
        assertEquals(emptySet<Int>(), RepeatedHeadings.skipped(sentences, null, firstChapter = true))
    }
}
