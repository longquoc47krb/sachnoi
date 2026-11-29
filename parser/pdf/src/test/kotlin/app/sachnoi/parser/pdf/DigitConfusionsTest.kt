package app.sachnoi.parser.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

class DigitConfusionsTest {
    @Test
    fun `letters read for digits inside numbers are fixed`() {
        assertEquals("Giá 1000 đồng.", DigitConfusions.fix("Giá 1ooo đồng."))
        assertEquals("1.000.000", DigitConfusions.fix("1.ooo.ooo"))
        assertEquals("năm 2019,", DigitConfusions.fix("năm 2O19,"))
        assertEquals("năm 1995", DigitConfusions.fix("năm l995"))
        assertEquals("trang 101", DigitConfusions.fix("trang 1o1"))
        assertEquals("(1945)", DigitConfusions.fix("(l945)"))
    }

    @Test
    fun `words, units and codes are left alone`() {
        val text = "Ông lão lội qua 3l nước, xem Iphone 15 và COVID-19 lúc 10h30; lol ok 2nd."
        assertEquals(text, DigitConfusions.fix(text))
    }
}
