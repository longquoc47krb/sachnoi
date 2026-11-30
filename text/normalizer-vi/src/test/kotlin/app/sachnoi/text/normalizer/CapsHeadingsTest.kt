package app.sachnoi.text.normalizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsHeadingsTest {
    @Test
    fun `capital topic headings are recognised`() {
        assertTrue(CapsHeadings.isCapsHeading("C. RONALDO ÁM ẢNH VỀ SỰ HOÀN HẢO"))
        assertTrue(CapsHeadings.isCapsHeading("PHẦN MỘT: TUỔI THƠ."))
        assertFalse(CapsHeadings.isCapsHeading("HLV Park nói rằng đội đã cố gắng."))
        assertFalse(CapsHeadings.isCapsHeading("UBND TP"))
        assertFalse(CapsHeadings.isCapsHeading("Trong suốt mùa giải, cuộc sống của tôi khá bình lặng."))
    }

    @Test
    fun `a capital heading glued to a paragraph gets its own line`() {
        assertEquals(
            "C. RONALDO ÁM ẢNH VỀ SỰ HOÀN HẢO\nTrong suốt mùa giải, cuộc sống khá bình lặng.",
            CapsHeadings.splitGlued("C. RONALDO ÁM ẢNH VỀ SỰ HOÀN HẢO Trong suốt mùa giải, cuộc sống khá bình lặng."),
        )
    }

    @Test
    fun `ordinary sentences starting with abbreviations are left alone`() {
        val text = "HLV Park Hang-seo nói.\nUBND TP. HCM cho biết.\nCLB HAGL Bầu Đức vừa mua cầu thủ."
        assertEquals(text, CapsHeadings.splitGlued(text))
    }
}
