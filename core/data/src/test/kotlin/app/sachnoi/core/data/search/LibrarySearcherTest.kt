package app.sachnoi.core.data.search

import org.junit.Assert.assertEquals
import org.junit.Test

class LibrarySearcherTest {
    @Test
    fun `the search matches across a book's sentences in order`() {
        // Same matching the in-book search uses for each book of the library.
        val sentences = listOf("Con mèo ngồi trên mái nhà.", "Trời mưa to.", "Con mèo trắng chạy vào nhà.")
        val hits = sentences.withIndex().filter { TextSearch.indexOf(it.value, "con meo", matchAccents = false) >= 0 }
        assertEquals(listOf(0, 2), hits.map { it.index })
    }
}
