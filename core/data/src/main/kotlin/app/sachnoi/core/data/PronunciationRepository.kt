package app.sachnoi.core.data

import app.sachnoi.core.database.BookPronunciationEntity
import app.sachnoi.core.database.PronunciationDao
import app.sachnoi.core.database.PronunciationEntity
import app.sachnoi.core.model.PronunciationCategory
import app.sachnoi.text.normalizer.PronunciationDictionary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

data class Pronunciation(
    val id: Long,
    val term: String,
    val spoken: String,
    val category: PronunciationCategory = PronunciationCategory.OTHER,
)

/** The user's pronunciation dictionary (Settings → Từ điển phát âm). */
@Singleton
class PronunciationRepository
    @Inject
    constructor(
        private val dao: PronunciationDao,
    ) {
        val entries: Flow<List<Pronunciation>> =
            dao.observeAll().map { rows ->
                rows.map { Pronunciation(it.id, it.term, it.spoken, PronunciationCategory.of(it.category)) }
            }

        val dictionary: Flow<PronunciationDictionary> =
            entries.map { list -> PronunciationDictionary(list.associate { it.term to it.spoken }) }

        /** Adds [term] → [spoken]; an existing entry for the same term (any case) is replaced. */
        suspend fun put(
            term: String,
            spoken: String,
            category: PronunciationCategory = PronunciationCategory.OTHER,
        ) {
            val key = PronunciationDictionary.key(term)
            require(key.isNotEmpty() && spoken.isNotBlank())
            val existing = dao.byKey(key)
            dao.upsert(
                PronunciationEntity(
                    id = existing?.id ?: 0,
                    termKey = key,
                    term = term.trim(),
                    spoken = spoken.trim(),
                    addedAtMillis = existing?.addedAtMillis ?: System.currentTimeMillis(),
                    category = category.name,
                ),
            )
        }

        suspend fun delete(id: Long) = dao.delete(id)

        /** [bookId]'s own pronunciations. */
        fun bookEntries(bookId: String): Flow<List<Pronunciation>> =
            dao.observeBook(bookId).map { rows -> rows.map { Pronunciation(0, it.term, it.spoken) } }

        /** The dictionary for reading [bookId]: the global one, with the book's own entries winning. */
        fun dictionaryFor(bookId: String?): Flow<PronunciationDictionary> =
            if (bookId == null) {
                dictionary
            } else {
                combine(entries, bookEntries(bookId)) { global, own ->
                    PronunciationDictionary(
                        global.associate { it.term to it.spoken } + own.associate { it.term to it.spoken },
                    )
                }
            }

        /** Global entries and every book's own, for the player (it switches books without a new query). */
        val allBooks: Flow<Map<String, Map<String, String>>> =
            dao.observeAllBooks().map { rows ->
                rows.groupBy { it.bookId }.mapValues { (_, r) ->
                    r.associate {
                        it.term to
                            it.spoken
                    }
                }
            }

        suspend fun putForBook(
            bookId: String,
            term: String,
            spoken: String,
        ) {
            val key = PronunciationDictionary.key(term)
            require(key.isNotEmpty() && spoken.isNotBlank())
            dao.upsertBook(BookPronunciationEntity(bookId, key, term.trim(), spoken.trim(), System.currentTimeMillis()))
        }

        suspend fun deleteForBook(
            bookId: String,
            term: String,
        ) = dao.deleteBook(bookId, PronunciationDictionary.key(term))
    }
