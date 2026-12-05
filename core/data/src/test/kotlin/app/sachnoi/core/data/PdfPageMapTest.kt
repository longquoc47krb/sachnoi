package app.sachnoi.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfPageMapTest {
    private val sentences =
        listOf(
            "Trời trở lạnh vào cuối thu.", // 0  page 0
            "Chị Lan ra chợ mua cá và rau.", // 1
            "Gió heo may thổi qua hàng cây.", // 2  page 1
            "Bà ngồi đan len bên hiên nhà.", // 3
            "Ngày xưa con đường này rộn tiếng cười.", // 4 page 2
            "Bây giờ chỉ còn tiếng lá xào xạc.", // 5
        )
    private val paragraphs = listOf(0, 2, 4)

    @Test
    fun `pages are placed by their first lines`() {
        val pages =
            listOf(
                listOf("Tắt đèn - Ngô Tất Tố", "Trời trở lạnh vào cuối thu."), // running head first
                listOf("Gió heo may thổi qua hàng cây."),
                listOf("Ngày xưa con đường này rộn tiếng cười."),
            )
        assertEquals(listOf(0, 2, 4), PdfPageMap.starts(pages, sentences, paragraphs))
    }

    @Test
    fun `a page without text is spread between its neighbours`() {
        val pages =
            listOf(
                listOf("Trời trở lạnh vào cuối thu."),
                emptyList(), // a picture or scan
                listOf("Ngày xưa con đường này rộn tiếng cười."),
            )
        val starts = PdfPageMap.starts(pages, sentences, paragraphs)
        assertEquals(0, starts[0])
        assertEquals(4, starts[2])
        // Strictly between the two it lies on.
        assert(starts[1] in 0..4) { "was ${starts[1]}" }
    }

    @Test
    fun `a book without any text layer is spread evenly`() {
        val pages = List(3) { emptyList<String>() }
        val starts = PdfPageMap.starts(pages, sentences, paragraphs)
        assertEquals(3, starts.size)
        assertEquals(0, starts.first())
        assertEquals(starts.sorted(), starts)
    }

    @Test
    fun `starts never decrease and stay inside the chapter`() {
        val pages = listOf(listOf("Ngày xưa con đường này rộn tiếng cười."), listOf("Trời trở lạnh vào cuối thu."))
        val starts = PdfPageMap.starts(pages, sentences, paragraphs)
        assertEquals(starts.sorted(), starts)
        assert(starts.all { it in sentences.indices })
    }

    @Test
    fun `pageOf finds the page a sentence is read from`() {
        val chapter = PdfChapterPages(firstPage = 10, startSentences = listOf(0, 2, 4))
        assertEquals(0, chapter.pageOf(1))
        assertEquals(1, chapter.pageOf(2))
        assertEquals(2, chapter.pageOf(5))
    }

    @Test
    fun `empty chapter gives pages at zero`() {
        assertEquals(listOf(0, 0), PdfPageMap.starts(listOf(emptyList(), emptyList()), emptyList(), emptyList()))
    }
}
