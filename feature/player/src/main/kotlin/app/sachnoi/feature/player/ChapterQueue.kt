package app.sachnoi.feature.player

import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

/** Media id of one sentence: `<bookId>/<chapter>/<sentence>`. */
data class SentenceId(
    val bookId: String,
    val chapter: Int,
    val sentence: Int,
) {
    override fun toString() = "$bookId/$chapter/$sentence"

    companion object {
        fun parse(mediaId: String?): SentenceId? {
            val parts = mediaId?.split('/') ?: return null
            if (parts.size != 3) return null
            val chapter = parts[1].toIntOrNull() ?: return null
            val sentence = parts[2].toIntOrNull() ?: return null
            return SentenceId(parts[0], chapter, sentence)
        }
    }
}

/**
 * Builds the playlist for one chapter: one [MediaItem] per sentence, text in the title. A sentence
 * that opens a paragraph is flagged in the extras, so the player pauses longer before it.
 */
object ChapterQueue {
    private const val PARAGRAPH_START = "sachnoi.paragraph_start"

    fun items(
        bookId: String,
        chapter: Int,
        sentences: List<String>,
        bookTitle: String?,
        chapterTitle: String?,
        paragraphStarts: List<Int> = emptyList(),
    ): List<MediaItem> {
        val starts = paragraphStarts.toHashSet()
        return sentences.mapIndexed { i, text ->
            MediaItem
                .Builder()
                .setMediaId(SentenceId(bookId, chapter, i).toString())
                .setMediaMetadata(
                    MediaMetadata
                        .Builder()
                        .setTitle(text)
                        .setArtist(bookTitle)
                        .setAlbumTitle(chapterTitle)
                        .apply { if (i in starts) setExtras(Bundle().apply { putBoolean(PARAGRAPH_START, true) }) }
                        .build(),
                ).build()
        }
    }

    fun isParagraphStart(item: MediaItem): Boolean = item.mediaMetadata.extras?.getBoolean(PARAGRAPH_START) == true
}
