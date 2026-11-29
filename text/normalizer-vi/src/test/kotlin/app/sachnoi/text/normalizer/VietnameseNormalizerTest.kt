package app.sachnoi.text.normalizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class VietnameseNormalizerTest {
    @Test
    fun `table of hand-checked cases`() {
        val lines =
            checkNotNull(javaClass.getResource("/normalizer-cases.txt"))
                .readText()
                .lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
        val failures =
            lines.mapNotNull { line ->
                val (input, expected) = line.split(" ⇒ ").also { require(it.size == 2) { "bad line: $line" } }
                val actual = VietnameseNormalizer.normalize(input)
                if (actual == expected) null else "  $input\n    expected: $expected\n    actual:   $actual"
            }
        assertTrue("${failures.size}/${lines.size} cases failed:\n" + failures.joinToString("\n"), failures.isEmpty())
        assertTrue("table should stay large", lines.size >= 150)
    }

    @Test
    fun `every integer up to 100k reads back to itself`() {
        for (n in 0L..100_000L) assertEquals(n, parseWords(NumberReader.integer(n)))
    }

    @Test
    fun `random large integers read back to themselves`() {
        val random = Random(42)
        repeat(20_000) {
            val n = random.nextLong(0, 999_999_999_999L)
            assertEquals(n, parseWords(NumberReader.integer(n)))
        }
    }

    @Test
    fun `spoken numbers follow Vietnamese phonetic rules`() {
        for (n in 0L..100_000L) {
            val w = NumberReader.integer(n)
            assertFalse("$n: $w ('mươi một' must be 'mươi mốt')", w.contains("mươi một"))
            assertFalse(
                "$n: $w ('mươi năm' must be 'mươi lăm')",
                Regex("""mươi năm(?! mươi)""").containsMatchIn(w) && !w.contains("mươi năm trăm"),
            )
            assertFalse(
                "$n: $w ('mười năm' must be 'mười lăm')",
                Regex("""mười năm(?! (mươi|trăm|nghìn|triệu))""").containsMatchIn(w),
            )
            assertFalse("$n: $w", w.contains("linh mười") || w.contains("không mươi"))
        }
    }

    @Test
    fun `sample text has no digits left after normalizing`() {
        val sample =
            listOf("testdata/tts-sample-vi.txt", "../../testdata/tts-sample-vi.txt").map(::File).firstOrNull {
                it.isFile
            }
        org.junit.Assume.assumeTrue(sample != null)
        val splitter = SentenceSplitter()
        for (line in sample!!.readLines()) {
            for (s in splitter.split(line)) {
                val spoken = VietnameseNormalizer.normalize(s.text)
                assertFalse("digits left in: $spoken", spoken.any { it.isDigit() })
            }
        }
    }

    @Test
    fun `syllable check keeps Vietnamese words and spells acronyms`() {
        listOf("CON", "ĐƯỜNG", "TẮT", "NGHIÊNG", "QUYỂN", "GIÀ", "KHUYA").forEach {
            assertTrue(it, VietnameseNormalizer.isVietnameseSyllable(it))
        }
        listOf(
            "TNHH",
            "GDP",
            "ATM",
            "USA",
            "BMW",
        ).forEach { assertFalse(it, VietnameseNormalizer.isVietnameseSyllable(it)) }
    }

    @Test
    fun `tone style conversion`() {
        assertEquals("hòa bình", ToneStyle.toOld("hoà bình"))
        assertEquals("khỏe", ToneStyle.toOld("khoẻ"))
        assertEquals("thủy", ToneStyle.toOld("thuỷ"))
        assertEquals("Hòa", ToneStyle.toOld("Hoà"))
        assertEquals("HÒA", ToneStyle.toOld("HOÀ"))
        assertEquals("hoàn thuyền quý", ToneStyle.toOld("hoàn thuyền quý"))
        assertEquals("hoà bình", ToneStyle.toNew("hòa bình"))
        assertEquals("thuỷ khoẻ", ToneStyle.toNew("thủy khỏe"))
        assertEquals("quý hoàn", ToneStyle.toNew("quý hoàn"))
    }

    @Test
    fun `pauses depend on punctuation`() {
        assertTrue(PauseRules.gapAfterMs("Hết.") < PauseRules.gapAfterMs("Hết…"))
        assertTrue(PauseRules.gapAfterMs("Thật sao?") > PauseRules.gapAfterMs("Thật."))
        assertTrue(PauseRules.gapAfterMs("một mệnh đề,") < PauseRules.gapAfterMs("Hết."))
        assertEquals(PauseRules.HEADING_MS, PauseRules.gapAfterMs("Chương I"))
        assertEquals(PauseRules.gapAfterMs("Hết."), PauseRules.gapAfterMs("\"Hết.\""))
    }

    /** Independent inverse of [NumberReader.integer] (up to tỷ), used to check it. */
    private fun parseWords(words: String): Long {
        val digit =
            mapOf(
                "không" to 0,
                "một" to 1,
                "mốt" to 1,
                "hai" to 2,
                "ba" to 3,
                "bốn" to 4,
                "tư" to 4,
                "năm" to 5,
                "lăm" to 5,
                "sáu" to 6,
                "bảy" to 7,
                "tám" to 8,
                "chín" to 9,
            )
        var total = 0L
        var small = 0L
        var last = 0L
        for (w in words.split(' ')) {
            when (w) {
                in digit -> last = digit.getValue(w).toLong()
                "linh" -> Unit
                "mười" -> small += 10
                "mươi" -> {
                    small += last * 10
                    last = 0
                }
                "trăm" -> {
                    small += last * 100
                    last = 0
                }
                "nghìn" -> {
                    total += (small + last) * 1_000
                    small = 0
                    last = 0
                }
                "triệu" -> {
                    total += (small + last) * 1_000_000
                    small = 0
                    last = 0
                }
                "tỷ" -> {
                    total = (total + small + last) * 1_000_000_000
                    small = 0
                    last = 0
                }
                else -> error("unexpected word '$w' in '$words'")
            }
        }
        return total + small + last
    }
}
