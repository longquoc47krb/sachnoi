package app.sachnoi.core.data.search

import app.sachnoi.core.data.SentenceRepository
import kotlinx.coroutines.ensureActive
import java.text.Normalizer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/** A sentence of the book that holds the searched text; [start] until [end] is the match inside [text]. */
data class SearchHit(
    val chapter: Int,
    val sentence: Int,
    val text: String,
    val start: Int,
    val end: Int,
)

/** Matching for the in-book search; pure, so it is tested without a book. */
object TextSearch {
    /**
     * [s] lower-cased and without Vietnamese diacritics, **one character for each character of [s]**
     * (so a position found in the result is the same position in [s]).
     */
    fun fold(s: String): String {
        val out = StringBuilder(s.length)
        for (c in s) {
            out.append(
                when {
                    c.code < ASCII -> c.lowercaseChar()
                    c == 'đ' || c == 'Đ' -> 'd'
                    else -> Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0].lowercaseChar()
                },
            )
        }
        return out.toString()
    }

    /** Position of [query] in [text], or -1. Without [matchAccents] "tim kiem" finds "tìm kiếm". */
    fun indexOf(
        text: String,
        query: String,
        matchAccents: Boolean,
    ): Int =
        if (matchAccents) {
            text.indexOf(query, ignoreCase = true)
        } else {
            fold(text).indexOf(fold(query))
        }

    private const val ASCII = 128
}

/**
 * Finds a word or phrase in every chapter of a book, sentence by sentence, using the same sentences
 * the player reads, so a hit's [SearchHit.sentence] is a position the player can start from.
 */
@Singleton
class BookSearcher
    @Inject
    constructor(
        private val sentences: SentenceRepository,
    ) {
        /**
         * Searches chapters 0 until [chapterCount]. [onHits] gets each chapter's matches as they are found
         * and [onProgress] the share of chapters done; stops after [limit] hits.
         */
        suspend fun search(
            bookId: String,
            chapterCount: Int,
            query: String,
            matchAccents: Boolean,
            limit: Int = MAX_HITS,
            onProgress: (Float) -> Unit = {},
            onHits: (List<SearchHit>) -> Unit,
        ) {
            val q = query.trim()
            if (q.isEmpty()) return
            var found = 0
            for (chapter in 0 until chapterCount) {
                coroutineContext.ensureActive()
                val hits = mutableListOf<SearchHit>()
                val list = runCatching { sentences.sentences(bookId, chapter) }.getOrDefault(emptyList())
                for ((i, s) in list.withIndex()) {
                    val at = TextSearch.indexOf(s, q, matchAccents)
                    if (at >= 0) {
                        hits += SearchHit(chapter, i, s, at, (at + q.length).coerceAtMost(s.length))
                        if (found + hits.size >= limit) break
                    }
                }
                if (hits.isNotEmpty()) onHits(hits)
                found += hits.size
                onProgress((chapter + 1f) / chapterCount)
                if (found >= limit) return
            }
        }

        companion object {
            const val MAX_HITS = 200
        }
    }

/** The matches found in one book of the library. */
data class BookHits(
    val bookId: String,
    val title: String,
    val hits: List<SearchHit>,
)

/**
 * "Tìm trong cả thư viện": the in-book search ([BookSearcher]) over every book, the books read most
 * recently first. A book shows at most [perBook] matches and the whole search stops at [total], so a
 * common word does not bury everything else. Books are read on the phone only; nothing is sent.
 */
@Singleton
class LibrarySearcher
    @Inject
    constructor(
        private val books: BookSearcher,
    ) {
        /** [onProgress] gets (books done, books in all); [onBook] each book that has matches, as it is found. */
        suspend fun search(
            library: List<app.sachnoi.core.model.LibraryBook>,
            query: String,
            matchAccents: Boolean,
            perBook: Int = PER_BOOK,
            total: Int = TOTAL,
            onProgress: (done: Int, of: Int) -> Unit = { _, _ -> },
            onBook: (BookHits) -> Unit,
        ) {
            if (query.isBlank()) return
            val ordered = library.sortedByDescending { it.lastOpenedAtMillis ?: it.addedAtMillis }
            var found = 0
            for ((i, book) in ordered.withIndex()) {
                coroutineContext.ensureActive()
                val hits = mutableListOf<SearchHit>()
                books.search(book.id, book.chapterCount, query, matchAccents, limit = perBook) { hits += it }
                if (hits.isNotEmpty()) {
                    onBook(BookHits(book.id, book.title, hits))
                    found += hits.size
                }
                onProgress(i + 1, ordered.size)
                if (found >= total) return
            }
        }

        companion object {
            const val PER_BOOK = 15
            const val TOTAL = 300
        }
    }
