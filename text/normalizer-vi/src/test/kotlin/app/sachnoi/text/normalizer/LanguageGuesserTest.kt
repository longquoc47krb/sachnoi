package app.sachnoi.text.normalizer

import app.sachnoi.text.normalizer.LanguageGuesser.Language.ENGLISH
import app.sachnoi.text.normalizer.LanguageGuesser.Language.UNKNOWN
import app.sachnoi.text.normalizer.LanguageGuesser.Language.VIETNAMESE
import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageGuesserTest {
    private fun g(s: String) = LanguageGuesser.guess(s)

    @Test
    fun `vietnamese sentences`() {
        assertEquals(
            VIETNAMESE,
            g("Kì nghỉ hè vừa đến, anh em bạn học trong trường Đại học về nghỉ hè đã gần hết rồi."),
        )
        assertEquals(VIETNAMESE, g("Đừng ở trần."))
        // Vietnamese with English loanwords stays Vietnamese.
        assertEquals(VIETNAMESE, g("Tôi mở laptop rồi đăng nhập Facebook để xem email."))
        // Without diacritics but short: not enough to call it English.
        assertEquals(UNKNOWN, g("Ha Noi"))
    }

    @Test
    fun `english sentences`() {
        assertEquals(ENGLISH, g("Alice was beginning to get very tired of sitting by her sister on the bank."))
        assertEquals(ENGLISH, g("“And what is the use of a book,” thought Alice."))
        assertEquals(ENGLISH, g("It was the best of times, it was the worst of times."))
    }

    @Test
    fun `other languages and fragments are unknown`() {
        assertEquals(UNKNOWN, g("Pour les Annamites, par un vieux docteur."))
        assertEquals(UNKNOWN, g("CHAPTER I."))
        assertEquals(UNKNOWN, g("1915"))
        assertEquals(UNKNOWN, g("Lewis Carroll"))
    }

    @Test
    fun `unknown sentences inherit the previous language`() {
        val langs =
            LanguageGuesser.assign(
                listOf(
                    "Chương một.",
                    "Alice was beginning to get very tired of sitting by her sister.",
                    "“Oh dear!”",
                    "Cô bé Alice bắt đầu thấy mệt.",
                ),
            )
        assertEquals(listOf(VIETNAMESE, ENGLISH, ENGLISH, VIETNAMESE), langs)
    }
}
