package app.sachnoi.text.normalizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsHeadingsTest {
    private fun layout(text: String) = HeadingLayout.apply(text)

    private fun headingsOf(text: String): List<String> {
        val l = layout(text)
        val lines = l.text.split('\n')
        return l.headingLines.sorted().map { lines[it] }
    }

    /** The layout keeps every word, in order, with its punctuation. */
    private fun assertIntact(text: String) {
        assertEquals(HeadingLayout.words(text), HeadingLayout.words(layout(text).text))
    }

    // ------------------------------------------------------------------ the required cases

    @Test
    fun `case 1 - heading and paragraph on one line are split at the right word`() {
        val text = "LỜI KHUYÊN CỦA VAN BASTEN Ở Ajax, tôi đã có cơ hội được làm việc với những con người tuyệt vời."
        val l = layout(text)
        assertEquals(
            "LỜI KHUYÊN CỦA VAN BASTEN\nỞ Ajax, tôi đã có cơ hội được làm việc với những con người tuyệt vời.",
            l.text,
        )
        assertEquals(setOf(0), l.headingLines)
        assertEquals(HeadingConfidence.HIGH, CapsHeadings.analyze(text)?.confidence)
        assertIntact(text)
    }

    @Test
    fun `case 2 - a heading on its own line is recognised and no empty paragraph is added`() {
        val text = "LỜI KHUYÊN CỦA VAN BASTEN\n\nỞ Ajax, tôi đã có cơ hội được làm việc với những con người tuyệt vời."
        val l = layout(text)
        assertEquals(text, l.text)
        assertEquals(setOf(0), l.headingLines)
        val single = layout("LỜI KHUYÊN CỦA VAN BASTEN\nỞ Ajax, tôi đã có cơ hội.")
        assertEquals("LỜI KHUYÊN CỦA VAN BASTEN\nỞ Ajax, tôi đã có cơ hội.", single.text)
        assertEquals(setOf(0), single.headingLines)
    }

    @Test
    fun `case 3 - a name in capitals inside a sentence is not a heading`() {
        val text = "Tôi đã gặp VAN BASTEN tại Ajax."
        assertNull(CapsHeadings.analyze(text))
        assertEquals(text, layout(text).text)
        assertTrue(layout(text).headingLines.isEmpty())
        // A capital name opening a sentence is not one either.
        val name = "VAN BASTEN đã nói với tôi điều đó."
        assertNull(CapsHeadings.analyze(name))
        assertEquals(name, layout(name).text)
    }

    @Test
    fun `case 4 - abbreviations are not headings`() {
        for (text in listOf(
            "CEO, FIFA, UEFA và những tổ chức khác đều có mặt.",
            "HLV Park Hang-seo nói.",
            "UBND TP. HCM cho biết.",
            "CLB HAGL Bầu Đức vừa mua cầu thủ.",
        )) {
            assertEquals(text, layout(text).text)
            assertTrue(text, layout(text).headingLines.isEmpty())
        }
    }

    @Test
    fun `case 5 - a heading ending with a colon is split after the colon`() {
        val text = "NHỮNG BÀI HỌC QUAN TRỌNG: Đây là điều tôi muốn chia sẻ với các bạn."
        val l = layout(text)
        assertEquals("NHỮNG BÀI HỌC QUAN TRỌNG:\nĐây là điều tôi muốn chia sẻ với các bạn.", l.text)
        assertEquals(setOf(0), l.headingLines)
        assertIntact(text)
    }

    @Test
    fun `case 6 - a paragraph written all in capitals is not a heading`() {
        val one = "TOÀN BỘ ĐOẠN VĂN ĐƯỢC VIẾT HOA VÀ CÓ NHIỀU CÂU VĂN LIÊN TIẾP."
        assertNotEquals(HeadingConfidence.HIGH, CapsHeadings.analyze(one)?.confidence)
        assertTrue(layout(one).headingLines.isEmpty())
        val many = "TÔI CHẠY RA SÂN NGAY. TRỜI MƯA RẤT TO. KHÔNG AI NÓI GÌ CẢ."
        assertEquals(HeadingConfidence.LOW, CapsHeadings.analyze(many)?.confidence)
        assertTrue(layout(many).headingLines.isEmpty())
        assertEquals(many, layout(many).text)
    }

    // ------------------------------------------------------------------ boundaries and doubt

    @Test
    fun `a heading ending on a one-letter word keeps it when it is a noun`() {
        // "Ở Ý" (in Italy): the heading ends on "Ý"; it cannot end on "Ở".
        val l = layout("CUỘC SỐNG Ở Ý Tôi đến Milan vào mùa hè năm ấy.")
        assertEquals("CUỘC SỐNG Ở Ý\nTôi đến Milan vào mùa hè năm ấy.", l.text)
    }

    @Test
    fun `a one-letter word opening the paragraph in lower case`() {
        val l = layout("BÀI HỌC LỚN NHẤT Ý tưởng của tôi khi ấy rất đơn giản.")
        assertEquals("BÀI HỌC LỚN NHẤT\nÝ tưởng của tôi khi ấy rất đơn giản.", l.text)
    }

    @Test
    fun `two sensible boundaries - offered, not split`() {
        val text = "BÀI HỌC ĐẦU TIÊN HLV Park nói với chúng tôi rằng phải kiên nhẫn."
        val m = CapsHeadings.analyze(text)!!
        assertEquals(HeadingConfidence.MEDIUM, m.confidence)
        assertEquals("BÀI HỌC ĐẦU TIÊN", text.substring(0, m.headEnd))
        assertEquals(text, layout(text).text)
    }

    @Test
    fun `text after the capitals that does not read like a sentence is only offered`() {
        val text = "ĐỘI HÌNH XUẤT PHÁT Messi Ronaldo Neymar Mbappé"
        assertEquals(HeadingConfidence.MEDIUM, CapsHeadings.analyze(text)?.confidence)
        assertEquals(text, layout(text).text)
    }

    @Test
    fun `older headings still work`() {
        assertTrue(CapsHeadings.isCapsHeading("C. RONALDO ÁM ẢNH VỀ SỰ HOÀN HẢO"))
        assertTrue(CapsHeadings.isCapsHeading("PHẦN MỘT: TUỔI THƠ."))
        assertTrue(CapsHeadings.isCapsHeading("MỞ ĐẦU"))
        assertFalse(CapsHeadings.isCapsHeading("HLV Park nói rằng đội đã cố gắng."))
        assertFalse(CapsHeadings.isCapsHeading("UBND TP"))
        assertFalse(CapsHeadings.isCapsHeading("Trong suốt mùa giải, cuộc sống của tôi khá bình lặng."))
        assertEquals(
            "C. RONALDO ÁM ẢNH VỀ SỰ HOÀN HẢO\nTrong suốt mùa giải, cuộc sống khá bình lặng.",
            CapsHeadings.splitGlued("C. RONALDO ÁM ẢNH VỀ SỰ HOÀN HẢO Trong suốt mùa giải, cuộc sống khá bình lặng."),
        )
    }

    @Test
    fun `a subheading in the middle of a chapter`() {
        val text =
            "Đó là những ngày đẹp nhất.\n" +
                "MÙA GIẢI THỨ HAI Chúng tôi bước vào mùa giải mới với nhiều hy vọng.\n" +
                "Mọi thứ bắt đầu tốt đẹp."
        val l = layout(text)
        assertEquals(listOf("MÙA GIẢI THỨ HAI"), headingsOf(text))
        assertEquals(4, l.text.split('\n').size)
        assertIntact(text)
    }

    // ------------------------------------------------------------------ the reader's decisions

    @Test
    fun `decisions - merge, confirm, and a hand-chosen range`() {
        val line = "BÀI HỌC ĐẦU TIÊN HLV Park nói với chúng tôi rằng phải kiên nhẫn."
        val end = "BÀI HỌC ĐẦU TIÊN".length
        val confirmed = HeadingLayout.apply(line) { HeadingDecision(0, end, heading = true) }
        assertEquals("BÀI HỌC ĐẦU TIÊN\nHLV Park nói với chúng tôi rằng phải kiên nhẫn.", confirmed.text)
        assertEquals(setOf(0), confirmed.headingLines)

        val auto = "LỜI KHUYÊN CỦA VAN BASTEN Ở Ajax, tôi đã có cơ hội."
        val merged = HeadingLayout.apply(auto) { HeadingDecision.NONE }
        assertEquals(auto, merged.text)
        assertTrue(merged.headingLines.isEmpty())

        // A heading in the middle of a line (two cuts), e.g. lines joined by a PDF.
        val joined = "Hết chương trước. PHẦN HAI Năm đó tôi mười tám tuổi."
        val start = joined.indexOf("PHẦN")
        val manual = HeadingLayout.apply(joined) { HeadingDecision(start, start + "PHẦN HAI".length, heading = true) }
        assertEquals("Hết chương trước.\nPHẦN HAI\nNăm đó tôi mười tám tuổi.", manual.text)
        assertEquals(setOf(1), manual.headingLines)
        assertEquals(HeadingLayout.words(joined), HeadingLayout.words(manual.text))
    }

    @Test
    fun `a cut that does not fall on whitespace is refused`() {
        assertNull(HeadingLayout.cut("LỜI KHUYÊN Ở Ajax", 0, 5))
        assertEquals(
            listOf("LỜI KHUYÊN" to true, "Ở Ajax" to false),
            HeadingLayout.cut("LỜI KHUYÊN Ở Ajax", 0, "LỜI KHUYÊN".length),
        )
    }

    @Test
    fun `no word is ever lost`() {
        val texts =
            listOf(
                "LỜI KHUYÊN CỦA VAN BASTEN Ở Ajax, tôi đã có cơ hội.",
                "NHỮNG BÀI HỌC QUAN TRỌNG: Đây là điều tôi muốn chia sẻ.",
                "C. RONALDO ÁM ẢNH VỀ SỰ HOÀN HẢO “Trong suốt mùa giải,” anh nói.",
                "CHƯƠNG II – BÓNG ĐÁ VÀ TÔI Năm 1998, tôi mười tuổi.",
                "TOÀN BỘ ĐOẠN VĂN ĐƯỢC VIẾT HOA VÀ CÓ NHIỀU CÂU VĂN LIÊN TIẾP.",
                "Tôi đã gặp VAN BASTEN tại Ajax.",
                "",
                "A",
                "   ",
            )
        for (t in texts) assertIntact(t)
        assertIntact(texts.joinToString("\n"))
    }
}
