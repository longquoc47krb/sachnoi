package app.sachnoi.core.data.spellcheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpellProgressCodecTest {
    private val paragraphs =
        listOf("Nguời thứ nhất.", "Đoạn hai đươc soát.", "Đoạn ba chưa soát.", "Đoạn bốn chưa soát.")
    private val fix = SpellFix(0, "Nguời", "Người", SpellFixKind.TEXT, "thiếu dấu")

    @Test
    fun `progress comes back for the same chapter`() {
        val json = SpellProgressCodec.encode(SpellProgress(2, 4, listOf(fix)), paragraphs)
        assertEquals(SpellProgress(2, 4, listOf(fix)), SpellProgressCodec.decode(json, paragraphs))
    }

    @Test
    fun `fixing the checked part keeps progress, changing the rest starts over`() {
        val json = SpellProgressCodec.encode(SpellProgress(2, 4, listOf(fix)), paragraphs)
        val fixed = listOf("Người thứ nhất.") + paragraphs.drop(1)
        // The suggestion was applied: it is gone, the progress stays.
        assertEquals(SpellProgress(2, 4, emptyList()), SpellProgressCodec.decode(json, fixed))
        val edited = paragraphs.toMutableList().also { it[3] = "Đoạn bốn đã sửa tay." }
        assertNull(SpellProgressCodec.decode(json, edited))
        assertNull(SpellProgressCodec.decode(json, paragraphs + "Thêm đoạn."))
    }
}
