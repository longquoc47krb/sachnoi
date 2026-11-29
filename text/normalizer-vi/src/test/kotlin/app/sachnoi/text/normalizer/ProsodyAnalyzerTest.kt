package app.sachnoi.text.normalizer

import app.sachnoi.text.normalizer.ProsodyStyle.Label
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProsodyAnalyzerTest {
    private fun labels(vararg sentences: String) = ProsodyAnalyzer.analyze(sentences.toList()).map { it.label }

    @Test
    fun `punctuation drives the basic styles`() {
        assertEquals(
            listOf(Label.NARRATION, Label.QUESTION, Label.EXCLAMATION, Label.SUSPENSE, Label.HEADING),
            labels("Trời đã tối.", "Anh đi đâu thế?", "Nhanh lên!", "Rồi im lặng…", "Chương một"),
        )
    }

    @Test
    fun `dialogue by quotes and dashes`() {
        assertEquals(
            listOf(Label.DIALOGUE, Label.NARRATION, Label.DIALOGUE),
            labels("“Chúng ta về thôi.”", "Cô đứng dậy.", "- Được, tôi về."),
        )
        // A quotation spanning two sentences stays dialogue.
        assertEquals(
            listOf(Label.DIALOGUE, Label.DIALOGUE, Label.NARRATION),
            labels("“Tôi biết.", "Tôi biết cả.”", "Nó nói vậy."),
        )
    }

    @Test
    fun `emotion words in the sentence or the tag after the line`() {
        assertEquals(Label.ANGRY, labels("– Đi ngay!", "– ông quát.")[0])
        assertEquals(Label.WHISPER, labels("Cô thì thầm vào tai tôi điều gì đó.")[0])
        assertEquals(Label.SAD, labels("“Mẹ ơi,” nó khóc nức nở.")[0])
        assertEquals(Label.HAPPY, labels("Cả nhà cười vang.")[0])
        // "cười" inside another word does not count.
        assertEquals(Label.NARRATION, labels("Ông ta mỉm người.")[0])
    }

    @Test
    fun `intensity scales the deviation from neutral`() {
        val angry = ProsodyAnalyzer.style(Label.ANGRY)
        assertEquals(1f, angry.scaled(0f).speed, 1e-6f)
        assertEquals(angry.speed, angry.scaled(1f).speed, 1e-6f)
        assertTrue(angry.scaled(1.5f).volume > angry.volume)
    }
}
