package app.sachnoi.core.data

import app.sachnoi.core.database.PronunciationDao
import app.sachnoi.core.database.PronunciationEntity
import app.sachnoi.core.model.PronunciationCategory
import app.sachnoi.text.normalizer.PronunciationDictionary
import kotlinx.coroutines.flow.Flow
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
    }
