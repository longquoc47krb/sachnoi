package app.sachnoi.parser.pdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition

/**
 * Runs PDFBox's text extraction on one page and records words with glyph positions instead of
 * plain text, for [PdfLayout]. Word order, word breaks, diacritic merging and paragraph
 * detection stay PDFBox's own.
 */
internal class LayoutStripper : PDFTextStripper() {
    private val lines = ArrayList<LayoutLine>()
    private val words = ArrayList<LayoutWord>()

    fun page(
        document: PDDocument,
        pageIndex: Int,
    ): LayoutPage {
        lines.clear()
        words.clear()
        startPage = pageIndex + 1
        endPage = pageIndex + 1
        getText(document)
        endLine()
        val box = document.getPage(pageIndex).cropBox
        val rotated = document.getPage(pageIndex).rotation % 180 != 0
        return LayoutPage(
            width = if (rotated) box.height else box.width,
            height = if (rotated) box.width else box.height,
            lines = lines.toList(),
        )
    }

    override fun writeString(
        text: String,
        textPositions: MutableList<TextPosition>,
    ) {
        words +=
            LayoutWord(
                text,
                textPositions.map {
                    LayoutGlyph(
                        it.unicode,
                        it.xDirAdj,
                        it.xDirAdj + it.widthDirAdj,
                        it.yDirAdj,
                        it.fontSizeInPt.takeIf { s -> s > 0 } ?: it.heightDir,
                    )
                },
            )
    }

    override fun writeLineSeparator() = endLine()

    override fun writeParagraphEnd() {
        endLine()
        lines.lastOrNull()?.endsParagraph = true
    }

    override fun writePageEnd() = endLine()

    private fun endLine() {
        if (words.isEmpty()) return
        lines += LayoutLine(words.toList(), endsParagraph = false)
        words.clear()
    }
}
