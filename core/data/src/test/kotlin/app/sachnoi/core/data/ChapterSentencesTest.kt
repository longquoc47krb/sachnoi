package app.sachnoi.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ChapterSentencesTest {
    // Paragraphs: [0,1,2] [3] [4,5]
    private val chapter = ChapterSentences(List(6) { "s$it" }, listOf(0, 3, 4))

    @Test
    fun `paragraph of each sentence`() {
        assertEquals(listOf(0, 0, 0, 1, 2, 2), (0..5).map(chapter::paragraphOf))
        assertEquals(-1, chapter.paragraphOf(6))
        assertEquals(-1, chapter.paragraphOf(-1))
    }

    @Test
    fun `paragraph ranges cover all sentences`() {
        assertEquals(listOf(0..2, 3..3, 4..5), (0 until chapter.paragraphCount).map(chapter::paragraphRange))
    }
}
