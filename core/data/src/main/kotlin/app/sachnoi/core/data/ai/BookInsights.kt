package app.sachnoi.core.data.ai

import android.content.Context
import app.sachnoi.core.common.ApplicationScope
import app.sachnoi.core.data.LibraryRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** A person in a chapter and what they do in it. */
data class InsightCharacter(
    val name: String,
    val role: String,
)

/** What the AI wrote about one chapter: summary, analysis and reflections. */
data class ChapterInsight(
    val summary: String,
    val keyPoints: List<String>,
    val characters: List<InsightCharacter>,
    val themes: List<String>,
    val analysis: String,
    val reflection: String,
    val model: String?,
    val createdAt: Long,
    /** The chapter's text changed since: the insight may no longer fit it. */
    val stale: Boolean = false,
)

/** What the AI wrote about the whole book, from the chapter summaries. */
data class BookOverview(
    val overview: String,
    val themes: List<String>,
    val characters: List<InsightCharacter>,
    val reflection: String,
    /** How many chapter summaries it was made from. */
    val chapters: Int,
    val createdAt: Long,
)

/** A background run analysing chapters of a book one by one. */
data class InsightRun(
    val running: Boolean,
    /** Chapter being analysed now. */
    val chapter: Int? = null,
    val done: Int = 0,
    val total: Int = 0,
    /** Why the run stopped early (AI quota, no network…), for the reader. */
    val error: String? = null,
    val retryAt: Long? = null,
)

/**
 * Chapter summaries, analysis and reflections written by the AI (OpenRouter, the reader's key),
 * on request only. One request per chapter gives all three (a long chapter is first summarised in
 * parts). Results are kept on the phone (`files/overrides/<book>/insights/`, deleted with the
 * book) so reading them again costs nothing; a result whose chapter text changed is marked stale.
 *
 * The text sent is the chapter as the reader shows it (hand corrections and OCR included).
 */
@Singleton
class BookInsights
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val library: LibraryRepository,
        private val ai: OpenRouterClient,
        private val activity: AiActivity,
        @ApplicationScope private val appScope: CoroutineScope,
    ) {
        private val _runs = MutableStateFlow<Map<String, InsightRun>>(emptyMap())

        /** Runs per book (see [analyzeAll]). */
        val runs: StateFlow<Map<String, InsightRun>> = _runs.asStateFlow()
        private val jobs = HashMap<String, Job>()

        private val _changed = MutableStateFlow(0)

        /** Bumped when a result is saved, so screens reload. */
        val changed: StateFlow<Int> = _changed.asStateFlow()

        private fun dir(bookId: String) = File(context.filesDir, "overrides/$bookId/insights")

        /** The saved insight of [chapter], marked stale when the chapter's text changed since. */
        suspend fun saved(
            bookId: String,
            chapter: Int,
        ): ChapterInsight? =
            withContext(Dispatchers.IO) {
                val f = File(dir(bookId), "$chapter.json")
                if (!f.isFile) return@withContext null
                runCatching {
                    val o = JSONObject(f.readText())
                    val insight = InsightCodec.chapterFrom(o)
                    val text = runCatching { library.chapterText(bookId, chapter) }.getOrNull()
                    insight.copy(stale = text != null && o.optString("key") != key(text))
                }.getOrNull()
            }

        suspend fun overview(bookId: String): BookOverview? =
            withContext(Dispatchers.IO) {
                val f = File(dir(bookId), "book.json")
                if (!f.isFile) return@withContext null
                runCatching { InsightCodec.overviewFrom(JSONObject(f.readText())) }.getOrNull()
            }

        /** Asks the AI about one chapter and saves the answer. Null when the chapter has no text. */
        suspend fun analyze(
            bookId: String,
            chapter: Int,
            onProgress: (Float) -> Unit = {},
        ): ChapterInsight? {
            val text = library.chapterText(bookId, chapter).trim()
            if (text.isEmpty()) return null
            val book = library.book(bookId)
            val title = library.chapterTitles(bookId).getOrNull(chapter).orEmpty()
            val header =
                buildString {
                    append("Sách: ").append(book?.title.orEmpty())
                    book?.authors?.takeIf { it.isNotEmpty() }?.let { append(" — ").append(it.joinToString(", ")) }
                    append("\nChương ").append(chapter + 1)
                    if (title.isNotBlank()) append(": ").append(title)
                }
            var model: String? = null
            val parts = InsightCodec.parts(text.lines(), MAX_CHARS_PER_REQUEST)
            val body =
                if (parts.size == 1) {
                    "$header\n\nNỘI DUNG CHƯƠNG:\n$text"
                } else {
                    // Too long for one request: notes on each part first, then the chapter from the notes.
                    val notes =
                        parts.mapIndexed { i, part ->
                            val answer =
                                ai.completeJson(
                                    NOTES_PROMPT,
                                    "$header\nPhần ${i + 1}/${parts.size}:\n$part",
                                    TEMPERATURE,
                                ) {
                                    model = it
                                }
                            onProgress((i + 1f) / (parts.size + 1))
                            answer.optString("notes").trim()
                        }
                    "$header\n\nCHƯƠNG DÀI NÊN ĐƯỢC TÓM THEO TỪNG PHẦN, THEO ĐÚNG THỨ TỰ:\n" +
                        notes.mapIndexed { i, n -> "[Phần ${i + 1}] $n" }.joinToString("\n\n")
                }
            val answer = ai.completeJson(CHAPTER_PROMPT, body, TEMPERATURE) { model = it }
            val insight =
                InsightCodec
                    .chapterFrom(answer)
                    .copy(model = model ?: ai.settings.value.model, createdAt = System.currentTimeMillis())
            if (insight.summary.isBlank()) {
                throw AiException("Model trả lời không đủ nội dung; thử lại hoặc đổi model.", AiErrorKind.BUSY)
            }
            withContext(Dispatchers.IO) {
                write(File(dir(bookId), "$chapter.json"), InsightCodec.toJson(insight).put("key", key(text)))
            }
            onProgress(1f)
            _changed.update { it + 1 }
            return insight
        }

        /**
         * Analyses [chapters] one after another in the background (leaving the screen does not stop it).
         * Stops at the first AI failure that would hit the next chapters too (quota, key, network);
         * chapters already done stay saved. False when a run for this book is going on.
         */
        fun analyzeAll(
            bookId: String,
            chapters: List<Int>,
        ): Boolean =
            synchronized(jobs) {
                if (jobs[bookId]?.isActive == true || chapters.isEmpty()) return false
                setRun(bookId, InsightRun(running = true, total = chapters.size))
                jobs[bookId] =
                    appScope.launch {
                        var done = 0
                        try {
                            activity.track("AI đang phân tích các chương…") { shown ->
                                for (chapter in chapters) {
                                    setRun(bookId, InsightRun(true, chapter, done, chapters.size))
                                    analyze(bookId, chapter) { p -> shown((done + p) / chapters.size) }
                                    done++
                                }
                            }
                            setRun(bookId, InsightRun(false, null, done, chapters.size))
                        } catch (e: CancellationException) {
                            setRun(bookId, InsightRun(false, null, done, chapters.size, "Đã dừng."))
                            throw e
                        } catch (e: Exception) {
                            val retryAt = (e as? AiException)?.retryAt
                            setRun(
                                bookId,
                                InsightRun(
                                    false,
                                    null,
                                    done,
                                    chapters.size,
                                    "${e.message ?: e.javaClass.simpleName} Đã xong $done/${chapters.size} chương; " +
                                        "các chương đã phân tích được giữ lại.",
                                    retryAt,
                                ),
                            )
                        }
                    }
                true
            }

        fun stop(bookId: String) {
            synchronized(jobs) { jobs[bookId]?.cancel() }
        }

        /** Asks the AI about the whole book from the chapter summaries saved so far. */
        suspend fun summarizeBook(bookId: String): BookOverview {
            val count = library.book(bookId)?.chapterCount ?: 0
            val titles = library.chapterTitles(bookId)
            val summaries =
                (0 until count).mapNotNull { c ->
                    saved(bookId, c)?.let { c to it.summary }
                }
            if (summaries.isEmpty()) throw AiException("Chưa có chương nào được phân tích.", AiErrorKind.REJECTED)
            val book = library.book(bookId)
            val body =
                buildString {
                    append("Sách: ").append(book?.title.orEmpty())
                    book?.authors?.takeIf { it.isNotEmpty() }?.let { append(" — ").append(it.joinToString(", ")) }
                    append("\nĐã tóm tắt ")
                        .append(summaries.size)
                        .append('/')
                        .append(count)
                        .append(" chương.\n\n")
                    for ((c, s) in summaries) {
                        append("[Chương ").append(c + 1)
                        titles.getOrNull(c)?.takeIf { it.isNotBlank() }?.let { append(": ").append(it) }
                        append("] ").append(s).append("\n\n")
                    }
                }.take(MAX_CHARS_PER_REQUEST * 2)
            val answer =
                activity.track("AI đang tổng hợp cả sách…") { ai.completeJson(BOOK_PROMPT, body, TEMPERATURE) }
            val overview =
                InsightCodec
                    .overviewFrom(
                        answer,
                    ).copy(chapters = summaries.size, createdAt = System.currentTimeMillis())
            if (overview.overview.isBlank()) {
                throw AiException("Model trả lời không đủ nội dung; thử lại hoặc đổi model.", AiErrorKind.BUSY)
            }
            withContext(Dispatchers.IO) { write(File(dir(bookId), "book.json"), InsightCodec.toJson(overview)) }
            _changed.update { it + 1 }
            return overview
        }

        private fun setRun(
            bookId: String,
            run: InsightRun,
        ) = _runs.update { it + (bookId to run) }

        private fun key(text: String): String =
            MessageDigest
                .getInstance("SHA-256")
                .digest(text.trim().toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }

        private fun write(
            target: File,
            json: JSONObject,
        ) {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeText(json.toString())
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }

        private companion object {
            /** About 8 000 tokens of Vietnamese: fits the free models' context with room for the answer. */
            const val MAX_CHARS_PER_REQUEST = 24_000

            /** A little freedom so reflections do not read like a form; facts still come from the text. */
            const val TEMPERATURE = 0.4

            val CHAPTER_PROMPT =
                """
                Bạn là một biên tập viên văn học người Việt, đọc kỹ và viết rõ ràng.
                Đọc chương sách được đưa (hoặc các ghi chú tóm tắt theo từng phần của chương) và viết bằng tiếng Việt.
                Chỉ dựa vào nội dung được đưa; không bịa thêm chi tiết, tên người, sự kiện. Không chắc thì không viết.
                Chỉ trả về một đối tượng JSON, không viết gì khác:
                {"summary": "tóm tắt 5–8 câu, đúng diễn biến và ý chính của chương",
                 "key_points": ["3–6 sự kiện hoặc ý chính, mỗi mục một câu ngắn"],
                 "characters": [{"name": "tên nhân vật hoặc người được nhắc tới", "role": "vai trò, hành động của họ trong chương"}],
                 "themes": ["2–5 chủ đề, vấn đề chương đặt ra"],
                 "analysis": "phân tích 1–2 đoạn: ý nghĩa của chương, cách kể/lập luận, tính cách nhân vật, chi tiết đáng chú ý",
                 "reflection": "cảm nghĩ 1 đoạn của một người đọc chân thành: điều gì đọng lại, gợi suy ngẫm gì"}
                Sách không phải truyện (tự truyện, khảo cứu, kỹ năng…) thì "characters" là người được nhắc tới, có thể để trống.
                """.trimIndent()

            val NOTES_PROMPT =
                """
                Bạn tóm tắt một phần của một chương sách dài, bằng tiếng Việt, để sau đó tóm tắt cả chương.
                Giữ đúng diễn biến theo thứ tự, tên nhân vật, sự kiện, số liệu và ý quan trọng. Không bình luận, không bịa.
                Chỉ trả về JSON: {"notes": "ghi chú tóm tắt 8–15 câu"}
                """.trimIndent()

            val BOOK_PROMPT =
                """
                Bạn là một biên tập viên văn học người Việt. Dưới đây là tóm tắt từng chương của một cuốn sách
                (có thể chưa đủ mọi chương). Viết bằng tiếng Việt, chỉ dựa vào các tóm tắt này, không bịa.
                Chỉ trả về một đối tượng JSON, không viết gì khác:
                {"overview": "tổng quan cuốn sách 2–3 đoạn: nội dung, mạch chuyện hoặc lập luận chính",
                 "themes": ["các chủ đề lớn"],
                 "characters": [{"name": "nhân vật hoặc người chính", "role": "vai trò trong cả cuốn"}],
                 "reflection": "cảm nghĩ 1–2 đoạn của một người đọc về cả cuốn sách"}
                """.trimIndent()
        }
    }

/** JSON of insights, and splitting long chapters; pure, for tests. */
internal object InsightCodec {
    /** Paragraphs grouped into parts of at most [maxChars] (a longer paragraph is cut). */
    fun parts(
        paragraphs: List<String>,
        maxChars: Int,
    ): List<String> {
        val out = mutableListOf<String>()
        val current = StringBuilder()
        for (p in paragraphs.flatMap { it.chunked(maxChars) }) {
            if (current.isNotEmpty() && current.length + p.length + 1 > maxChars) {
                out += current.toString()
                current.clear()
            }
            if (current.isNotEmpty()) current.append('\n')
            current.append(p)
        }
        if (current.isNotEmpty()) out += current.toString()
        return out
    }

    private fun strings(a: JSONArray?): List<String> =
        a
            ?.let { arr ->
                (0 until arr.length()).mapNotNull {
                    arr.optString(it).trim().takeIf { s ->
                        s.isNotEmpty()
                    }
                }
            }.orEmpty()

    private fun characters(a: JSONArray?): List<InsightCharacter> =
        a
            ?.let { arr ->
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val name = o.optString("name").trim()
                    if (name.isEmpty()) null else InsightCharacter(name, o.optString("role").trim())
                }
            }.orEmpty()

    private fun JSONArray.of(items: List<String>) = apply { items.forEach { put(it) } }

    private fun characterArray(items: List<InsightCharacter>) =
        JSONArray().apply { items.forEach { put(JSONObject().put("name", it.name).put("role", it.role)) } }

    fun chapterFrom(o: JSONObject) =
        ChapterInsight(
            summary = o.optString("summary").trim(),
            keyPoints = strings(o.optJSONArray("key_points")),
            characters = characters(o.optJSONArray("characters")),
            themes = strings(o.optJSONArray("themes")),
            analysis = o.optString("analysis").trim(),
            reflection = o.optString("reflection").trim(),
            model = o.optString("model").takeIf { it.isNotBlank() },
            createdAt = o.optLong("created_at"),
        )

    fun toJson(i: ChapterInsight): JSONObject =
        JSONObject()
            .put("summary", i.summary)
            .put("key_points", JSONArray().of(i.keyPoints))
            .put("characters", characterArray(i.characters))
            .put("themes", JSONArray().of(i.themes))
            .put("analysis", i.analysis)
            .put("reflection", i.reflection)
            .put("model", i.model.orEmpty())
            .put("created_at", i.createdAt)

    fun overviewFrom(o: JSONObject) =
        BookOverview(
            overview = o.optString("overview").trim(),
            themes = strings(o.optJSONArray("themes")),
            characters = characters(o.optJSONArray("characters")),
            reflection = o.optString("reflection").trim(),
            chapters = o.optInt("chapters"),
            createdAt = o.optLong("created_at"),
        )

    fun toJson(b: BookOverview): JSONObject =
        JSONObject()
            .put("overview", b.overview)
            .put("themes", JSONArray().of(b.themes))
            .put("characters", characterArray(b.characters))
            .put("reflection", b.reflection)
            .put("chapters", b.chapters)
            .put("created_at", b.createdAt)
}
