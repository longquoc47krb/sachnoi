package app.sachnoi.core.data.spellcheck

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** How far the spelling check of a chapter got: paragraphs `[0, checked)` are done. */
data class SpellProgress(
    val checked: Int,
    val total: Int,
    /** Suggestions found and not yet applied or dismissed. */
    val fixes: List<SpellFix>,
) {
    val complete: Boolean get() = checked >= total
}

/**
 * Saved progress of the AI spelling check, per chapter, so a check stopped by the AI (quota, rate
 * limit, no network) or by the reader goes on from where it stopped instead of sending the
 * chapter again: `files/overrides/<book>/spellcheck/<chapter>.json` (deleted with the book).
 *
 * Progress is kept only while the paragraphs not checked yet are unchanged ([SpellProgressCodec.key]):
 * applying fixes changes only checked paragraphs, a hand edit or new OCR text starts over.
 */
@Singleton
class SpellCheckProgress
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        private fun file(
            bookId: String,
            chapter: Int,
        ) = File(context.filesDir, "overrides/$bookId/spellcheck/$chapter.json")

        /** The saved progress for [paragraphs] (the chapter as it is now), or null. */
        @Synchronized
        fun load(
            bookId: String,
            chapter: Int,
            paragraphs: List<String>,
        ): SpellProgress? {
            val f = file(bookId, chapter)
            if (!f.isFile) return null
            return runCatching { SpellProgressCodec.decode(f.readText(), paragraphs) }.getOrNull()
        }

        @Synchronized
        fun save(
            bookId: String,
            chapter: Int,
            paragraphs: List<String>,
            progress: SpellProgress,
        ) {
            val f = file(bookId, chapter)
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(SpellProgressCodec.encode(progress, paragraphs))
            if (!tmp.renameTo(f)) {
                tmp.copyTo(f, overwrite = true)
                tmp.delete()
            }
        }

        @Synchronized
        fun clear(
            bookId: String,
            chapter: Int,
        ) {
            file(bookId, chapter).delete()
        }
    }

/** JSON form of [SpellProgress]; pure, for tests. */
internal object SpellProgressCodec {
    /** Fingerprint of the paragraphs still to check (and their count): progress is valid only for them. */
    fun key(
        paragraphs: List<String>,
        checked: Int,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(paragraphs.size.toString().toByteArray())
        for (p in paragraphs.drop(checked)) {
            digest.update(0)
            digest.update(p.toByteArray(Charsets.UTF_8))
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun encode(
        progress: SpellProgress,
        paragraphs: List<String>,
    ): String =
        JSONObject()
            .put("key", key(paragraphs, progress.checked))
            .put("checked", progress.checked)
            .put("total", progress.total)
            .put(
                "fixes",
                JSONArray(
                    progress.fixes.map {
                        JSONObject()
                            .put("p", it.paragraph)
                            .put("original", it.original)
                            .put("corrected", it.corrected)
                            .put("kind", it.kind.name)
                            .put("reason", it.reason)
                    },
                ),
            ).toString()

    /** The progress in [json], or null when [paragraphs] changed where it was not checked yet. */
    fun decode(
        json: String,
        paragraphs: List<String>,
    ): SpellProgress? {
        val o = JSONObject(json)
        val checked = o.getInt("checked")
        if (o.getInt("total") != paragraphs.size || checked !in 0..paragraphs.size) return null
        if (o.getString("key") != key(paragraphs, checked)) return null
        val array = o.optJSONArray("fixes") ?: JSONArray()
        val fixes =
            (0 until array.length()).map { i ->
                val f = array.getJSONObject(i)
                SpellFix(
                    paragraph = f.getInt("p"),
                    original = f.getString("original"),
                    corrected = f.getString("corrected"),
                    kind = runCatching { SpellFixKind.valueOf(f.getString("kind")) }.getOrDefault(SpellFixKind.TEXT),
                    reason = f.optString("reason"),
                )
            }
        // A suggestion whose words are no longer there (the reader changed them) is dropped.
        return SpellProgress(checked, paragraphs.size, SpellFixes.valid(paragraphs, fixes))
    }
}
