package app.sachnoi.text.normalizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceSplitterTest {
    private val splitter = SentenceSplitter()

    private fun texts(input: String) = splitter.split(input).map { it.text }

    @Test
    fun `splits on sentence terminators`() {
        assertEquals(
            listOf("Gà gáy giục.", "Trời sáng mờ mờ!", "Có ai không?"),
            texts("Gà gáy giục. Trời sáng mờ mờ! Có ai không?"),
        )
    }

    @Test
    fun `offsets point back into the original text`() {
        val input = "  Câu một.  Câu hai.\nCâu ba."
        for (s in splitter.split(input)) {
            assertEquals(s.text, input.substring(s.start, s.end))
        }
    }

    @Test
    fun `never crosses a line break and skips empty lines`() {
        assertEquals(listOf("Chương I", "Bắt đầu từ gà gáy."), texts("Chương I\n\n\nBắt đầu từ gà gáy.\n"))
    }

    @Test
    fun `title abbreviations do not end a sentence`() {
        assertEquals(
            listOf("GS. Minh và Ô. Ba đến TP. Huế.", "Họ ở lại."),
            texts("GS. Minh và Ô. Ba đến TP. Huế. Họ ở lại."),
        )
    }

    @Test
    fun `numbers dates and inner abbreviations stay together`() {
        val input = "Tối ngày 27/11/2026, đúng 20h30, tàu đi TP.HCM. Vé giá 1.250.000 đ, tức 3,5 tháng lương."
        assertEquals(
            listOf("Tối ngày 27/11/2026, đúng 20h30, tàu đi TP.HCM.", "Vé giá 1.250.000 đ, tức 3,5 tháng lương."),
            texts(input),
        )
    }

    @Test
    fun `segment continuing in lower case is merged`() {
        assertEquals(
            listOf("Mua quà, sửa nhà, v.v. và còn dư tiền.", "Hết."),
            texts("Mua quà, sửa nhà, v.v. và còn dư tiền. Hết."),
        )
    }

    @Test
    fun `v v at end of sentence still ends it`() {
        assertEquals(listOf("Mua quà, sửa nhà, v.v.", "Gần nửa đêm."), texts("Mua quà, sửa nhà, v.v. Gần nửa đêm."))
    }

    @Test
    fun `quoted speech keeps closing quote`() {
        assertEquals(
            listOf("“Mẹ ơi, tàu có nhanh không?”", "Người mẹ lắc đầu."),
            texts("“Mẹ ơi, tàu có nhanh không?” Người mẹ lắc đầu."),
        )
    }

    @Test
    fun `long sentence is cut at punctuation within the limit`() {
        val clause = "một mệnh đề khá dài để kiểm tra việc cắt câu"
        val input = List(12) { clause }.joinToString(", ") + "."
        val result = SentenceSplitter(maxLength = 120).split(input)
        assertTrue(result.size > 1)
        result.forEach { assertTrue("too long: ${it.text.length}", it.text.length <= 120) }
        result.dropLast(1).forEach { assertTrue(it.text.endsWith(",")) }
        assertEquals(input.replace(" ", ""), result.joinToString("") { it.text }.replace(" ", ""))
    }

    @Test
    fun `punctuation only segments are dropped`() {
        assertEquals(listOf("Hết chương."), texts("Hết chương.\n* * *\n—"))
    }

    @Test
    fun `numbered list items stay with their own number`() {
        assertEquals(
            listOf("1. Rửa sạch rau.", "2. Luộc trứng trong 10 phút.", "3. Bày ra đĩa và dùng nóng."),
            texts("1. Rửa sạch rau. 2. Luộc trứng trong 10 phút. 3. Bày ra đĩa và dùng nóng."),
        )
    }

    @Test
    fun `numbered list one item per line is not split after the number`() {
        assertEquals(
            listOf("1. Rửa sạch rau.", "2) Luộc trứng.", "10. Dọn bếp."),
            texts("1. Rửa sạch rau.\n2) Luộc trứng.\n10. Dọn bếp."),
        )
    }

    @Test
    fun `a number ending a sentence still ends it`() {
        assertEquals(listOf("Anh sinh năm 1990.", "Em sinh năm 1992."), texts("Anh sinh năm 1990. Em sinh năm 1992."))
        assertEquals(listOf("Tôi chọn số 7.", "Còn bạn?"), texts("Tôi chọn số 7. Còn bạn?"))
    }
}
