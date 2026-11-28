package app.sachnoi.core.data

import android.graphics.Bitmap
import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.sachnoi.core.database.SachNoiDatabase
import app.sachnoi.core.model.BookFormat
import app.sachnoi.core.model.ReadingPosition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class LibraryRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: SachNoiDatabase
    private lateinit var repo: LibraryRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, SachNoiDatabase::class.java).build()
        repo =
            LibraryRepository(
                context,
                db.bookDao(),
                db.readingDao(),
                BookParsers(context),
                CoverExtractor(),
                ChapterTextStore(context),
                Dispatchers.IO,
                CoroutineScope(SupervisorJob() + Dispatchers.IO),
            )
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun importDeduplicatesAndDeleteRemovesFiles() =
        runTest {
            val uri = Uri.fromFile(sampleEpub())

            val first = repo.importBook(uri)
            assertTrue("expected Added, got $first", first is ImportResult.Added)
            val id = (first as ImportResult.Added).bookId

            val book = checkNotNull(repo.book(id))
            assertEquals("Tắt đèn", book.title)
            assertEquals(listOf("Ngô Tất Tố"), book.authors)
            assertEquals(BookFormat.EPUB, book.format)
            assertEquals(2, book.chapterCount)
            assertEquals(listOf("Chương I", "Chương II"), repo.chapterTitles(id))
            assertTrue("cover should be extracted", book.coverPath?.let { File(it).length() > 0 } == true)
            assertTrue(File(book.filePath).exists())

            val second = repo.importBook(uri)
            assertEquals(ImportResult.AlreadyInLibrary("book.epub", id), second)
            assertEquals(1, repo.observeBooks().first().size)

            repo.savePosition(id, ReadingPosition(1, 3))
            assertEquals(ReadingPosition(1, 3), repo.position(id))
            repo.addBookmark(id, ReadingPosition(1, 3), "Hết.")
            assertEquals(1, repo.observeBookmarks(id).first().size)

            repo.open(id).use { parsed -> assertEquals("Hết.", parsed.chapterText(1).lines().last()) }
            // Chapter text is cached on disk and served again after the cache is the only source.
            assertEquals("Hết.", repo.chapterText(id, 1))
            assertEquals(2, ChapterTextStore(context).also { repo.chapterText(id, 0) }.cachedChapters(id))

            repo.deleteBook(id)
            assertTrue(repo.observeBooks().first().isEmpty())
            assertFalse(File(book.filePath).exists())
            assertFalse(File(book.coverPath!!).exists())
        }

    @Test
    fun unsupportedFileFails() =
        runTest {
            val file = File(context.cacheDir, "comic.cbz").apply { writeText("hello") }
            val result = repo.importBook(Uri.fromFile(file))
            assertTrue("expected Failed, got $result", result is ImportResult.Failed)
            assertTrue(repo.observeBooks().first().isEmpty())
        }

    private fun sampleEpub(): File {
        val cover =
            ByteArrayOutputStream()
                .also { out ->
                    Bitmap.createBitmap(40, 60, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out)
                }.toByteArray()

        fun xhtml(body: String) =
            """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>t</title></head><body>$body</body></html>"""
        val files =
            mapOf(
                "META-INF/container.xml" to
                    """<container xmlns="urn:oasis:names:tc:opendocument:xmlns:container" version="1.0"><rootfiles>
                       <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
                "OEBPS/content.opf" to
                    """<package xmlns="http://www.idpf.org/2007/opf" version="3.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                       <dc:title>Tắt đèn</dc:title><dc:creator>Ngô Tất Tố</dc:creator><dc:language>vi</dc:language></metadata>
                       <manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                       <item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/>
                       <item id="c2" href="c2.xhtml" media-type="application/xhtml+xml"/>
                       <item id="cov" href="cover.png" media-type="image/png" properties="cover-image"/></manifest>
                       <spine><itemref idref="c1"/><itemref idref="c2"/></spine></package>""",
                "OEBPS/nav.xhtml" to
                    xhtml(
                        """<nav epub:type="toc"><ol><li><a href="c1.xhtml">Chương I</a></li><li><a href="c2.xhtml">Chương II</a></li></ol></nav>""",
                    ),
                "OEBPS/c1.xhtml" to xhtml("<p>Bắt đầu từ gà gáy một tiếng.</p>"),
                "OEBPS/c2.xhtml" to xhtml("<p>Hết.</p>"),
            )
        val file = File(context.cacheDir, "book.epub")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("mimetype"))
            zip.write("application/epub+zip".toByteArray())
            files.forEach { (path, text) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray())
            }
            zip.putNextEntry(ZipEntry("OEBPS/cover.png"))
            zip.write(cover)
        }
        return file
    }
}
