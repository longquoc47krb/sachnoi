package app.sachnoi.parser.epub

import app.sachnoi.parser.api.UnsupportedBookException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubParserTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun epub(
        files: Map<String, String>,
        name: String = "book.epub",
    ): File {
        val file = tmp.newFile(name)
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("mimetype"))
            zip.write("application/epub+zip".toByteArray())
            for ((path, content) in files) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray())
            }
        }
        return file
    }

    private val container =
        """<?xml version="1.0"?><container xmlns="urn:oasis:names:tc:opendocument:xmlns:container" version="1.0">
           <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
           </container>"""

    private fun xhtml(body: String) =
        """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>t</title><style>p{}</style></head><body>$body</body></html>"""

    @Test
    fun `epub3 with nav toc`() =
        runBlocking {
            val file =
                epub(
                    mapOf(
                        "META-INF/container.xml" to container,
                        "OEBPS/content.opf" to
                            """<package xmlns="http://www.idpf.org/2007/opf" version="3.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                       <dc:title>Tắt đèn</dc:title><dc:creator>Ngô Tất Tố</dc:creator><dc:language>vi</dc:language></metadata>
                       <manifest>
                         <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                         <item id="c1" href="text/c%201.xhtml" media-type="application/xhtml+xml"/>
                         <item id="c2" href="text/c2.xhtml" media-type="application/xhtml+xml"/>
                         <item id="img" href="i.png" media-type="image/png" properties="cover-image"/>
                       </manifest>
                       <spine><itemref idref="nav" linear="no"/><itemref idref="c1"/><itemref idref="c2"/></spine></package>""",
                        "OEBPS/nav.xhtml" to
                            xhtml(
                                """<nav epub:type="toc"><ol><li><a href="text/c%201.xhtml">Chương I</a>
                           <ol><li><a href="text/c%201.xhtml#s2">Mục 1</a></li></ol></li>
                           <li><a href="text/c2.xhtml">Chương II</a></li></ol></nav>""",
                            ),
                        "OEBPS/text/c 1.xhtml" to
                            xhtml(
                                "<h1>Chương I</h1><p>Bắt đầu   từ gà gáy.<br/>Dòng hai.</p><div><p>Lồng <i>nghiêng</i> nhau.</p></div><script>x()</script>",
                            ),
                        "OEBPS/text/c2.xhtml" to xhtml("<p>Hết.</p>"),
                        "OEBPS/i.png" to "PNGDATA",
                    ),
                )
            EpubParser().open(file).use { book ->
                assertEquals("Tắt đèn", book.metadata.title)
                assertEquals(listOf("Ngô Tất Tố"), book.metadata.authors)
                assertEquals("vi", book.metadata.language)
                assertEquals(2, book.chapterCount)
                assertEquals(
                    listOf(Triple("Chương I", 0, 0), Triple("Mục 1", 0, 1), Triple("Chương II", 1, 0)),
                    book.toc.map { Triple(it.title, it.chapterIndex, it.depth) },
                )
                assertEquals("Chương I\nBắt đầu từ gà gáy.\nDòng hai.\nLồng nghiêng nhau.", book.chapterText(0))
                assertEquals("Hết.", book.chapterText(1))
                assertEquals("PNGDATA", book.coverImage()?.decodeToString())
            }
        }

    @Test
    fun `epub2 with ncx toc in another folder`() =
        runBlocking {
            val file =
                epub(
                    mapOf(
                        "META-INF/container.xml" to container,
                        "OEBPS/content.opf" to
                            """<package xmlns="http://www.idpf.org/2007/opf" version="2.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                       <dc:title>Alice</dc:title><meta name="cover" content="cov"/></metadata>
                       <manifest><item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                       <item id="a" href="../a.html" media-type="application/xhtml+xml"/>
                       <item id="cov" href="images/c.jpg" media-type="image/jpeg"/></manifest>
                       <spine toc="ncx"><itemref idref="a"/></spine></package>""",
                        "OEBPS/toc.ncx" to
                            """<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/"><navMap>
                       <navPoint id="p1"><navLabel><text>Chapter 1</text></navLabel><content src="../a.html#top"/></navPoint>
                       </navMap></ncx>""",
                        "a.html" to xhtml("<p>Down the rabbit hole.</p>"),
                        "OEBPS/images/c.jpg" to "JPG",
                    ),
                )
            EpubParser().open(file).use { book ->
                assertEquals(1, book.chapterCount)
                assertEquals(listOf("Chapter 1"), book.toc.map { it.title })
                assertEquals("Down the rabbit hole.", book.chapterText(0))
                assertEquals("JPG", book.coverImage()?.decodeToString())
            }
        }

    @Test
    fun `not a zip throws UnsupportedBookException`() {
        val file = tmp.newFile("bad.epub").apply { writeText("hello") }
        assertThrows(UnsupportedBookException::class.java) { runBlocking { EpubParser().open(file) } }
    }

    @Test
    fun `resolve handles relative and encoded paths`() {
        assertEquals("OEBPS/text/c 1.xhtml", EpubBook.resolve("OEBPS/nav.xhtml", "text/c%201.xhtml#x"))
        assertEquals("a.html", EpubBook.resolve("OEBPS/toc.ncx", "../a.html"))
        assertEquals("x.html", EpubBook.resolve("content.opf", "./x.html"))
    }

    @Test
    fun `chapter images keep their place among the paragraphs`() =
        runBlocking {
            val big = "x".repeat(3000)
            val file =
                epub(
                    mapOf(
                        "META-INF/container.xml" to container,
                        "OEBPS/content.opf" to
                            """<package xmlns="http://www.idpf.org/2007/opf" version="3.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                       <dc:title>Có hình</dc:title></metadata>
                       <manifest><item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/></manifest>
                       <spine><itemref idref="c1"/></spine></package>""",
                        "OEBPS/c1.xhtml" to
                            xhtml(
                                """<svg><image xlink:href="img/plate.jpg"/></svg>
                           <p>Đoạn một.</p><p><img src="img/a.png" alt="Hình A"/></p>
                           <p>Đoạn hai <img src="img/icon.png" width="16"/> có biểu tượng.</p>
                           <img src="img/tiny.png"/><img src="img/gone.png"/><img src="http://x/y.png"/>
                           <img src="img/vec.svg"/><p>Đoạn ba.</p><img src="img/b.png"/>""",
                            ),
                        "OEBPS/img/plate.jpg" to big,
                        "OEBPS/img/a.png" to big,
                        "OEBPS/img/icon.png" to big,
                        "OEBPS/img/tiny.png" to "tiny",
                        "OEBPS/img/vec.svg" to big,
                        "OEBPS/img/b.png" to big,
                    ),
                )
            EpubParser().open(file).use { book ->
                // The text is the same as for a book without images.
                assertEquals(listOf("Đoạn một.", "Đoạn hai có biểu tượng.", "Đoạn ba."), book.chapterText(0).lines())
                val images = book.chapterImages(0)
                assertEquals(
                    listOf("OEBPS/img/plate.jpg", "OEBPS/img/a.png", "OEBPS/img/b.png"),
                    images.map { it.id },
                )
                assertEquals(listOf(0, 1, 3), images.map { it.afterParagraph })
                assertEquals(listOf(null, "Đoạn một.", "Đoạn ba."), images.map { it.afterText })
                assertEquals("Hình A", images[1].alt)
                assertEquals(big, book.imageBytes("OEBPS/img/a.png")?.decodeToString())
            }
        }

    @Test
    fun `table cells are not glued together`() {
        val doc =
            org.jsoup.Jsoup.parse(
                "<table><tr><th>Tên</th><th>Tuổi</th></tr><tr><td>An</td><td>7</td></tr></table><p>Hết.</p>",
            )
        assertEquals(listOf("Tên; Tuổi", "An; 7", "Hết."), HtmlText.extract(doc).lines())
    }
}
