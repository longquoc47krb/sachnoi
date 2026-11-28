package app.sachnoi.core.data

import android.util.LruCache
import app.sachnoi.text.normalizer.SentenceSplitter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sentences of a chapter, the unit of playback, highlighting and saved positions.
 * The reader screen and the playback service both use this so sentence indexes agree.
 */
@Singleton
class SentenceRepository
    @Inject
    constructor(
        private val library: LibraryRepository,
    ) {
        private val splitter = SentenceSplitter()
        private val cache = LruCache<String, List<String>>(CACHED_CHAPTERS)

        suspend fun sentences(
            bookId: String,
            chapter: Int,
        ): List<String> {
            val key = "$bookId/$chapter"
            cache.get(key)?.let { return it }
            val text = library.chapterText(bookId, chapter)
            val sentences =
                withContext(Dispatchers.Default) {
                    text.lineSequence().flatMap { line -> splitter.split(line).map { it.text } }.toList()
                }
            cache.put(key, sentences)
            return sentences
        }

        private companion object {
            const val CACHED_CHAPTERS = 8
        }
    }
