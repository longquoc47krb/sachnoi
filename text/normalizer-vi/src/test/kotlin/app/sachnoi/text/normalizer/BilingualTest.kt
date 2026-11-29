package app.sachnoi.text.normalizer

import app.sachnoi.text.normalizer.Bilingual.Side.FOREIGN
import app.sachnoi.text.normalizer.Bilingual.Side.NEUTRAL
import app.sachnoi.text.normalizer.Bilingual.Side.VIETNAMESE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BilingualTest {
    // One page in two columns: Vietnamese on the left, English on the right (reading order).
    private val page =
        listOf(
            "Chương 1",
            "Ngày xưa có một ông vua rất giàu.",
            "Ông có ba người con gái xinh đẹp.",
            "Chapter 1",
            "Once upon a time there was a very rich king.",
            "He had three beautiful daughters.",
        )

    @Test
    fun `paragraphs are told apart by language, headings follow the text after them`() {
        assertEquals(listOf(VIETNAMESE, VIETNAMESE, VIETNAMESE, FOREIGN, FOREIGN, FOREIGN), Bilingual.classify(page))
    }

    @Test
    fun `other languages count as foreign`() {
        assertEquals(FOREIGN, Bilingual.sideOf("Il était une fois un roi très riche qui avait trois filles."))
        assertEquals(FOREIGN, Bilingual.sideOf("从前有一个非常富有的国王。"))
        assertEquals(NEUTRAL, Bilingual.sideOf("Harry Potter"))
    }

    @Test
    fun `a book with a few English quotes is not bilingual`() {
        val sides = List(20) { VIETNAMESE } + FOREIGN
        assertFalse(Bilingual.isBilingual(sides))
        assertTrue(Bilingual.isBilingual(Bilingual.classify(page)))
    }

    @Test
    fun `matching runs are read paragraph by paragraph with their translation`() {
        assertEquals(listOf(0, 1, 3, 4, 2, 5), Bilingual.interleaveOrder(page))
    }

    @Test
    fun `runs that do not match keep their order`() {
        val ps = listOf("Một câu tiếng Việt.", "Hai câu tiếng Việt.", "Ba câu tiếng Việt.") + page.drop(4)
        assertEquals(listOf(0, 1, 2, 3, 4), Bilingual.interleaveOrder(ps))
    }

    @Test
    fun `every paragraph is read exactly once`() {
        val ps = listOf("123") + page + listOf("2024", "Ông vua rất vui.", "The king was happy.", "Harry Potter")
        assertEquals(ps.indices.toList(), Bilingual.interleaveOrder(ps).sorted())
        assertEquals(NEUTRAL, Bilingual.classify(ps).last())
    }
}
