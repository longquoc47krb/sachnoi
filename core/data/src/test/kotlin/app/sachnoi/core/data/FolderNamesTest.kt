package app.sachnoi.core.data

import app.sachnoi.core.model.BookFolder
import app.sachnoi.core.model.FolderSort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FolderNamesTest {
    private val existing = listOf(1L to "Truyện ngắn", 2L to "Kinh tế")

    @Test
    fun `names are cleaned and checked`() {
        assertEquals("Sách hay", FolderNames.clean("  Sách   hay \n"))
        assertNotNull(FolderNames.problem("", existing))
        assertNotNull(FolderNames.problem("a".repeat(FolderNames.MAX_CHARS + 1), existing))
        // Same name ignoring case is taken; another accent is another word.
        assertNotNull(FolderNames.problem("truyện ngắn", existing))
        assertNull(FolderNames.problem("Truyen ngan", existing))
        // Renaming a folder to its own name (other case) is fine.
        assertNull(FolderNames.problem("TRUYỆN NGẮN", existing, exceptId = 1))
        assertNull(FolderNames.problem("Lịch sử", existing))
    }

    @Test
    fun `folders sort by Vietnamese name, newest, or size`() {
        val folders =
            listOf(
                BookFolder(1, "Đời sống", 300, listOf("a")),
                BookFolder(2, "Am nhạc", 100, listOf("a", "b", "c")),
                BookFolder(3, "Dã sử", 200, listOf("a", "b", "c")),
            )
        // "D" before "Đ" in Vietnamese order.
        assertEquals(
            listOf("Am nhạc", "Dã sử", "Đời sống"),
            FolderNames.sorted(folders, FolderSort.NAME).map { it.name },
        )
        assertEquals(listOf(1L, 3L, 2L), FolderNames.sorted(folders, FolderSort.CREATED).map { it.id })
        // Same size: by name.
        assertEquals(listOf(2L, 3L, 1L), FolderNames.sorted(folders, FolderSort.COUNT).map { it.id })
    }
}
