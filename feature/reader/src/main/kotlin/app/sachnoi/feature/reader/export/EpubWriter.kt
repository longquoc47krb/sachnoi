package app.sachnoi.feature.reader.export

import kotlinx.coroutines.ensureActive
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

/**
 * EPUB 3 with an EPUB 2 table of contents (`toc.ncx`) for older readers: cover page, a title page
 * (author, how the text was produced), one XHTML file per chapter, a linked table of contents.
 * Chapter headings and topic headings are centred, body text is left-aligned.
 */
class EpubWriter(
    private val now: () -> Date = { Date() },
) : BookWriter {
    override suspend fun write(
        out: OutputStream,
        meta: ExportMeta,
        chapterCount: Int,
        chapter: suspend (Int) -> ExportChapter?,
        onChapter: (Int) -> Unit,
    ) {
        val zip = ZipOutputStream(out)
        // The first entry, uncompressed: readers recognise the file by it.
        val mimetype = "application/epub+zip".toByteArray(Charsets.US_ASCII)
        zip.putNextEntry(
            ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimetype.size.toLong()
                compressedSize = mimetype.size.toLong()
                crc = CRC32().apply { update(mimetype) }.value
            },
        )
        zip.write(mimetype)
        zip.closeEntry()
        zip.setMethod(ZipOutputStream.DEFLATED)

        zip.text("META-INF/container.xml", CONTAINER)
        zip.text("OEBPS/style.css", CSS)
        meta.cover?.let {
            zip.bytes("OEBPS/images/cover.${it.extension}", it.bytes)
            zip.text("OEBPS/cover.xhtml", coverPage(meta, it))
        }
        zip.text("OEBPS/title.xhtml", titlePage(meta))

        val written = ArrayList<Pair<String, String>>() // file → TOC title
        for (i in 0 until chapterCount) {
            coroutineContext.ensureActive()
            val c = chapter(i)
            if (c != null) {
                val file = "chapter-%04d.xhtml".format(i + 1)
                zip.text("OEBPS/$file", chapterPage(meta, c))
                written += file to c.tocTitle
            }
            onChapter(i + 1)
        }
        zip.text("OEBPS/nav.xhtml", nav(meta, written))
        zip.text("OEBPS/toc.ncx", ncx(meta, written))
        zip.text("OEBPS/content.opf", opf(meta, written))
        zip.finish()
        zip.flush()
    }

    private fun ZipOutputStream.text(
        name: String,
        content: String,
    ) = bytes(name, content.toByteArray(Charsets.UTF_8))

    private fun ZipOutputStream.bytes(
        name: String,
        content: ByteArray,
    ) {
        putNextEntry(ZipEntry(name))
        write(content)
        closeEntry()
    }

    private fun identifier(meta: ExportMeta) = "urn:uuid:" + UUID.nameUUIDFromBytes(meta.id.toByteArray())

    private fun page(
        meta: ExportMeta,
        title: String,
        body: String,
        extraNs: String = "",
    ) = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append(NL)
        append("<!DOCTYPE html>").append(NL)
        append(
            """<html xmlns="http://www.w3.org/1999/xhtml"$extraNs xml:lang="${Xml.escape(
                meta.language,
            )}" lang="${Xml.escape(meta.language)}">""",
        )
        append(NL).append("<head>").append(NL)
        append("<meta charset=\"UTF-8\"/>").append(NL)
        append("<title>").append(Xml.escape(title)).append("</title>").append(NL)
        append("""<link rel="stylesheet" type="text/css" href="style.css"/>""").append(NL)
        append("</head>").append(NL).append("<body>").append(NL)
        append(body)
        append("</body>").append(NL).append("</html>").append(NL)
    }

    private fun coverPage(
        meta: ExportMeta,
        cover: ExportImage,
    ) = page(
        meta,
        meta.title,
        """<section class="cover" epub:type="cover"><img src="images/cover.${cover.extension}" alt="${Xml.escape(
            meta.title,
        )}"/></section>""" +
            NL,
        extraNs = """ xmlns:epub="http://www.idpf.org/2007/ops"""",
    )

    private fun titlePage(meta: ExportMeta) =
        page(
            meta,
            meta.title,
            buildString {
                append("""<section class="titlepage">""").append(NL)
                append("<h1>").append(Xml.escape(meta.title)).append("</h1>").append(NL)
                if (meta.authors.isNotEmpty()) {
                    append(
                        """<p class="author">""",
                    ).append(Xml.escape(meta.authors.joinToString(", "))).append("</p>").append(NL)
                }
                meta.processingNote?.let {
                    append("""<p class="note">""").append(Xml.escape(it)).append("</p>").append(NL)
                }
                append("</section>").append(NL)
            },
        )

    private fun chapterPage(
        meta: ExportMeta,
        c: ExportChapter,
    ) = page(
        meta,
        c.heading ?: c.tocTitle,
        buildString {
            append("<section>").append(NL)
            c.heading?.let { append("<h1>").append(Xml.escape(it)).append("</h1>").append(NL) }
            for (b in c.blocks) {
                val tag = if (b.heading) "h2" else "p"
                append(
                    '<',
                ).append(tag).append('>').append(Xml.escape(b.text)).append("</").append(tag).append('>').append(NL)
            }
            append("</section>").append(NL)
        },
    )

    private fun nav(
        meta: ExportMeta,
        chapters: List<Pair<String, String>>,
    ) = page(
        meta,
        "Mục lục",
        buildString {
            append("""<nav epub:type="toc" id="toc">""").append(NL)
            append("<h1>Mục lục</h1>").append(NL).append("<ol>").append(NL)
            for ((file, title) in chapters) {
                append("""<li><a href="$file">""").append(Xml.escape(title)).append("</a></li>").append(NL)
            }
            append("</ol>").append(NL).append("</nav>").append(NL)
        },
        extraNs = """ xmlns:epub="http://www.idpf.org/2007/ops"""",
    )

    private fun ncx(
        meta: ExportMeta,
        chapters: List<Pair<String, String>>,
    ) = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append(NL)
        append("""<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">""").append(NL)
        append("<head>").append(NL)
        append("""<meta name="dtb:uid" content="${identifier(meta)}"/>""").append(NL)
        append("""<meta name="dtb:depth" content="1"/>""").append(NL)
        append("""<meta name="dtb:totalPageCount" content="0"/>""").append(NL)
        append("""<meta name="dtb:maxPageNumber" content="0"/>""").append(NL)
        append("</head>").append(NL)
        append("<docTitle><text>").append(Xml.escape(meta.title)).append("</text></docTitle>").append(NL)
        append("<navMap>").append(NL)
        for ((n, entry) in chapters.withIndex()) {
            val (file, title) = entry
            append("""<navPoint id="nav-${n + 1}" playOrder="${n + 1}">""")
            append("<navLabel><text>").append(Xml.escape(title)).append("</text></navLabel>")
            append("""<content src="$file"/></navPoint>""").append(NL)
        }
        append("</navMap>").append(NL).append("</ncx>").append(NL)
    }

    private fun opf(
        meta: ExportMeta,
        chapters: List<Pair<String, String>>,
    ) = buildString {
        val modified =
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
                .apply { timeZone = TimeZone.getTimeZone("UTC") }
                .format(now())
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append(NL)
        append(
            """<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="bookid" xml:lang="${Xml.escape(
                meta.language,
            )}">""",
        )
        append(NL)
        append("""<metadata xmlns:dc="http://purl.org/dc/elements/1.1/">""").append(NL)
        append("""<dc:identifier id="bookid">${identifier(meta)}</dc:identifier>""").append(NL)
        append("<dc:title>").append(Xml.escape(meta.title)).append("</dc:title>").append(NL)
        for (a in meta.authors) append("<dc:creator>").append(Xml.escape(a)).append("</dc:creator>").append(NL)
        append("<dc:language>").append(Xml.escape(meta.language)).append("</dc:language>").append(NL)
        meta.processingNote?.let {
            append(
                "<dc:description>",
            ).append(Xml.escape(it)).append("</dc:description>").append(NL)
        }
        append("""<meta property="dcterms:modified">$modified</meta>""").append(NL)
        if (meta.cover != null) append("""<meta name="cover" content="cover-image"/>""").append(NL)
        append("</metadata>").append(NL)

        append("<manifest>").append(NL)
        append("""<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>""").append(NL)
        append("""<item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>""").append(NL)
        append("""<item id="css" href="style.css" media-type="text/css"/>""").append(NL)
        meta.cover?.let {
            append(
                """<item id="cover-image" href="images/cover.${it.extension}" media-type="${it.mimeType}" properties="cover-image"/>""",
            )
            append(NL)
            append("""<item id="cover" href="cover.xhtml" media-type="application/xhtml+xml"/>""").append(NL)
        }
        append("""<item id="title" href="title.xhtml" media-type="application/xhtml+xml"/>""").append(NL)
        for ((n, entry) in chapters.withIndex()) {
            append("""<item id="c${n + 1}" href="${entry.first}" media-type="application/xhtml+xml"/>""").append(NL)
        }
        append("</manifest>").append(NL)

        append("""<spine toc="ncx">""").append(NL)
        if (meta.cover != null) append("""<itemref idref="cover" linear="yes"/>""").append(NL)
        append("""<itemref idref="title"/>""").append(NL)
        append("""<itemref idref="nav" linear="no"/>""").append(NL)
        for (n in chapters.indices) append("""<itemref idref="c${n + 1}"/>""").append(NL)
        append("</spine>").append(NL)
        append("</package>").append(NL)
    }

    private companion object {
        const val NL = "\n"

        val CONTAINER =
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
              <rootfiles>
                <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
              </rootfiles>
            </container>
            """.trimIndent() + NL

        val CSS =
            """
            body { margin: 0 5%; line-height: 1.5; text-align: left; }
            h1 { text-align: center; font-size: 1.5em; font-weight: bold; margin: 1.5em 0 1em; }
            h2 { text-align: center; font-size: 1.15em; font-weight: bold; margin: 1.5em 0 0.75em; }
            p { margin: 0 0 0.8em; text-indent: 0; }
            .cover { text-align: center; margin: 0; padding: 0; }
            .cover img { max-width: 100%; max-height: 100%; }
            .titlepage { text-align: center; margin-top: 25%; }
            .titlepage h1 { font-size: 1.8em; }
            .author { text-align: center; font-size: 1.15em; margin-top: 1em; }
            .note { text-align: center; font-size: 0.85em; font-style: italic; margin-top: 3em; }
            """.trimIndent() + NL
    }
}
