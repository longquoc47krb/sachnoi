package app.sachnoi.core.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Text that replaces what the parser extracts, kept apart from [ChapterTextStore] so it survives
 * cache rebuilds:
 * - `ocr/<page>.txt`: OCR of a PDF page, in the page format the PDF cleaner reads;
 * - `edit/<chapter>.txt`: a chapter the user corrected by hand (final text, one paragraph per line).
 */
@Singleton
class BookTextOverrides
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        private fun dir(
            bookId: String,
            kind: String,
        ) = File(context.filesDir, "overrides/$bookId/$kind")

        fun ocrPage(
            bookId: String,
            page: Int,
        ): String? = File(dir(bookId, OCR), "$page.txt").takeIf { it.isFile }?.readText()

        fun hasOcrPage(
            bookId: String,
            page: Int,
        ): Boolean = File(dir(bookId, OCR), "$page.txt").isFile

        fun ocrPageCount(bookId: String): Int = dir(bookId, OCR).listFiles { f -> f.extension == "txt" }?.size ?: 0

        fun writeOcrPage(
            bookId: String,
            page: Int,
            text: String,
        ) = write(File(dir(bookId, OCR), "$page.txt"), text)

        fun clearOcr(bookId: String) {
            dir(bookId, OCR).deleteRecursively()
        }

        fun edit(
            bookId: String,
            chapter: Int,
        ): String? = File(dir(bookId, EDIT), "$chapter.txt").takeIf { it.isFile }?.readText()

        fun writeEdit(
            bookId: String,
            chapter: Int,
            text: String,
        ) = write(File(dir(bookId, EDIT), "$chapter.txt"), text)

        fun deleteEdit(
            bookId: String,
            chapter: Int,
        ) {
            File(dir(bookId, EDIT), "$chapter.txt").delete()
        }

        fun delete(bookId: String) {
            File(context.filesDir, "overrides/$bookId").deleteRecursively()
        }

        private fun write(
            target: File,
            text: String,
        ) {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }

        private companion object {
            const val OCR = "ocr"
            const val EDIT = "edit"
        }
    }
