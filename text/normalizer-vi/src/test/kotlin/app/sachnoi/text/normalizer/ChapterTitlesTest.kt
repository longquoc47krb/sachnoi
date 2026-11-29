package app.sachnoi.text.normalizer

import org.junit.Assert.assertEquals
import org.junit.Test

class ChapterTitlesTest {
    @Test
    fun `a title glued to the first paragraph gets its own line`() {
        assertEquals(
            "CHƯƠNG II: BÓNG ĐÁ\nTrong suốt mùa giải, cuộc sống của tôi khá bình lặng.",
            ChapterTitles.separate(
                "CHƯƠNG II: BÓNG ĐÁ Trong suốt mùa giải, cuộc sống của tôi khá bình lặng.",
                "Chương II: Bóng đá",
            ),
        )
    }

    @Test
    fun `a title repeated at the start of the next paragraph loses the copy`() {
        assertEquals(
            "Chương 1. Gặp gỡ\nHọ gặp nhau ở ga.",
            ChapterTitles.separate("Chương 1. Gặp gỡ\nChương 1 - Gặp gỡ Họ gặp nhau ở ga.", "Chương 1: Gặp gỡ"),
        )
        assertEquals("Chương 1\nHọ gặp nhau.", ChapterTitles.separate("Chương 1\nCHƯƠNG 1\nHọ gặp nhau.", "Chương 1"))
    }

    @Test
    fun `text is left alone when the title is not at the start`() {
        val text = "Chương 10\nNội dung."
        assertEquals(text, ChapterTitles.separate(text, "Chương 1"))
        assertEquals("Họ nói về Chương 1.", ChapterTitles.separate("Họ nói về Chương 1.", "Chương 1"))
        assertEquals("Phần 3 của câu chuyện.", ChapterTitles.separate("Phần 3 của câu chuyện.", "Phần 3"))
        assertEquals("Chương 1\nNội dung.", ChapterTitles.separate("Chương 1\nNội dung.", null))
    }
}
