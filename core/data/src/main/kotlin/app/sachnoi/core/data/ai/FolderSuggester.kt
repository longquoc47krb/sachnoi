package app.sachnoi.core.data.ai

import app.sachnoi.core.data.FolderNames
import app.sachnoi.core.model.BookFolder
import app.sachnoi.core.model.LibraryBook
import org.json.JSONObject
import java.text.Normalizer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A collection the AI proposes: [name], the books it would hold, and the folder of that name that
 * already exists ([existingId]), if any (the books are then added to it instead of making another).
 */
data class SuggestedFolder(
    val name: String,
    val bookIds: List<String>,
    val existingId: Long? = null,
)

/** The books that were sent and what came back. */
data class FolderSuggestion(
    val folders: List<SuggestedFolder>,
    /** How many books were sent (a long library is done in turns). */
    val asked: Int,
    /** Books left for another turn. */
    val remaining: Int,
)

/**
 * Smart collections: the AI reads the titles and authors of the books that are in no folder yet and
 * sorts them by genre ([FolderSuggestions.GENRES] first). Only a proposal: nothing is created until the reader accepts it, and
 * accepting only makes folders and adds books to them (see [FolderSuggestions]).
 */
@Singleton
class FolderSuggester
    @Inject
    constructor(
        private val ai: OpenRouterClient,
    ) {
        val configured: Boolean get() = ai.settings.value.configured

        /** Proposes folders for [books] (the first [FolderSuggestions.MAX_BOOKS] of them), reusing [existing] names. */
        suspend fun suggest(
            books: List<LibraryBook>,
            existing: List<BookFolder>,
        ): FolderSuggestion {
            val batch = books.take(FolderSuggestions.MAX_BOOKS)
            val answer =
                ai.completeJson(
                    FolderSuggestions.SYSTEM_PROMPT,
                    FolderSuggestions.request(batch, existing.map { it.name }),
                    temperature = 0.2,
                )
            val folders = FolderSuggestions.parse(answer, batch.map { it.id }, existing)
            if (folders.isEmpty()) {
                throw AiException("AI chưa gợi ý được nhóm nào; thử lại hoặc đổi model.", AiErrorKind.BUSY)
            }
            return FolderSuggestion(folders, batch.size, books.size - batch.size)
        }
    }

/** The request to the AI and its answer, apart from the network so they can be tested. */
object FolderSuggestions {
    const val MAX_BOOKS = 120
    private const val MIN_BOOKS = 2

    /** The genres offered first: the AI uses these names and only adds another when a book fits none. */
    val GENRES =
        listOf(
            "Văn học",
            "Tài chính",
            "Tâm lý",
            "Hồi ký",
            "Thể thao",
            "Kinh doanh",
            "Phát triển bản thân",
            "Lịch sử",
            "Khoa học",
            "Triết học",
            "Thiếu nhi",
            "Trinh thám",
            "Kinh dị",
            "Lãng mạn",
            "Viễn tưởng",
            "Kinh tế",
            "Chính trị - Xã hội",
            "Tôn giáo - Tâm linh",
            "Sức khoẻ",
            "Công nghệ",
            "Nghệ thuật",
            "Giáo dục",
            "Du lịch",
            "Ẩm thực",
            "Truyện tranh",
        )

    val SYSTEM_PROMPT =
        """
        Bạn là thủ thư phân loại sách trong thư viện cá nhân theo THỂ LOẠI.
        Nhận danh sách sách đánh số (tên, tác giả) và tên các thư mục đã có. Hãy xếp mỗi cuốn vào một thể loại:
        - Ưu tiên các thể loại sau, dùng đúng tên: ${GENRES.joinToString(", ")}.
        - "Văn học" gồm tiểu thuyết, truyện ngắn, thơ, tản văn. "Tài chính" gồm đầu tư, chứng khoán, tiền bạc. "Tâm lý" gồm tâm lý học, tư duy, cảm xúc. "Hồi ký" gồm hồi ký, tự truyện, tiểu sử. "Thể thao" gồm sách về bóng đá và các môn thể thao, vận động viên, huấn luyện viên. "Trinh thám", "Kinh dị", "Lãng mạn", "Viễn tưởng" là các thể loại con của văn học: dùng khi cuốn sách rõ ràng thuộc thể loại đó, còn lại xếp "Văn học". "Kinh doanh" là quản trị, khởi nghiệp, bán hàng; "Kinh tế" là kinh tế học.
        - Chỉ thêm thể loại mới (ngắn, tối đa 3 từ) khi sách không hợp với thể loại nào ở trên. Nếu đã có thư mục cùng thể loại thì dùng đúng tên thư mục đó.
        - Một cuốn có thể có nhiều thể loại (tối đa 3) khi thật sự thuộc cả hai hay cả ba, ví dụ hồi ký của một cầu thủ vừa là "Hồi ký" vừa là "Thể thao". Đừng thêm thể loại chỉ vì chút liên quan.
        - Mỗi thể loại có ít nhất 2 sách; thể loại chỉ có 1 sách thì bỏ, trừ khi đã có thư mục cùng tên.
        - Chỉ dựa vào tên sách và tác giả. Không đoán được thể loại thì bỏ qua cuốn đó, đừng đoán bừa.
        - Chỉ dùng số thứ tự đã cho, không bịa thêm sách.
        Trả về JSON đúng dạng: {"collections":[{"name":"Văn học","books":[1,5,9]}]}
        """.trimIndent()

    /** The genre in [GENRES] that [name] is (ignoring case and accents), or null: not every folder is a genre. */
    fun genreOf(name: String): String? = GENRES.firstOrNull { norm(it) == norm(name) }

    /** The numbered list the AI reads: "1. Title — Author". */
    fun request(
        books: List<LibraryBook>,
        folderNames: List<String>,
    ): String =
        buildString {
            append("THƯ MỤC ĐÃ CÓ: ")
            append(if (folderNames.isEmpty()) "(chưa có)" else folderNames.joinToString("; "))
            append("\n\nSÁCH:\n")
            books.forEachIndexed { i, b ->
                append(i + 1).append(". ").append(b.title.replace('\n', ' ').take(120))
                b.authors.firstOrNull()?.takeIf { it.isNotBlank() }?.let { append(" — ").append(it.take(60)) }
                append('\n')
            }
        }

    /**
     * Reads the answer. [ids] are the ids of the books sent, in the order they were numbered; a number
     * that is not one of them is ignored. Collections of the same name merge; one with fewer than two books is
     * dropped, unless it adds to a folder that exists. Biggest first.
     */
    fun parse(
        answer: JSONObject,
        ids: List<String>,
        existing: List<BookFolder>,
    ): List<SuggestedFolder> {
        val array = answer.optJSONArray("collections") ?: return emptyList()
        val byName = LinkedHashMap<String, Pair<String, MutableList<String>>>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val name = FolderNames.clean(o.optString("name")).take(FolderNames.MAX_CHARS).trim()
            if (name.isEmpty()) continue
            val numbers = o.optJSONArray("books") ?: continue
            val (_, members) = byName.getOrPut(norm(name)) { name to mutableListOf() }
            for (k in 0 until numbers.length()) {
                val id = ids.getOrNull(numbers.optInt(k, 0) - 1) ?: continue
                if (id !in members) members += id
            }
        }
        return byName.values
            .map { (name, members) ->
                val match = existing.firstOrNull { norm(it.name) == norm(name) }
                SuggestedFolder(match?.name ?: name, members.toList(), match?.id)
            }.filter { it.bookIds.size >= MIN_BOOKS || (it.existingId != null && it.bookIds.isNotEmpty()) }
            .sortedByDescending { it.bookIds.size }
    }

    /** Names compared without case, accents or spacing: "Đầu tư" and "dau  tu" are one folder. */
    internal fun norm(name: String): String =
        Normalizer
            .normalize(name, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace('đ', 'd')
            .replace('Đ', 'D')
            .lowercase()
            .replace(Regex("\\s+"), " ")
            .trim()
}
