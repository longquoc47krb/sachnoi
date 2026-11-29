package app.sachnoi.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookTitleTest {
    private val id = "4f6b539d-500d-4565-ac72-504f817e10d8"

    @Test
    fun `metadata title wins when usable`() {
        assertEquals("Cha Giàu Cha Nghèo", BookTitle.choose("Cha Giàu Cha Nghèo", id, "abc.pdf"))
    }

    @Test
    fun `internal id falls back to picked file name`() {
        assertEquals("Nhà giả kim", BookTitle.choose(id, id, "Nhà_giả_kim.pdf"))
        assertEquals("Nhà giả kim", BookTitle.choose("", id, "Nhà giả kim.pdf"))
    }

    @Test
    fun `junk pdf titles fall back`() {
        assertEquals("Đắc nhân tâm", BookTitle.choose("Untitled", id, "Đắc nhân tâm.pdf"))
        assertEquals("Đắc nhân tâm", BookTitle.choose("Document1", id, "Đắc nhân tâm.pdf"))
        assertEquals("Đắc nhân tâm", BookTitle.choose("12345", id, "Đắc nhân tâm.pdf"))
    }

    @Test
    fun `office prefix and extension are stripped`() {
        assertEquals("Truyện Kiều", BookTitle.choose("Microsoft Word - Truyện Kiều.docx", id, "x.pdf"))
    }

    @Test
    fun `content uri names and missing names`() {
        assertEquals("Sách không tên", BookTitle.choose("", id, "document:12345"))
        assertEquals("Sách không tên", BookTitle.choose("", id, null))
        assertEquals("Sách không tên", BookTitle.choose("", id, "$id.pdf"))
    }

    @Test
    fun `unusable detection`() {
        assertTrue(BookTitle.isUnusable(id))
        assertTrue(BookTitle.isUnusable(" "))
        assertFalse(BookTitle.isUnusable("Tắt đèn"))
    }
}
