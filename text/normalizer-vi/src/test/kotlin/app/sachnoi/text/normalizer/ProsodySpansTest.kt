package app.sachnoi.text.normalizer

import app.sachnoi.text.normalizer.ProsodySpan.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProsodySpansTest {
    private fun spans(
        s: String,
        dialogue: Boolean = false,
    ) = ProsodySpans.of(s, dialogue)

    private fun kinds(
        s: String,
        dialogue: Boolean = false,
    ) = spans(s, dialogue).map { it.kind }

    @Test
    fun `the text is never changed`() {
        val samples =
            listOf(
                "Trời đã tối, gió lạnh thổi qua hàng cây; con đường vắng tanh.",
                "Anh dừng lại, hỏi: “Có ai ở đó không?” Không ai trả lời!",
                "Chỉ có tiếng lá rơi… và bước chân của chính anh.",
                "Hà Nội (thủ đô của Việt Nam) rất đẹp – nhất là mùa thu – theo tôi nghĩ.",
                "– Cháu đây ạ! – thằng bé reo lên.",
                "“Mẹ ơi,” nó khóc nức nở.",
                "Tôi KHÔNG đi đâu hết, nghe rõ chưa.",
                "Anh… anh xin lỗi......... em nhé.",
            )
        for (s in samples) {
            for (d in listOf(false, true)) {
                assertEquals(s, spans(s, d).joinToString("") { it.text })
            }
        }
    }

    @Test
    fun `plain sentence is one span`() {
        assertEquals(1, spans("Trời đã tối và con đường vắng tanh.").size)
    }

    @Test
    fun `quotes are told apart by context`() {
        // Speech after a colon.
        assertEquals(Kind.DIALOGUE, spans("Bà thì thầm: “Vào đi con, khẽ thôi kẻo em thức.”")[1].kind)
        // A thought.
        assertEquals(Kind.THOUGHT, spans("Anh nghĩ thầm: “Chắc mình nhầm rồi.”")[1].kind)
        assertEquals(Kind.THOUGHT, spans("Cô ngồi lặng và “Sao mình lại khóc” cô tự nhủ.")[1].kind)
        // A term.
        val term = spans("Người ta gọi đó là “nghiệp” trong nhà Phật.")
        assertEquals(Kind.EMPHASIS, term[1].kind)
        assertEquals("“nghiệp”", term[1].text)
        // A citation.
        assertEquals(Kind.QUOTE, spans("Ca dao có câu “Một cây làm chẳng nên non” từ xưa.")[1].kind)
    }

    @Test
    fun `speech that opens the sentence is followed by a tag`() {
        val s = spans("“Mẹ ơi,” nó khóc nức nở.", dialogue = true)
        assertEquals(listOf(Kind.DIALOGUE, Kind.TAG), s.map { it.kind })
        // The speech is already read as speech: not stacked on top.
        assertEquals(1f, s[0].speed, 1e-6f)
        assertTrue(s[1].volume < 1f)
    }

    @Test
    fun `dialogue dash tag is narration again`() {
        val s = spans("– Cháu đây ạ! – thằng bé reo lên.", dialogue = true)
        assertEquals(Kind.TAG, s.last().kind)
        assertTrue(s.last().text.contains("thằng bé reo lên"))
    }

    @Test
    fun `parenthesis and paired dashes are asides`() {
        val p = spans("Hà Nội (thủ đô của Việt Nam) rất đẹp.")
        assertEquals(listOf(Kind.PLAIN, Kind.ASIDE, Kind.PLAIN), p.map { it.kind })
        assertTrue(p[1].volume < 1f && p[1].pitch < 1f)
        val d = spans("Anh ấy – người bạn cũ của tôi – đã về.")
        assertEquals(Kind.ASIDE, d[1].kind)
        // A year in brackets is a lighter aside than a clause.
        assertTrue(spans("Ông sinh năm 1950 (Hà Nội) tại làng.")[1].volume > p[1].volume)
    }

    @Test
    fun `ellipsis inside a sentence pauses by its length and context`() {
        val short = spans("Chỉ có tiếng lá rơi… và bước chân của chính anh.")
        assertEquals(2, short.size)
        assertTrue(short[0].pauseAfterMs in 350..600)
        assertTrue(short[0].speed < 1f)
        val long = spans("Chỉ có tiếng lá rơi...... và bước chân của chính anh.")
        assertTrue(long[0].pauseAfterMs > short[0].pauseAfterMs)
        // Stutter: a fragment of one word.
        assertEquals(350, spans("Anh… anh xin lỗi em nhé.")[0].pauseAfterMs)
        // At the end of the sentence the sentence's own pause applies.
        assertEquals(1, spans("Rồi im lặng…").size)
    }

    @Test
    fun `a single dash breaks the rhythm`() {
        val s = spans("Cô ấy đã đến – và mọi thứ thay đổi.")
        assertEquals(2, s.size)
        assertTrue(s[0].pauseAfterMs > 0)
        // A hyphenated word is not a break.
        assertEquals(1, spans("Ông đến từ Thừa-Thiên rất sớm.").size)
    }

    @Test
    fun `stressed capitals`() {
        val s = spans("Tôi KHÔNG đi đâu hết, nghe rõ chưa.")
        assertEquals("KHÔNG", s.first { it.kind == Kind.EMPHASIS }.text.trim())
        // Acronyms without a vowel are left alone.
        assertEquals(1, spans("Ông làm việc ở TPHCM từ rất lâu rồi.").size)
    }

    @Test
    fun `scaled by expressiveness`() {
        val e = spans("Tôi KHÔNG đi đâu hết, nghe rõ chưa.").first { it.kind == Kind.EMPHASIS }
        assertEquals(1f, e.scaled(0f).volume, 1e-6f)
        assertTrue(e.scaled(2f).volume > e.volume)
    }

    @Test
    fun `analyzer returns spans per sentence`() {
        val r = ProsodyAnalyzer.spans(listOf("“Tôi biết.", "Tôi biết cả.” nó nói.", "Hết."))
        assertEquals(3, r.size)
        assertEquals(listOf(Kind.DIALOGUE, Kind.TAG), r[1].map { it.kind })
    }
}
