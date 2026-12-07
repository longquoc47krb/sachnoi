package app.sachnoi.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookGenresTest {
    @Test
    fun `a book can have several genres, kept in order without repeats`() {
        assertEquals(listOf("Hồi ký", "Thể thao"), BookGenres.parse("Hồi ký, Thể thao;  hồi ký\n"))
        assertEquals("Hồi ký\nThể thao", BookGenres.store(listOf(" Hồi  ký ", "Thể thao", "HỒI KÝ")))
    }

    @Test
    fun `a genre saved alone reads as a list of one, nothing stored gives none`() {
        assertEquals(listOf("Văn học"), BookGenres.parse("Văn học"))
        assertEquals(emptyList<String>(), BookGenres.parse(null))
        assertNull(BookGenres.store(listOf("", "  ")))
    }

    @Test
    fun `at most five genres of forty characters`() {
        val many = (1..9).map { "Thể loại $it" }
        assertEquals(5, BookGenres.clean(many).size)
        assertEquals(40, BookGenres.clean(listOf("x".repeat(80))).single().length)
    }

    @Test
    fun `union adds new genres after the ones already there`() {
        assertEquals(listOf("Hồi ký", "Thể thao"), BookGenres.union(listOf("Hồi ký"), listOf("hồi ký", "Thể thao")))
    }
}
