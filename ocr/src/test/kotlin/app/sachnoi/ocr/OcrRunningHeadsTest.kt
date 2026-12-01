package app.sachnoi.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrRunningHeadsTest {
    private val mark = ' '

    @Test
    fun `running heads as OCR read them in Chết vì chứng khoán`() {
        listOf(
            "16 Ì CHẾT VÌ CHỨNG KHOÁN",
            "12 I CHẾT VÌ CHỨNG KHOÁN",
            "14 I! CHẾT VÌ CHỨNG KHOÁN",
            "20 | CHẾT VÌ CHỨNG KHOẢN",
            "38 Í CHẾT VÌ CHÚNG KHOẢN",
            "LỜI NÓI ĐẦU Ì 15",
            "CON GẤU VÌ ĐẠI CỦA PHỐ WALL I 2]",
            "CON GẤU VĨ ĐẠI CỦA PHỔ WALL I4]",
            "CON GẤU VĨ ĐẠI CỦA PHỐ WALL ! 29",
            "HOÀN THIỆN LÝ THUYẾT THỊ TRƯỜNG II 227",
            "266 I CHẾT VÌ CHỨNG KHOÁN",
            "Lời nói đầu | 15",
            "I16 I! CHẾT VÌ CHỨNG KHOẢN",
            "218 1! CHẾT VÌ CHỨNG KHOẢN",
            "220 ¡ CHẾT VÌ CHỨNG KHOÁN",
            "316 J CHẾT VÌ CHỨNG KHOẢN",
            "ĐỐI MẶT VỚI THÂN CHẾT | 42]1",
        ).forEach { assertTrue(it, OcrRunningHeads.isRunningHead(it)) }
    }

    @Test
    fun `body lines and headings are kept`() {
        listOf(
            "LỜI CẢM ƠN",
            "* Cbuương 1 *",
            "1. GIỚI THIỆU",
            "Con gấu Vĩ đại của Phố Wall",
            "12 I người đã có mặt",
            "Năm 1932, một nhóm các nhà đầu tư tài chính giàu nhất thế",
            "giảm tồi tệ nhất trong lịch sử vào năm 1929",
            "Jesse Livermore.",
            "I LOVE NEW YORK",
            "THẾ CHIẾN I",
        ).forEach { assertFalse(it, OcrRunningHeads.isRunningHead(it)) }
    }

    @Test
    fun `a saved page loses its head and the head's paragraph mark only`() {
        val page = "16 Ì CHẾT VÌ CHỨNG KHOÁN\n$mark\nThứ ba, ý chí giúp chúng ta\nđạt được mục đích.\n$mark\n"
        assertEquals("Thứ ba, ý chí giúp chúng ta\nđạt được mục đích.\n$mark\n", OcrRunningHeads.strip(page))
    }

    @Test
    fun `raw OCR output loses head and foot`() {
        val raw = "LỜI NÓI ĐẦU Ì 15\n\nLivermore trầm tính và kín đáo,\nnhưng cuộc sống của\n\n16 Ì CHẾT VÌ CHỨNG KHOÁN"
        assertEquals("Livermore trầm tính và kín đáo,\nnhưng cuộc sống của\n", OcrRunningHeads.strip(raw))
    }

    @Test
    fun `a page with only a heading is left alone`() {
        assertEquals("LỜI NÓI ĐẦU Ì 15", OcrRunningHeads.strip("LỜI NÓI ĐẦU Ì 15"))
    }
}
