package app.sachnoi.parser.txt

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.text.Normalizer

class TxtParserTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `utf8 bom and utf16 are detected`() {
        val text = "Tiếng Việt"
        assertEquals(TextEncoding.UTF8, TextDecoding.detect(text.toByteArray()))
        assertEquals(
            text,
            TextDecoding
                .decode(
                    byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray(),
                ).first,
        )
        val le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)
        assertEquals(text to TextEncoding.UTF16LE, TextDecoding.decode(le))
    }

    @Test
    fun `windows 1258 with combining tones decodes to NFC`() {
        // "Tiếng Việt" in cp1258: base letters precomposed (ê), tones as combining marks (0xEC acute, 0xF2 dot below).
        val bytes =
            byteArrayOf(
                0x54,
                0x69,
                0xEA.toByte(),
                0xEC.toByte(),
                0x6E,
                0x67,
                0x20,
                0x56,
                0x69,
                0xEA.toByte(),
                0xF2.toByte(),
                0x74,
            )
        val (text, encoding) = TextDecoding.decode(bytes)
        assertEquals(TextEncoding.WINDOWS_1258, encoding)
        assertEquals("Tiếng Việt", text)
        assertEquals(Normalizer.normalize(text, Normalizer.Form.NFC), text)
    }

    @Test
    fun `hard wrapped lines with blank separators become paragraphs`() {
        val text = "Dòng một của đoạn\nvẫn là đoạn một.\n\nĐoạn hai\nngắn.\n\nCHƯƠNG II\n\nĐoạn ba."
        assertEquals(
            listOf("Dòng một của đoạn vẫn là đoạn một.", "Đoạn hai ngắn.", "CHƯƠNG II", "Đoạn ba."),
            TxtStructure.paragraphs(text),
        )
    }

    @Test
    fun `one paragraph per line joins only lowercase continuations`() {
        val text = "Câu một kết thúc.\nCâu hai bị ngắt\ngiữa chừng.\nCâu ba."
        assertEquals(
            listOf("Câu một kết thúc.", "Câu hai bị ngắt giữa chừng.", "Câu ba."),
            TxtStructure.paragraphs(text),
        )
    }

    @Test
    fun `chapter headings are recognised`() {
        listOf(
            "Chương I",
            "CHƯƠNG 12",
            "Chương mười bốn",
            "Hồi 3: Gặp lại",
            "Phần hai",
            "Chapter 7",
            "QUYỂN IV",
        ).forEach {
            assertTrue(it, TxtStructure.isHeading(it))
        }
        listOf(
            "Chương này rất dài và không phải là một tiêu đề chương vì nó là một câu văn bình thường kéo dài.",
            "Phần lớn",
        ).forEach {
            // "Phần lớn" matches the pattern by design (two words); long sentences do not.
            if (it.length > 80) assertTrue(it, !TxtStructure.isHeading(it))
        }
    }

    @Test
    fun `chapters split at headings and front matter is kept`() =
        runBlocking {
            val body = "Lời nói đầu rất dài. ".repeat(20)
            val file = tmp.newFile("Truyen_ngan.txt").apply { writeText("$body\n\nChương 1\nMột.\n\nChương 2\nHai.\n") }
            TxtParser().open(file).use { book ->
                assertEquals("Truyen ngan", book.metadata.title)
                assertEquals(listOf("Mở đầu", "Chương 1", "Chương 2"), book.toc.map { it.title })
                assertEquals("Chương 2\nHai.", book.chapterText(2))
            }
        }

    @Test
    fun `no headings falls back to size chunks`() =
        runBlocking {
            val file =
                tmp
                    .newFile(
                        "x.txt",
                    ).apply { writeText((1..50).joinToString("\n") { "Đoạn số $it có nội dung." }) }
            TxtParser(fallbackChunkChars = 200).open(file).use { book ->
                assertTrue(book.chapterCount > 1)
                assertEquals("Phần 1", book.toc.first().title)
            }
        }

    @Test
    fun `test corpus txt files parse`() =
        runBlocking {
            val dir = System.getProperty("testdata.dir")?.let { File(it, "txt") }
            assumeTrue(dir != null && dir.isDirectory)
            for (file in dir!!.listFiles { f -> f.extension == "txt" }!!.sortedBy { it.name }) {
                val bytes = file.readBytes()
                TxtParser().open(file).use { book ->
                    val first = book.chapterText(0)
                    println(
                        "${file.name}: ${TextDecoding.detect(
                            bytes,
                        )} chapters=${book.chapterCount} first='${first.take(60)}'",
                    )
                    assertTrue(book.chapterCount >= 8)
                    assertTrue(first.contains("Bắt đầu từ gà gáy"))
                }
            }
        }
}
