package app.sachnoi.feature.reader.export

import kotlinx.coroutines.ensureActive
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

/**
 * A Word document (Office Open XML): a first page with the cover, title, author and how the text
 * was produced; every chapter on a new page under a centred, bold "Heading 1" (so Word's
 * navigation pane lists them); topic headings as "Heading 2"; justified Times New Roman 13 pt
 * body; page numbers centred in the footer from the second page on. A4 page.
 */
class DocxWriter(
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
        zip.text("[Content_Types].xml", contentTypes(meta))
        zip.text("_rels/.rels", ROOT_RELS)
        zip.text("docProps/core.xml", core(meta))
        zip.text("docProps/app.xml", APP)
        zip.text("word/_rels/document.xml.rels", documentRels(meta))
        zip.text("word/styles.xml", STYLES)
        zip.text("word/settings.xml", SETTINGS)
        zip.text("word/footer1.xml", FOOTER)
        meta.cover?.let { zip.bytes("word/media/cover.${it.extension}", it.bytes) }

        zip.putNextEntry(ZipEntry("word/document.xml"))
        zip.raw(DOCUMENT_START)
        zip.raw(titlePage(meta))
        for (i in 0 until chapterCount) {
            coroutineContext.ensureActive()
            chapter(i)?.let { zip.raw(chapterXml(it)) }
            onChapter(i + 1)
        }
        zip.raw(DOCUMENT_END)
        zip.closeEntry()
        zip.finish()
        zip.flush()
    }

    private fun ZipOutputStream.raw(s: String) = write(s.toByteArray(Charsets.UTF_8))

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

    private fun paragraph(
        style: String,
        text: String,
        pageBreakBefore: Boolean = false,
    ) = buildString {
        append("<w:p><w:pPr><w:pStyle w:val=\"").append(style).append("\"/>")
        if (pageBreakBefore) append("<w:pageBreakBefore/>")
        append("</w:pPr><w:r><w:t xml:space=\"preserve\">").append(Xml.escape(text)).append("</w:t></w:r></w:p>")
    }

    private fun titlePage(meta: ExportMeta) =
        buildString {
            meta.cover?.let { append(coverParagraph(it)) }
            append(paragraph("Title", meta.title))
            if (meta.authors.isNotEmpty()) append(paragraph("Author", meta.authors.joinToString(", ")))
            meta.processingNote?.let { append(paragraph("Note", it)) }
        }

    private fun chapterXml(c: ExportChapter) =
        buildString {
            var first = true
            c.heading?.let {
                append(paragraph("Heading1", it, pageBreakBefore = true))
                first = false
            }
            for (b in c.blocks) {
                append(paragraph(if (b.heading) "Heading2" else "BodyText", b.text, pageBreakBefore = first))
                first = false
            }
        }

    /** The cover, centred, at most [MAX_COVER_WIDTH] × [MAX_COVER_HEIGHT] EMU, aspect kept. */
    private fun coverParagraph(cover: ExportImage): String {
        val w = cover.width.coerceAtLeast(1).toDouble()
        val h = cover.height.coerceAtLeast(1).toDouble()
        val scale = minOf(MAX_COVER_WIDTH / w, MAX_COVER_HEIGHT / h)
        val cx = (w * scale).toLong()
        val cy = (h * scale).toLong()
        val name = "cover.${cover.extension}"
        return "<w:p><w:pPr><w:pStyle w:val=\"Cover\"/></w:pPr><w:r><w:drawing>" +
            "<wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">" +
            "<wp:extent cx=\"$cx\" cy=\"$cy\"/><wp:docPr id=\"1\" name=\"Cover\"/>" +
            "<wp:cNvGraphicFramePr><a:graphicFrameLocks noChangeAspect=\"1\"/></wp:cNvGraphicFramePr>" +
            "<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">" +
            "<pic:pic><pic:nvPicPr><pic:cNvPr id=\"0\" name=\"$name\"/><pic:cNvPicPr/></pic:nvPicPr>" +
            "<pic:blipFill><a:blip r:embed=\"rIdCover\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>" +
            "<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm>" +
            "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic>" +
            "</a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>"
    }

    private fun contentTypes(meta: ExportMeta) =
        buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
            append(
                """<Default Extension="rels" """ +
                    """ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""",
            )
            append("""<Default Extension="xml" ContentType="application/xml"/>""")
            meta.cover?.let { append("""<Default Extension="${it.extension}" ContentType="${it.mimeType}"/>""") }
            append(
                """<Override PartName="/word/document.xml" """ +
                    """ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml""" +
                    """.document.main+xml"/>""",
            )
            append(
                """<Override PartName="/word/styles.xml" """ +
                    """ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>""",
            )
            append(
                """<Override PartName="/word/settings.xml" """ +
                    """ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.settings+xml"/>""",
            )
            append(
                """<Override PartName="/word/footer1.xml" """ +
                    """ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml"/>""",
            )
            append(
                """<Override PartName="/docProps/core.xml" """ +
                    """ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>""",
            )
            append(
                """<Override PartName="/docProps/app.xml" """ +
                    """ContentType="application/vnd.openxmlformats-officedocument.extended-properties+xml"/>""",
            )
            append("</Types>")
        }

    private fun documentRels(meta: ExportMeta) =
        buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
            append("""<Relationship Id="rIdStyles" Type="$R/styles" Target="styles.xml"/>""")
            append("""<Relationship Id="rIdSettings" Type="$R/settings" Target="settings.xml"/>""")
            append("""<Relationship Id="rIdFooter" Type="$R/footer" Target="footer1.xml"/>""")
            meta.cover?.let {
                append(
                    """<Relationship Id="rIdCover" Type="$R/image" Target="media/cover.${it.extension}"/>""",
                )
            }
            append("</Relationships>")
        }

    private fun core(meta: ExportMeta) =
        buildString {
            val created =
                SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
                    .apply { timeZone = TimeZone.getTimeZone("UTC") }
                    .format(now())
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append(
                """<cp:coreProperties """ +
                    """xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" """ +
                    """xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:dcterms="http://purl.org/dc/terms/" """ +
                    """xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">""",
            )
            append("<dc:title>").append(Xml.escape(meta.title)).append("</dc:title>")
            if (meta.authors.isNotEmpty()) {
                append(
                    "<dc:creator>",
                ).append(Xml.escape(meta.authors.joinToString(", "))).append("</dc:creator>")
            }
            append("<dc:language>").append(Xml.escape(meta.language)).append("</dc:language>")
            meta.processingNote?.let { append("<dc:description>").append(Xml.escape(it)).append("</dc:description>") }
            append("""<dcterms:created xsi:type="dcterms:W3CDTF">$created</dcterms:created>""")
            append("""<dcterms:modified xsi:type="dcterms:W3CDTF">$created</dcterms:modified>""")
            append("</cp:coreProperties>")
        }

    private companion object {
        const val R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

        /** 12 cm × 13 cm in English Metric Units (360 000 per cm). */
        const val MAX_COVER_WIDTH = 4_320_000.0
        const val MAX_COVER_HEIGHT = 4_680_000.0

        const val ROOT_RELS =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                """<Relationship Id="rId1" Type="$R/officeDocument" Target="word/document.xml"/>""" +
                """<Relationship Id="rId2" """ +
                """Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" """ +
                """Target="docProps/core.xml"/>""" +
                """<Relationship Id="rId3" Type="$R/extended-properties" Target="docProps/app.xml"/>""" +
                """</Relationships>"""

        const val APP =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<Properties xmlns="http://schemas.openxmlformats.org/officeDocument/2006/extended-properties">""" +
                """<Application>Sách nói</Application></Properties>"""

        const val DOCUMENT_START =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" """ +
                """xmlns:r="$R" """ +
                """xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" """ +
                """xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" """ +
                """xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture"><w:body>"""

        /** A4, margins 2 cm (3 cm on the binding side); no page number on the first page. */
        const val DOCUMENT_END =
            """<w:sectPr><w:footerReference w:type="default" r:id="rIdFooter"/>""" +
                """<w:pgSz w:w="11906" w:h="16838"/>""" +
                """<w:pgMar w:top="1134" w:right="1134" w:bottom="1134" w:left="1701" w:header="567" """ +
                """w:footer="567" w:gutter="0"/>""" +
                """<w:titlePg/></w:sectPr></w:body></w:document>"""

        const val FOOTER =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<w:ftr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">""" +
                """<w:p><w:pPr><w:pStyle w:val="Footer"/></w:pPr>""" +
                """<w:fldSimple w:instr=" PAGE "><w:r><w:t>1</w:t></w:r></w:fldSimple></w:p></w:ftr>"""

        const val SETTINGS =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<w:settings xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">""" +
                """<w:defaultTabStop w:val="720"/><w:characterSpacingControl w:val="doNotCompress"/>""" +
                """<w:compat><w:compatSetting w:name="compatibilityMode" """ +
                """w:uri="http://schemas.microsoft.com/office/word" w:val="15"/>""" +
                """</w:compat></w:settings>"""

        private const val FONT =
            """<w:rFonts w:ascii="Times New Roman" w:hAnsi="Times New Roman" w:eastAsia="Times New Roman" """ +
                """w:cs="Times New Roman"/>"""

        const val STYLES =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">""" +
                """<w:docDefaults><w:rPrDefault><w:rPr>$FONT<w:sz w:val="26"/><w:szCs w:val="26"/>""" +
                """<w:lang w:val="vi-VN" w:eastAsia="vi-VN" w:bidi="ar-SA"/></w:rPr></w:rPrDefault>""" +
                """<w:pPrDefault><w:pPr><w:spacing w:after="120" w:line="300" w:lineRule="auto"/></w:pPr>""" +
                """</w:pPrDefault>""" +
                """</w:docDefaults>""" +
                """<w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/>""" +
                """<w:qFormat/></w:style>""" +
                """<w:style w:type="paragraph" w:styleId="BodyText"><w:name w:val="Body Text"/>""" +
                """<w:basedOn w:val="Normal"/>""" +
                """<w:qFormat/><w:pPr><w:jc w:val="both"/></w:pPr></w:style>""" +
                """<w:style w:type="paragraph" w:styleId="Title"><w:name w:val="Title"/><w:basedOn w:val="Normal"/>""" +
                """<w:next w:val="Author"/><w:qFormat/><w:pPr><w:spacing w:before="480" w:after="240"/>""" +
                """<w:jc w:val="center"/></w:pPr>""" +
                """<w:rPr><w:b/><w:bCs/><w:sz w:val="44"/><w:szCs w:val="44"/></w:rPr></w:style>""" +
                """<w:style w:type="paragraph" w:customStyle="1" w:styleId="Author"><w:name w:val="Author"/>""" +
                """<w:basedOn w:val="Normal"/>""" +
                """<w:qFormat/><w:pPr><w:jc w:val="center"/></w:pPr><w:rPr><w:sz w:val="30"/>""" +
                """<w:szCs w:val="30"/></w:rPr></w:style>""" +
                """<w:style w:type="paragraph" w:customStyle="1" w:styleId="Note"><w:name w:val="Processing Note"/>""" +
                """<w:basedOn w:val="Normal"/><w:pPr><w:spacing w:before="480"/><w:jc w:val="center"/></w:pPr>""" +
                """<w:rPr><w:i/><w:iCs/><w:color w:val="595959"/><w:sz w:val="20"/><w:szCs w:val="20"/></w:rPr>""" +
                """</w:style>""" +
                """<w:style w:type="paragraph" w:customStyle="1" w:styleId="Cover"><w:name w:val="Cover"/>""" +
                """<w:basedOn w:val="Normal"/>""" +
                """<w:pPr><w:jc w:val="center"/></w:pPr></w:style>""" +
                """<w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/>""" +
                """<w:basedOn w:val="Normal"/>""" +
                """<w:next w:val="BodyText"/><w:qFormat/><w:pPr><w:keepNext/><w:keepLines/>""" +
                """<w:spacing w:before="240" w:after="360"/>""" +
                """<w:jc w:val="center"/><w:outlineLvl w:val="0"/></w:pPr>""" +
                """<w:rPr><w:b/><w:bCs/><w:sz w:val="32"/><w:szCs w:val="32"/></w:rPr></w:style>""" +
                """<w:style w:type="paragraph" w:styleId="Heading2"><w:name w:val="heading 2"/>""" +
                """<w:basedOn w:val="Normal"/>""" +
                """<w:next w:val="BodyText"/><w:qFormat/><w:pPr><w:keepNext/><w:keepLines/>""" +
                """<w:spacing w:before="240" w:after="120"/>""" +
                """<w:jc w:val="center"/><w:outlineLvl w:val="1"/></w:pPr>""" +
                """<w:rPr><w:b/><w:bCs/><w:sz w:val="28"/><w:szCs w:val="28"/></w:rPr></w:style>""" +
                """<w:style w:type="paragraph" w:styleId="Footer"><w:name w:val="footer"/>""" +
                """<w:basedOn w:val="Normal"/>""" +
                """<w:pPr><w:spacing w:after="0"/><w:jc w:val="center"/></w:pPr><w:rPr><w:sz w:val="22"/>""" +
                """<w:szCs w:val="22"/></w:rPr></w:style>""" +
                """</w:styles>"""
    }
}
