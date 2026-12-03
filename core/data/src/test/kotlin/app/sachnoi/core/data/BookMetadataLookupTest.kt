package app.sachnoi.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookMetadataLookupTest {
    @Test
    fun `Open Library results give title, authors, year and a cover link`() {
        val json =
            """{"docs":[{"title":"Nhà giả kim","author_name":["Paulo Coelho"],"first_publish_year":1988,"cover_i":123},
            {"title":"No cover","author_name":[]}]}"""
        val r = BookMetadataLookup.parseOpenLibrary(json)
        assertEquals(2, r.size)
        assertEquals("Nhà giả kim", r[0].title)
        assertEquals(listOf("Paulo Coelho"), r[0].authors)
        assertEquals("1988", r[0].year)
        assertTrue(r[0].coverUrl!!.contains("/b/id/123-L.jpg"))
        assertNull(r[1].coverUrl)
        assertNull(r[1].year)
    }

    @Test
    fun `Google Books results use https thumbnails and the year of the publish date`() {
        val json =
            """{"items":[{"volumeInfo":{"title":"Đắc nhân tâm","authors":["Dale Carnegie"],"publishedDate":"2016-05-01",
            "imageLinks":{"thumbnail":"http://books.google.com/x?id=1&edge=curl&zoom=1"}}}]}"""
        val r = BookMetadataLookup.parseGoogleBooks(json)
        assertEquals("2016", r[0].year)
        assertEquals("https://books.google.com/x?id=1&zoom=1", r[0].coverUrl)
    }

    @Test
    fun `an answer with nothing in it is an empty list`() {
        assertTrue(BookMetadataLookup.parseOpenLibrary("""{"docs":[]}""").isEmpty())
        assertTrue(BookMetadataLookup.parseGoogleBooks("""{"totalItems":0}""").isEmpty())
    }

    @Test
    fun `the same book from both services is shown once, with the cover`() {
        val a = BookMatch("Nhà Giả Kim", listOf("Paulo Coelho"), "1988", null, "Open Library")
        val b = BookMatch("nhà giả kim", listOf("paulo coelho"), "1988", "https://x/c.jpg", "Google Books")
        val out = BookMetadataLookup.dedupe(listOf(a, b, BookMatch("Khác", emptyList(), null, null, "Open Library")))
        assertEquals(2, out.size)
        assertEquals("https://x/c.jpg", out[0].coverUrl)
    }

    @Test
    fun `the search address carries the title and author`() {
        val url = BookMetadataLookup.openLibraryUrl("Nhà giả kim", "Paulo Coelho")
        assertTrue(url, url.contains("title=Nh%C3%A0+gi%E1%BA%A3+kim") && url.contains("author=Paulo+Coelho"))
    }
}
