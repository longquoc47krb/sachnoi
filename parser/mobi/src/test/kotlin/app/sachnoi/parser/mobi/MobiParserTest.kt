package app.sachnoi.parser.mobi

import app.sachnoi.parser.api.UnsupportedBookException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class MobiParserTest {
    private val testdata = File(System.getProperty("testdata.dir") ?: "testdata/books", "mobi")

    private fun sample(name: String): File = File(testdata, name).also { assumeTrue("missing $it", it.isFile) }

    @Test
    fun `palmdoc literals, spaces and back-references`() {
        // "abc" literal, 0xC1 = " A", then back-reference distance 3 length 3 ("c A"), then 2-byte literal run.
        val pair = (3 shl 3) or (3 - 3)
        val data =
            byteArrayOf('a'.code.toByte(), 'b'.code.toByte(), 'c'.code.toByte(), 0xC1.toByte()) +
                byteArrayOf((0x80 or (pair shr 8)).toByte(), (pair and 0xFF).toByte()) +
                byteArrayOf(2, 0xE1.toByte(), 0xBB.toByte())
        val out = PalmDoc.decompress(data)
        assertArrayEquals(byteArrayOf(*"abc Ac A".toByteArray()) + byteArrayOf(0xE1.toByte(), 0xBB.toByte()), out)
    }

    @Test
    fun `trailing entries are stripped`() {
        // Text "hello", one multibyte byte (count 0 -> 1 byte), then a 3-byte trailing entry whose size byte is 0x83.
        val record = "hello".toByteArray() + byteArrayOf(0x00) + byteArrayOf(0x41, 0x42, 0x83.toByte())
        assertEquals(4, TextRecords.trailingSize(record, flags = 0b11))
        assertEquals(3, TextRecords.trailingSize(record, flags = 0b10))
    }

    @Test
    fun `mobi6 alice opens with chapters toc and cover`() =
        runBlocking {
            MobiParser().open(sample("01-alice-en-mobi6.mobi")).use { book ->
                assertEquals("Alice's Adventures in Wonderland", book.metadata.title)
                assertEquals(listOf("Lewis Carroll"), book.metadata.authors)
                assertEquals("en", book.metadata.language)
                println(
                    "MOBI6: ${book.chapterCount} chapters, toc ${book.toc.size}: ${book.toc.take(
                        14,
                    ).map { "${it.chapterIndex}:${it.title}" }}",
                )
                assertTrue(book.chapterCount >= 12)
                val all = (0 until book.chapterCount).joinToString("\n") { runBlocking { book.chapterText(it) } }
                assertTrue("Down the Rabbit-Hole" in all)
                assertTrue("Alice was beginning to get very tired" in all)
                assertTrue("mbp:" !in all && "filepos" !in all)
                val rabbit = book.toc.first { "Rabbit-Hole" in it.title }
                assertTrue(book.chapterText(rabbit.chapterIndex).contains("Alice was beginning"))
                assertNotNull(book.coverImage())
            }
        }

    @Test
    fun `kf8 alice opens with chapters toc and cover`() =
        runBlocking {
            MobiParser().open(sample("02-alice-en-kf8.azw3")).use { book ->
                assertEquals("Alice’s Adventures in Wonderland", book.metadata.title)
                assertEquals(listOf("Lewis Carroll"), book.metadata.authors)
                println(
                    "KF8: ${book.chapterCount} chapters, toc ${book.toc.size}: ${book.toc.take(
                        16,
                    ).map { "${it.chapterIndex}:${it.title}" }}",
                )
                assertTrue("chapters", book.chapterCount >= 12)
                val all =
                    (0 until book.chapterCount)
                        .joinToString(
                            "\n",
                        ) { runBlocking { book.chapterText(it) } }
                        .replace("\u00AD", "")
                assertTrue("opening", "Alice was beginning to get very tired" in all)
                assertTrue("kindle link leaked: " + all.lines().filter { "kindle:" in it }.take(2), "kindle:" !in all)
                val rabbit = book.toc.first { "Rabbit" in it.title }
                assertTrue(
                    "rabbit chapter",
                    book.chapterText(rabbit.chapterIndex).replace("\u00AD", "").contains("Alice was beginning"),
                )
                // Chapters keep reading order.
                val order = book.toc.map { it.chapterIndex }
                assertEquals(order.sorted(), order)
                assertNotNull(book.coverImage())
            }
        }

    @Test
    fun `drm flag is refused`() {
        val src = sample("01-alice-en-mobi6.mobi").readBytes()
        val r0 = src.u32(78).toInt()
        val patched = src.copyOf().also { it[r0 + 13] = 2 }
        val file = File.createTempFile("drm", ".mobi").apply { writeBytes(patched) }
        try {
            runBlocking { MobiParser().open(file) }
            fail("DRM file opened")
        } catch (e: UnsupportedBookException) {
            assertTrue(e.message!!.contains("DRM"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun `kfx and garbage are refused with a message`() {
        for ((bytes, expect) in listOf(
            "êDRMIONî more".toByteArray(Charsets.ISO_8859_1) to "KFX",
            "not a book at all".toByteArray() to "MOBI",
        )) {
            val file = File.createTempFile("bad", ".azw3").apply { writeBytes(bytes) }
            try {
                runBlocking { MobiParser().open(file) }
                fail("opened garbage")
            } catch (e: UnsupportedBookException) {
                assertTrue(e.message, e.message!!.contains(expect))
            } finally {
                file.delete()
            }
        }
    }
}
