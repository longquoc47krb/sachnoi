package app.sachnoi.core.data

import android.content.Context
import app.sachnoi.core.model.BookFormat
import app.sachnoi.parser.api.BookParser
import app.sachnoi.parser.api.UnsupportedBookException
import app.sachnoi.parser.epub.EpubParser
import app.sachnoi.parser.epub.HtmlParser
import app.sachnoi.parser.mobi.MobiParser
import app.sachnoi.parser.pdf.PdfParser
import app.sachnoi.parser.txt.DocxParser
import app.sachnoi.parser.txt.TxtParser
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Picks the parser for a file. New formats (TXT, MOBI, DOCX…) register here. */
@Singleton
class BookParsers
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        private val epub by lazy { EpubParser() }
        private val pdf by lazy { PdfParser(context) }
        private val txt by lazy { TxtParser() }
        private val mobi by lazy { MobiParser() }
        private val docx by lazy { DocxParser() }
        private val html by lazy { HtmlParser() }

        val supportedFormats: Set<BookFormat> =
            setOf(BookFormat.EPUB, BookFormat.PDF, BookFormat.TXT, BookFormat.MOBI, BookFormat.DOCX, BookFormat.HTML)

        /** MIME types offered in the system file picker. */
        val mimeTypes: Array<String> =
            arrayOf(
                "application/epub+zip",
                "application/pdf",
                "text/plain",
                "application/x-mobipocket-ebook",
                "application/vnd.amazon.ebook",
                "application/vnd.amazon.mobi8-ebook",
                DOCX_MIME,
                "text/html",
                "application/xhtml+xml",
                // Many file managers report .azw3 (and sometimes .mobi) as generic binary.
                "application/octet-stream",
            )

        fun parserFor(format: BookFormat): BookParser =
            when (format) {
                BookFormat.EPUB -> epub
                BookFormat.PDF -> pdf
                BookFormat.TXT -> txt
                BookFormat.MOBI -> mobi
                BookFormat.DOCX -> docx
                BookFormat.HTML -> html
                else -> throw UnsupportedBookException("Chưa hỗ trợ định dạng ${format.name}")
            }

        companion object {
            const val DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        }

        fun parserFor(file: File): BookParser =
            parserFor(
                BookFormat.fromFileName(file.name)
                    ?: throw UnsupportedBookException("Không nhận ra định dạng của ${file.name}"),
            )
    }
