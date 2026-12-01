package app.sachnoi.feature.reader

import app.sachnoi.core.common.ApplicationScope
import app.sachnoi.core.data.ForeignTermStore
import app.sachnoi.core.data.PronunciationRepository
import app.sachnoi.core.data.ai.AiActivity
import app.sachnoi.core.data.ai.OpenRouterClient
import app.sachnoi.core.model.ForeignTerm
import app.sachnoi.text.normalizer.PronunciationDictionary
import app.sachnoi.text.normalizer.VietnameseNormalizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fills a book's dictionary with how its foreign words should be said, asked to an AI model
 * through OpenRouter: "Harry Potter" → "Ha ri Pót tơ", "NASA" → "na xa". Words the reader set
 * themselves are never touched; answers that are not plain Vietnamese syllables are dropped.
 *
 * Runs on the app's scope ([start]): leaving the dictionary to go on reading does not stop it, and
 * each batch is saved as it comes. Words that already have a reading (this book's, the global
 * dictionary, an abbreviation the app knows) and words already sent once are skipped.
 */
@Singleton
class BookTransliterator
    @Inject
    constructor(
        private val ai: OpenRouterClient,
        private val pronunciations: PronunciationRepository,
        private val activity: AiActivity,
        private val store: ForeignTermStore,
        @param:ApplicationScope private val appScope: CoroutineScope,
    ) {
        private val jobs = HashMap<String, Job>()
        private val _results = MutableStateFlow<Map<String, String>>(emptyMap())

        /** The outcome of the last run of each book ("Đã phiên âm 12 từ…"), for its dictionary screen. */
        val results: StateFlow<Map<String, String>> = _results.asStateFlow()

        fun isRunning(bookId: String): Boolean = synchronized(jobs) { jobs[bookId]?.isActive == true }

        /** Starts transliterating [terms] in the background; false if a run for this book is going on. */
        fun start(
            bookId: String,
            terms: List<ForeignTerm>,
        ): Boolean =
            synchronized(jobs) {
                if (jobs[bookId]?.isActive == true) return false
                _results.update { it - bookId }
                jobs[bookId] =
                    appScope.launch {
                        val message =
                            runCatching { transliterate(bookId, terms) }.fold(
                                { n ->
                                    if (n ==
                                        0
                                    ) {
                                        "Mọi từ đã có cách đọc."
                                    } else {
                                        "Đã phiên âm $n từ; bấm vào từ để sửa nếu chưa đúng."
                                    }
                                },
                                { e ->
                                    // Each batch is saved as it comes back: a new run goes on with the words left.
                                    "Phiên âm dừng giữa chừng: ${e.message} Các từ đã phiên âm được giữ; " +
                                        "bấm ✦ lần nữa để làm tiếp."
                                },
                            )
                        _results.update { it + (bookId to message) }
                    }
                true
            }

        /** Transliterates [terms] not yet in the book's dictionary; returns how many were saved. */
        suspend fun transliterate(
            bookId: String,
            terms: List<ForeignTerm>,
            onProgress: (Float) -> Unit = {},
        ): Int =
            activity.track("AI đang phiên âm từ nước ngoài và chữ viết tắt…") { shown ->
                transliterateAll(bookId, terms) { p ->
                    shown(p)
                    onProgress(p)
                }
            }

        private suspend fun transliterateAll(
            bookId: String,
            terms: List<ForeignTerm>,
            onProgress: (Float) -> Unit,
        ): Int {
            // Already applied: the book's own readings, the global dictionary, abbreviations the app
            // reads by their meaning, and words the model was already asked about.
            val defined =
                (pronunciations.bookEntries(bookId).first() + pronunciations.entries.first())
                    .map { PronunciationDictionary.key(it.term) }
                    .toSet()
            val asked = withContext(Dispatchers.IO) { store.asked(bookId) }
            val todo =
                terms
                    .filter { t ->
                        val key = PronunciationDictionary.key(t.term)
                        key !in defined && key !in asked && !VietnameseNormalizer.isKnownAbbreviation(t.term)
                    }.take(MAX_TERMS)
            if (todo.isEmpty()) return 0
            var saved = 0
            val batches = todo.chunked(BATCH)
            batches.forEachIndexed { n, batch ->
                val request =
                    JSONObject()
                        .put(
                            "items",
                            JSONArray(batch.map { JSONObject().put("term", it.term).put("example", it.example) }),
                        ).toString()
                val answer = ai.completeJson(PROMPT, request)
                val items = answer.optJSONArray("items") ?: JSONArray()
                val wanted = batch.associateBy { PronunciationDictionary.key(it.term) }
                withContext(Dispatchers.IO) { store.markAsked(bookId, wanted.keys) }
                for (i in 0 until items.length()) {
                    val o = items.optJSONObject(i) ?: continue
                    val term = wanted[PronunciationDictionary.key(o.optString("term"))]?.term ?: continue
                    val spoken = clean(o.optString("spoken")) ?: continue
                    pronunciations.putForBook(bookId, term, spoken)
                    saved++
                }
                onProgress((n + 1f) / batches.size)
            }
            return saved
        }

        /** Vietnamese letters and spaces only ("Ha-ri" → "Ha ri"); null when the answer is unusable. */
        private fun clean(spoken: String): String? {
            val s = spoken.replace('-', ' ').replace(SPACES, " ").trim()
            if (s.isEmpty() || s.length > MAX_SPOKEN || !s.all { it.isLetter() || it == ' ' }) return null
            return s
        }

        private companion object {
            const val BATCH = 40
            const val MAX_TERMS = 200
            const val MAX_SPOKEN = 120
            val SPACES = Regex("""\s+""")

            val PROMPT =
                """
                Bạn giúp một ứng dụng đọc sách tiếng Việt đọc đúng các từ nước ngoài. Máy đọc chỉ đọc được âm tiết tiếng Việt,
                nên hãy viết cách đọc của mỗi từ/cụm bằng các âm tiết tiếng Việt có dấu, cách nhau bằng dấu cách, theo cách
                người Việt quen nói (dựa vào câu ví dụ để biết đó là tên người, địa danh, thương hiệu hay thuật ngữ):
                - tên riêng, địa danh: "Harry Potter" → "Ha ri Pót tơ", "New York" → "Niu Oóc", "Paris" → "Pa ri",
                  "Cristiano Ronaldo" → "Cri xti a nô Rô nan đô";
                - từ, thuật ngữ: "machine learning" → "mơ sin lơ ninh", "email" → "i meo", "Facebook" → "phây búc";
                - chữ viết tắt tiếng Việt: đọc thành nguyên nghĩa, chọn nghĩa theo câu ví dụ: "HLV" → "huấn luyện viên",
                  "CLB" → "câu lạc bộ", "UBND" → "ủy ban nhân dân", "ĐT" trong bài về bóng đá → "đội tuyển";
                - chữ viết tắt nước ngoài đọc như người Việt hay đọc: "NASA" → "na xa", "FBI" → "ép bi ai", "WHO" → "đắp bờ liu hát ô".
                Chỉ dùng chữ cái tiếng Việt và dấu cách, không ghi chú.
                Chỉ trả về một đối tượng JSON, không viết gì khác: {"items": [{"term": "từ y như đã cho", "spoken": "cách đọc"}]}
                """.trimIndent()
        }
    }
