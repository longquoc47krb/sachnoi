package app.sachnoi.core.data.spellcheck

import org.junit.Assert.assertEquals
import org.junit.Test

class SpellFixesTest {
    private val paragraphs = listOf("Nguời đàn ông nguời Huế sinh năm 2O19.", "Không có lỗi.")

    private fun fix(
        p: Int,
        original: String,
        corrected: String,
        kind: SpellFixKind = SpellFixKind.TEXT,
    ) = SpellFix(p, original, corrected, kind, "")

    @Test
    fun `invalid suggestions are dropped`() {
        val fixes =
            listOf(
                fix(0, "2O19", "2019", SpellFixKind.NUMBER),
                fix(0, "không có trong đoạn", "x"),
                fix(5, "Nguời", "Người"),
                fix(1, "lỗi", "lỗi"),
            )
        assertEquals(listOf(fixes[0]), SpellFixes.valid(paragraphs, fixes))
    }

    @Test
    fun `a repeated mistake is kept once per occurrence`() {
        val twice = listOf(fix(0, "guời", "gười"), fix(0, "guời", "gười"), fix(0, "guời", "gười"))
        assertEquals(2, SpellFixes.valid(paragraphs, twice).size)
    }

    @Test
    fun `only accepted fixes are applied, each at its own occurrence`() {
        val accepted = listOf(fix(0, "Nguời", "Người"), fix(0, "nguời", "người"), fix(0, "2O19", "2019"))
        assertEquals(
            listOf("Người đàn ông người Huế sinh năm 2019.", "Không có lỗi."),
            SpellFixes.apply(paragraphs, accepted),
        )
        assertEquals(paragraphs, SpellFixes.apply(paragraphs, emptyList()))
    }

    @Test
    fun `chapters are sent in chunks of whole paragraphs`() {
        val ps = listOf("a".repeat(40), "b".repeat(40), "c".repeat(40), "d".repeat(200))
        assertEquals(listOf(0..1, 2..2, 3..3), SpellFixes.chunks(ps, 100))
    }
}
