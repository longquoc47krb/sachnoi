package app.sachnoi.core.data

import android.util.LruCache
import app.sachnoi.core.common.ApplicationScope
import app.sachnoi.text.normalizer.ChapterLayout
import app.sachnoi.text.normalizer.SentenceSplitter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A chapter split into sentences, with paragraph boundaries kept for display.
 * Sentence indexes are global within the chapter (the unit of playback and saved positions).
 */
class ChapterSentences(
    val sentences: List<String>,
    /** Index of the first sentence of each paragraph, ascending; paragraph p is [starts[p], starts[p+1]). */
    val paragraphStarts: List<Int>,
    /** Sentences of topic headings, read with a heading's voice and pause. */
    val headings: Set<Int> = emptySet(),
) {
    val paragraphCount: Int get() = paragraphStarts.size

    fun paragraphRange(paragraph: Int): IntRange =
        paragraphStarts[paragraph] until (paragraphStarts.getOrNull(paragraph + 1) ?: sentences.size)

    /** Paragraph that contains [sentence], or -1. */
    fun paragraphOf(sentence: Int): Int {
        if (sentence !in sentences.indices) return -1
        val i = paragraphStarts.binarySearch(sentence)
        return if (i >= 0) i else -i - 2
    }
}

/**
 * Sentences of a chapter, the unit of playback, highlighting and saved positions.
 * The reader screen and the playback service both use this so sentence indexes agree.
 */
@Singleton
class SentenceRepository
    @Inject
    constructor(
        private val library: LibraryRepository,
        performance: PerformanceSettings,
        @ApplicationScope appScope: CoroutineScope,
    ) {
        private val splitter = SentenceSplitter()
        private val cache = LruCache<String, ChapterSentences>(performance.current.chapterCache)

        init {
            // OCR or a hand edit changed a book's text: drop its split chapters.
            appScope.launch {
                library.textChanged.collect { bookId -> invalidate(bookId) }
            }
        }

        /** Drops the split chapters of [bookId] so the next read sees new text. */
        fun invalidate(bookId: String) {
            cache
                .snapshot()
                .keys
                .filter { it.startsWith("$bookId/") }
                .forEach { cache.remove(it) }
        }

        suspend fun sentences(
            bookId: String,
            chapter: Int,
        ): List<String> = chapter(bookId, chapter).sentences

        suspend fun chapter(
            bookId: String,
            chapter: Int,
        ): ChapterSentences {
            val key = "$bookId/$chapter"
            cache.get(key)?.let { return it }
            val layout = library.chapterLayout(bookId, chapter)
            val result = withContext(Dispatchers.Default) { split(layout) }
            cache.put(key, result)
            return result
        }

        private fun split(layout: ChapterLayout): ChapterSentences {
            val sentences = mutableListOf<String>()
            val starts = mutableListOf<Int>()
            val headings = mutableSetOf<Int>()
            for ((index, line) in layout.text.lineSequence().withIndex()) {
                val parts = splitter.split(line).map { it.text }
                if (parts.isEmpty()) continue
                if (index in layout.headingLines) headings += sentences.size until sentences.size + parts.size
                starts += sentences.size
                sentences += parts
            }
            return ChapterSentences(sentences, starts, headings)
        }

        private companion object {
            const val CACHED_CHAPTERS = 8
        }
    }
