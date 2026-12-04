package app.sachnoi.core.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class ImageAnchorsTest {
    private fun image(
        name: String,
        afterParagraph: Int,
        afterText: String?,
    ) = StoredImage(File(name), afterParagraph, afterText, "")

    private fun names(map: Map<Int, List<StoredImage>>) = map.mapValues { (_, v) -> v.map { it.file.name } }

    private val paragraphs = listOf("Chương một", "Đoạn đầu tiên.", "Đoạn thứ hai.", "Đoạn thứ ba.")

    @Test
    fun `image goes after the paragraph whose text it was anchored to`() {
        val images = listOf(image("a", 3, "Đoạn thứ hai."))
        assertEquals(mapOf(2 to listOf("a")), names(ImageAnchors.resolve(images, paragraphs)))
    }

    @Test
    fun `image at the start goes before the first paragraph`() {
        val images = listOf(image("a", 0, null))
        assertEquals(mapOf(-1 to listOf("a")), names(ImageAnchors.resolve(images, paragraphs)))
    }

    @Test
    fun `an added title line shifts the count but not the match`() {
        // The parser counted from "Đoạn đầu tiên." as paragraph 1; the screen has a title line before it.
        val images = listOf(image("a", 1, "Đoạn đầu tiên."))
        assertEquals(mapOf(1 to listOf("a")), names(ImageAnchors.resolve(images, paragraphs)))
    }

    @Test
    fun `repeated text is told apart by the paragraph count`() {
        val text = listOf("Hết.", "Tiếp.", "Hết.", "Xong.")
        val images = listOf(image("a", 3, "Hết."))
        assertEquals(mapOf(2 to listOf("a")), names(ImageAnchors.resolve(images, text)))
    }

    @Test
    fun `edited text falls back to the count, clamped to the chapter`() {
        val images = listOf(image("a", 2, "Câu đã bị sửa hết"), image("b", 99, "Cũng không còn"))
        assertEquals(mapOf(1 to listOf("a"), 3 to listOf("b")), names(ImageAnchors.resolve(images, paragraphs)))
    }

    @Test
    fun `images keep their reading order`() {
        // The second image matches an earlier paragraph than the first: it is pushed after it.
        val images = listOf(image("a", 3, "Đoạn thứ hai."), image("b", 2, "Đoạn đầu tiên."))
        assertEquals(mapOf(2 to listOf("a", "b")), names(ImageAnchors.resolve(images, paragraphs)))
    }

    @Test
    fun `a chapter of images only keeps them all`() {
        val images = listOf(image("a", 0, null), image("b", 0, null))
        assertEquals(mapOf(-1 to listOf("a", "b")), names(ImageAnchors.resolve(images, emptyList())))
    }

    @Test
    fun `a line inside a paragraph anchors the image after that paragraph`() {
        // A PDF anchors to the last line of a page, which is the middle of a joined paragraph.
        val text = listOf("Mở đầu.", "Đây là một đoạn dài được nối từ nhiều dòng của trang sách, kết thúc ở trang sau.", "Hết.")
        val images = listOf(image("a", 2, "nhiều dòng của trang sách"))
        assertEquals(mapOf(1 to listOf("a")), names(ImageAnchors.resolve(images, text)))
    }
}
