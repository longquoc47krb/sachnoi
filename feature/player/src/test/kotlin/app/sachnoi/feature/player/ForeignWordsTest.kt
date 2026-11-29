package app.sachnoi.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForeignWordsTest {
    private val chapters =
        sequenceOf(
            "Harry Potter bước vào lớp. Thầy dạy machine learning bằng Python.",
            "Harry Potter mỉm cười. Cơ quan NASA vừa phóng tàu, còn Harry Potter thì ngủ.",
        )

    @Test
    fun `foreign phrases and acronyms are found, most frequent first`() {
        val terms = ForeignWords.scan(chapters)
        assertEquals("Harry Potter", terms.first().term)
        assertEquals(3, terms.first().count)
        val names = terms.map { it.term }
        assertTrue(names.containsAll(listOf("machine learning", "Python", "NASA")))
        // Vietnamese words are never taken for foreign ones.
        assertFalse(names.any { it.equals("lớp", true) || it.equals("ngủ", true) })
    }

    @Test
    fun `vietnamese abbreviations are found and read as their meaning`() {
        val terms = ForeignWords.scan(sequenceOf("HLV của CLB đã gặp HĐND tỉnh và đội HLV khác."))
        val names = terms.map { it.term }
        assertTrue(names.containsAll(listOf("HLV", "CLB", "HĐND")))
        assertEquals(2, terms.first { it.term == "HLV" }.count)
        assertEquals("huấn luyện viên", ForeignWords.autoReading("HLV"))
        assertEquals("câu lạc bộ", ForeignWords.autoReading("CLB"))
    }

    @Test
    fun `each term keeps a sentence it appears in`() {
        val python = ForeignWords.scan(chapters).first { it.term == "Python" }
        assertEquals("Thầy dạy machine learning bằng Python.", python.example)
    }
}
