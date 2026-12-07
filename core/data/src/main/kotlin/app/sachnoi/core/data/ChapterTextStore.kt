package app.sachnoi.core.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cleaned, NFC chapter text on disk: `files/text-v<N>/<bookId>/<chapter>.txt`, one paragraph
 * per line. PDF extraction costs ~75 ms per page, so each chapter is extracted once.
 * Bump [VERSION] when parsing or cleaning changes so old caches are rebuilt.
 */
@Singleton
class ChapterTextStore
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        private val root get() = File(context.filesDir, "text-v$VERSION")

        private fun file(
            bookId: String,
            chapter: Int,
        ) = File(File(root, bookId), "$chapter.txt")

        fun read(
            bookId: String,
            chapter: Int,
        ): String? = file(bookId, chapter).takeIf { it.isFile }?.readText()

        fun write(
            bookId: String,
            chapter: Int,
            text: String,
        ) {
            val target = file(bookId, chapter)
            target.parentFile?.mkdirs()
            // One temp file per write: the same chapter can be written at once by the background
            // extraction and by the reader opening it, and a shared name made one lose its file.
            val tmp = File(target.parentFile, "${target.name}.${System.nanoTime()}.tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }

        /** Size of each of [count] chapters, or null while any is not extracted yet. */
        fun sizes(
            bookId: String,
            count: Int,
        ): List<Long>? = (0 until count).map { file(bookId, it).takeIf { f -> f.isFile }?.length() ?: return null }

        fun cachedChapters(bookId: String): Int = File(root, bookId).listFiles { f -> f.extension == "txt" }?.size ?: 0

        fun delete(bookId: String) {
            File(root, bookId).deleteRecursively()
        }

        /** Removes caches written by older versions of the cleaner. */
        fun pruneOldVersions() {
            context.filesDir
                .listFiles { f -> f.isDirectory && f.name.startsWith("text-v") && f.name != root.name }
                ?.forEach { it.deleteRecursively() }
        }

        private companion object {
            const val VERSION = 6
        }
    }
