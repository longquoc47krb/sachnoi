package app.sachnoi.parser.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfLayoutTest {
    /** A line of evenly spaced glyphs; [gaps] inserts extra space before the given char indexes. */
    private fun line(
        text: String,
        x: Float,
        y: Float,
        size: Float = 10f,
        endsParagraph: Boolean = false,
        raised: Set<Int> = emptySet(),
        gaps: Map<Int, Float> = emptyMap(),
    ): LayoutLine {
        var cx = x
        val glyphs =
            text.mapIndexed { i, c ->
                cx += gaps[i] ?: 0f
                val s = if (i in raised) size * 0.6f else size
                val g = LayoutGlyph(c.toString(), cx, cx + s * 0.5f, if (i in raised) y - size * 0.4f else y, s)
                cx += s * 0.5f
                g
            }
        return LayoutLine(listOf(LayoutWord(text, glyphs)), endsParagraph)
    }

    private fun page(vararg lines: LayoutLine) = LayoutPage(600f, 800f, lines.toList())

    private fun paragraphs(text: String) = PdfTextCleaner.clean(listOf(text)).lines()

    @Test
    fun `superscript note markers are removed`() {
        val t =
            PdfLayout.text(
                page(line("Nguyễn Văn A1,2 và B3", 50f, 100f, raised = setOf(12, 13, 14, 20), endsParagraph = true)),
            )
        assertEquals(listOf("Nguyễn Văn A và B"), paragraphs(t))
    }

    @Test
    fun `footnote block is dropped and the paragraph continues`() {
        val t =
            PdfLayout.text(
                page(
                    line("Đây là một câu rất dài mà chưa kết thúc ở", 50f, 400f),
                    line("* Chú thích ở cuối trang, chữ nhỏ.", 50f, 700f, size = 8f, endsParagraph = true),
                    line("dòng tiếp theo nằm ở cột bên kia.", 320f, 100f, endsParagraph = true),
                ),
                bodySize = 10f,
            )
        assertEquals(
            listOf("Đây là một câu rất dài mà chưa kết thúc ở dòng tiếp theo nằm ở cột bên kia."),
            paragraphs(t),
        )
    }

    @Test
    fun `table rows and their small headings are dropped`() {
        val cells = mapOf(6 to 40f, 11 to 40f)
        val t =
            PdfLayout.text(
                page(
                    line("Văn bản trước bảng.", 50f, 100f, endsParagraph = true),
                    line("Nhóm", 50f, 120f, size = 7f),
                    line("Tuổi  12   34   56", 50f, 130f, size = 7f, gaps = cells),
                    line("Giới  78   90   11", 50f, 140f, size = 7f, gaps = cells),
                    line("Văn bản sau bảng.", 50f, 170f, endsParagraph = true),
                ),
                bodySize = 10f,
            )
        assertEquals(listOf("Văn bản trước bảng.", "Văn bản sau bảng."), paragraphs(t))
    }

    @Test
    fun `figure captions are dropped`() {
        val t =
            PdfLayout.text(
                page(
                    line("Hình 3. Biểu đồ số ca bệnh", 50f, 300f, endsParagraph = true),
                    line("Nội dung chính.", 50f, 330f, endsParagraph = true),
                ),
            )
        assertEquals(listOf("Nội dung chính."), paragraphs(t))
    }

    @Test
    fun `interleaved columns are put back in reading order`() {
        val lines = ArrayList<LayoutLine>()
        for (i in 0 until 6) {
            lines += line("trái $i", 50f, 100f + i * 14, endsParagraph = i == 5)
            lines += line("phải $i", 330f, 100f + i * 14, endsParagraph = i == 5)
        }
        val t = PdfLayout.text(LayoutPage(600f, 800f, lines))
        val order = t.lines().filter { it.startsWith("trái") || it.startsWith("phải") }
        assertEquals((0 until 6).map { "trái $it" } + (0 until 6).map { "phải $it" }, order)
    }

    @Test
    fun `ordinary prose is untouched`() {
        val t =
            PdfLayout.text(
                page(
                    line("- Tôi chẳng nghĩ lại, nghĩ đi gì cả!", 50f, 100f, endsParagraph = true),
                    line("Người ấy lại vác bừa, đưa trâu trở lại", 50f, 120f),
                    line("chỗ cũ với cái sắc mặt thìu thịu.", 50f, 134f, endsParagraph = true),
                ),
            )
        val p = paragraphs(t)
        assertEquals(2, p.size)
        assertTrue(p[1].endsWith("thìu thịu."))
        assertFalse(t.contains("*"))
    }
}
