package app.sachnoi.core.data.search

import org.junit.Assert.assertEquals
import org.junit.Test

class TextSearchTest {
    @Test
    fun `folding keeps one character per character`() {
        val s = "Tìm kiếm Đường Nguyễn ơ ư"
        assertEquals(s.length, TextSearch.fold(s).length)
        assertEquals("tim kiem duong nguyen o u", TextSearch.fold(s))
    }

    @Test
    fun `without accents the search ignores diacritics and case`() {
        assertEquals(7, TextSearch.indexOf("Anh ấy tìm kiếm", "TIM KIEM", matchAccents = false))
        assertEquals(-1, TextSearch.indexOf("Anh ấy tìm kiếm", "tim kiem", matchAccents = true))
    }

    @Test
    fun `with accents only the exact letters match`() {
        assertEquals(7, TextSearch.indexOf("Anh ấy tìm kiếm", "tìm", matchAccents = true))
        assertEquals(-1, TextSearch.indexOf("Anh ấy tim kiem", "tìm", matchAccents = true))
    }

    @Test
    fun `the position found is the position in the original text`() {
        val text = "Đường đến trường"
        val at = TextSearch.indexOf(text, "truong", matchAccents = false)
        assertEquals("trường", text.substring(at, at + 6))
    }
}
