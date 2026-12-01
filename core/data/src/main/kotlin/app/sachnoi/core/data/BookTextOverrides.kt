package app.sachnoi.core.data

import android.content.Context
import app.sachnoi.text.normalizer.HeadingDecision
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Text that replaces what the parser extracts, kept apart from [ChapterTextStore] so it survives
 * cache rebuilds:
 * - `ocr/<page>.txt`: OCR of a PDF page, in the page format the PDF cleaner reads;
 * - `edit/<chapter>.txt`: a chapter the user corrected by hand (final text, one paragraph per line);
 * - `headings.json`: the reader's decisions on topic headings, per chapter and exact line;
 * - `spell/<chapter>`: an empty marker: AI spelling fixes were applied to that chapter's edit.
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
            // The spelling fixes lived in the edit: they are gone with it.
            File(dir(bookId, SPELL), chapter.toString()).delete()
        }

        /** Records that AI spelling fixes were applied to [chapter]'s edit. */
        fun markSpellChecked(
            bookId: String,
            chapter: Int,
        ) = write(File(dir(bookId, SPELL), chapter.toString()), "")

        /** Chapters whose text holds applied AI spelling fixes. */
        fun spellCheckedChapters(bookId: String): Set<Int> =
            dir(bookId, SPELL)
                .listFiles()
                ?.mapNotNull { it.name.toIntOrNull() }
                ?.toSet()
                .orEmpty()

        /** The reader's heading decisions for [bookId]: (chapter, line) → decision. */
        @Synchronized
        fun headingDecisions(bookId: String): Map<Pair<Int, String>, HeadingDecision> {
            val file = File(context.filesDir, "overrides/$bookId/$HEADINGS")
            if (!file.isFile) return emptyMap()
            return runCatching {
                val array = JSONArray(file.readText())
                (0 until array.length()).associate { i ->
                    val o = array.getJSONObject(i)
                    (o.getInt("chapter") to o.getString("line")) to
                        HeadingDecision(o.getInt("start"), o.getInt("end"), o.getBoolean("heading"))
                }
            }.getOrDefault(emptyMap())
        }

        /** Saves (or with null, forgets) the decision for [line] of [chapter]. */
        @Synchronized
        fun setHeadingDecision(
            bookId: String,
            chapter: Int,
            line: String,
            decision: HeadingDecision?,
        ) {
            val all = headingDecisions(bookId).toMutableMap()
            if (decision == null) all.remove(chapter to line) else all[chapter to line] = decision
            val array = JSONArray()
            all.forEach { (key, d) ->
                array.put(
                    JSONObject()
                        .put("chapter", key.first)
                        .put("line", key.second)
                        .put("start", d.start)
                        .put("end", d.end)
                        .put("heading", d.heading),
                )
            }
            write(File(context.filesDir, "overrides/$bookId/$HEADINGS"), array.toString())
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
            const val SPELL = "spell"
            const val HEADINGS = "headings.json"
        }
    }
