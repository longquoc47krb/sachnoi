package app.sachnoi.feature.reader.quote

import app.sachnoi.core.model.Quote
import app.sachnoi.core.model.QuoteStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class QuoteFilterTest {
    private fun quote(
        id: String,
        content: String,
        book: String = "Nhà giả kim",
        author: String = "Paulo Coelho",
        collection: String = "",
        favorite: Boolean = false,
    ) = Quote(id, "b", book, author, 0, "", 0, content, "elegant", QuoteStyle(), collection, favorite, 0)

    private val all =
        listOf(
            quote("1", "Khi bạn muốn một điều gì đó"),
            quote("2", "Hạnh phúc là hành trình", book = "Đắc nhân tâm", author = "Dale Carnegie", favorite = true),
            quote("3", "Sống là để yêu thương", collection = "Cuộc sống"),
        )

    @Test
    fun `search matches text, book, author and collection without case or accents mattering for case`() {
        assertEquals(listOf("2"), all.filtered(QuoteFilter(query = "HÀNH TRÌNH")).map { it.id })
        assertEquals(listOf("2"), all.filtered(QuoteFilter(query = "carnegie")).map { it.id })
        assertEquals(listOf("3"), all.filtered(QuoteFilter(query = "cuộc sống")).map { it.id })
    }

    @Test
    fun `filters combine`() {
        assertEquals(listOf("2"), all.filtered(QuoteFilter(favoritesOnly = true)).map { it.id })
        assertEquals(listOf("1", "3"), all.filtered(QuoteFilter(book = "Nhà giả kim")).map { it.id })
        assertEquals(
            listOf("3"),
            all.filtered(QuoteFilter(book = "Nhà giả kim", collection = "Cuộc sống")).map { it.id },
        )
        assertEquals(3, all.filtered(QuoteFilter()).size)
    }
}
