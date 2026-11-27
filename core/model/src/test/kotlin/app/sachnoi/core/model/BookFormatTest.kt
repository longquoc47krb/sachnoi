package app.sachnoi.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookFormatTest {
    @Test
    fun `format is detected from extension case-insensitively`() {
        assertEquals(BookFormat.EPUB, BookFormat.fromFileName("Truyen Kieu.EPUB"))
        assertEquals(BookFormat.MOBI, BookFormat.fromFileName("book.azw3"))
        assertEquals(BookFormat.PDF, BookFormat.fromFileName("a.b.pdf"))
    }

    @Test
    fun `unknown or missing extension returns null`() {
        assertNull(BookFormat.fromFileName("book.cbz"))
        assertNull(BookFormat.fromFileName("README"))
    }
}
