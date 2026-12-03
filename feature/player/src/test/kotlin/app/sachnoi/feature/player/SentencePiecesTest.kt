package app.sachnoi.feature.player

import app.sachnoi.text.normalizer.PauseKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SentencePiecesTest {
    private val clause = "Ông lão chậm rãi bước qua cánh đồng lúa chín vàng dưới nắng chiều"

    @Test
    fun `a short sentence is one piece when the reader wants no inner pauses`() {
        val p = SentencePieces.of("$clause, rồi dừng lại.", null)
        assertEquals(1, p.size)
    }

    @Test
    fun `a long sentence is cut at its commas even without inner pauses`() {
        val text = List(4) { clause }.joinToString(", ") + "."
        assertTrue(text.length > SentencePieces.LONG_CHARS)
        val p = SentencePieces.of(text, null)
        assertEquals(4, p.size)
        // The default comma pause between them, none after the last.
        assertEquals(listOf(140, 140, 140, 0), p.map { it.gapMs })
    }

    @Test
    fun `the readers own pauses are used when they asked for them`() {
        val text = "$clause, $clause."
        val p = SentencePieces.of(text) { kind -> if (kind == PauseKind.COMMA) 999 else 1 }
        assertEquals(listOf(999, 0), p.map { it.gapMs })
    }

    @Test
    fun `a piece with no punctuation that is still too long is cut at a space near its middle`() {
        val text = List(80) { "chữ" }.joinToString(" ") + "."
        assertTrue(text.length > SentencePieces.MAX_PIECE_CHARS)
        val p = SentencePieces.of(text, null)
        assertTrue(p.size >= 2)
        assertTrue(p.all { it.text.length <= SentencePieces.MAX_PIECE_CHARS })
        assertEquals(text.replace(".", ""), p.joinToString(" ") { it.text }.replace(".", ""))
        assertEquals(SentencePieces.SOFT_GAP_MS, p.first().gapMs)
    }
}
