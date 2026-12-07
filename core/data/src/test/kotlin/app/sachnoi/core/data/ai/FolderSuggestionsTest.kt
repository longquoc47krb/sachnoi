package app.sachnoi.core.data.ai

import app.sachnoi.core.model.BookFolder
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderSuggestionsTest {
    private val ids = listOf("a", "b", "c", "d", "e")

    private fun parse(
        json: String,
        existing: List<BookFolder> = emptyList(),
    ) = FolderSuggestions.parse(JSONObject(json), ids, existing)

    @Test
    fun `numbers become book ids, unknown numbers and repeats are ignored`() {
        val out = parse("""{"collections":[{"name":"Đầu tư","books":[1,3,3,9,0]}, {"name":"Tiểu thuyết","books":[2,4,5]}]}""")
        assertEquals(listOf("Tiểu thuyết", "Đầu tư"), out.map { it.name })
        assertEquals(listOf("a", "c"), out.first { it.name == "Đầu tư" }.bookIds)
    }

    @Test
    fun `a collection of one book is dropped, unless it adds to an existing folder`() {
        val existing = listOf(BookFolder(7, "Thể thao", 0, emptyList()))
        val out = parse("""{"collections":[{"name":"Lẻ loi","books":[1]},{"name":"thể thao","books":[2]}]}""", existing)
        assertEquals(1, out.size)
        assertEquals("Thể thao", out[0].name)
        assertEquals(7L, out[0].existingId)
    }

    @Test
    fun `names that differ by case or accents are one collection`() {
        val out = parse("""{"collections":[{"name":"Đầu tư","books":[1,2]},{"name":"DAU TU","books":[2,3]}]}""")
        assertEquals(1, out.size)
        assertEquals(listOf("a", "b", "c"), out[0].bookIds)
    }

    @Test
    fun `a malformed answer gives nothing`() {
        assertEquals(emptyList<SuggestedFolder>(), parse("""{"collections":"none"}"""))
        assertEquals(emptyList<SuggestedFolder>(), parse("""{}"""))
        assertNull(parse("""{"collections":[{"name":"","books":[1,2]}]}""").firstOrNull())
    }

    @Test
    fun `the prompt names the genres the reader asked for`() {
        listOf("Văn học", "Tài chính", "Tâm lý", "Hồi ký", "Thể thao").forEach {
            assertTrue(it, it in FolderSuggestions.SYSTEM_PROMPT)
        }
    }

    @Test
    fun `a folder name is a genre when it is one of the genres, whatever its case or accents`() {
        assertEquals("Tài chính", FolderSuggestions.genreOf("tai chinh"))
        assertEquals("Văn học", FolderSuggestions.genreOf(" VĂN HỌC "))
        assertNull(FolderSuggestions.genreOf("Sách hay của tôi"))
    }
}
