package app.sachnoi.core.data

import app.sachnoi.parser.api.ChapterImage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** An illustration saved on disk, with where it sits in its chapter (see [ChapterImage]). */
class StoredImage(
    val file: File,
    val afterParagraph: Int,
    val afterText: String?,
    val alt: String,
)

/**
 * Chapter images extracted from a book, kept apart from the text: `files/images-v1/<bookId>/`
 * holds `<chapter>-<n>.<ext>` and an index `<chapter>.json` written last, so a chapter whose index
 * exists is complete. The text cache never sees images; hiding them in the audio reading mode
 * changes nothing here.
 */
class ChapterImageStore(
    filesDir: File,
) {
    private val root = File(filesDir, "images-v$VERSION")

    private fun dir(bookId: String) = File(root, bookId)

    /** The images of [chapter], or null when it was never extracted. */
    fun read(
        bookId: String,
        chapter: Int,
    ): List<StoredImage>? {
        val index = File(dir(bookId), "$chapter.json")
        if (!index.isFile) return null
        return runCatching {
            val array = JSONArray(index.readText())
            (0 until array.length())
                .map { array.getJSONObject(it) }
                .map { o ->
                    StoredImage(
                        file = File(dir(bookId), o.getString("f")),
                        afterParagraph = o.getInt("p"),
                        afterText = if (o.isNull("t")) null else o.getString("t"),
                        alt = o.optString("a"),
                    )
                }.filter { it.file.isFile }
        }.getOrNull()
    }

    /** Saves [images] (with their encoded bytes) of [chapter] and returns them as stored. */
    fun write(
        bookId: String,
        chapter: Int,
        images: List<Pair<ChapterImage, ByteArray>>,
    ): List<StoredImage> {
        val dir = dir(bookId).apply { mkdirs() }
        val stored =
            images.mapIndexed { i, (image, bytes) ->
                val file = File(dir, "$chapter-$i.${image.extension}")
                file.writeBytes(bytes)
                StoredImage(file, image.afterParagraph, image.afterText, image.alt)
            }
        val array = JSONArray()
        for (s in stored) {
            array.put(
                JSONObject()
                    .put("f", s.file.name)
                    .put("p", s.afterParagraph)
                    .put("t", s.afterText ?: JSONObject.NULL)
                    .put("a", s.alt),
            )
        }
        val tmp = File(dir, "$chapter.json.${System.nanoTime()}.tmp")
        tmp.writeText(array.toString())
        val index = File(dir, "$chapter.json")
        if (!tmp.renameTo(index)) {
            tmp.copyTo(index, overwrite = true)
            tmp.delete()
        }
        return stored
    }

    fun delete(bookId: String) {
        dir(bookId).deleteRecursively()
    }

    private companion object {
        const val VERSION = 1
    }
}
