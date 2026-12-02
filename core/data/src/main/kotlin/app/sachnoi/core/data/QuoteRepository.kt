package app.sachnoi.core.data

import app.sachnoi.core.database.QuoteDao
import app.sachnoi.core.database.QuoteEntity
import app.sachnoi.core.model.Quote
import app.sachnoi.core.model.QuoteAlign
import app.sachnoi.core.model.QuoteAspect
import app.sachnoi.core.model.QuoteFont
import app.sachnoi.core.model.QuoteStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/** Saved quote cards: kept with the book's details and the look the reader chose. */
@Singleton
class QuoteRepository
    @Inject
    constructor(
        private val dao: QuoteDao,
    ) {
        fun observe(): Flow<List<Quote>> = dao.observeAll().map { rows -> rows.map(::toQuote) }

        suspend fun save(quote: Quote) = dao.save(toEntity(quote))

        suspend fun delete(id: String) = dao.delete(id)

        suspend fun setFavorite(
            id: String,
            favorite: Boolean,
        ) = dao.setFavorite(id, favorite)

        suspend fun setCollection(
            id: String,
            collection: String,
        ) = dao.setCollection(id, collection.trim())

        private fun toEntity(q: Quote) =
            QuoteEntity(
                id = q.id,
                bookId = q.bookId,
                bookTitle = q.bookTitle,
                author = q.author,
                chapterIndex = q.chapterIndex,
                chapterTitle = q.chapterTitle,
                sentenceIndex = q.sentenceIndex,
                content = q.content,
                templateId = q.templateId,
                style = encodeStyle(q.style),
                collection = q.collection.trim(),
                favorite = q.favorite,
                createdAtMillis = q.createdAtMillis,
            )

        private fun toQuote(e: QuoteEntity) =
            Quote(
                id = e.id,
                bookId = e.bookId,
                bookTitle = e.bookTitle,
                author = e.author,
                chapterIndex = e.chapterIndex,
                chapterTitle = e.chapterTitle,
                sentenceIndex = e.sentenceIndex,
                content = e.content,
                templateId = e.templateId,
                style = decodeStyle(e.style),
                collection = e.collection,
                favorite = e.favorite,
                createdAtMillis = e.createdAtMillis,
            )

        internal companion object {
            fun encodeStyle(s: QuoteStyle): String =
                JSONObject()
                    .put("font", s.fontFamily?.name ?: JSONObject.NULL)
                    .put("size", s.fontSizeSp.toDouble())
                    .put("bold", s.bold)
                    .put("italic", s.italic ?: JSONObject.NULL)
                    .put("align", s.align.name)
                    .put("spacing", s.lineSpacing.toDouble())
                    .put("background", s.backgroundArgb ?: JSONObject.NULL)
                    .put("aspect", s.aspect.name)
                    .put("title", s.showTitle)
                    .put("author", s.showAuthor)
                    .put("chapter", s.showChapter)
                    .put("branding", s.showBranding)
                    .toString()

            /** Unreadable or missing fields fall back to the defaults: an old quote never fails to open. */
            fun decodeStyle(json: String): QuoteStyle {
                val d = QuoteStyle()
                val o = runCatching { JSONObject(json) }.getOrNull() ?: return d
                return QuoteStyle(
                    fontFamily = o.optString("font").let { n -> QuoteFont.entries.firstOrNull { it.name == n } },
                    fontSizeSp = o.optDouble("size", d.fontSizeSp.toDouble()).toFloat(),
                    bold = o.optBoolean("bold", d.bold),
                    italic = if (o.isNull("italic")) null else o.optBoolean("italic"),
                    align = QuoteAlign.entries.firstOrNull { it.name == o.optString("align") } ?: d.align,
                    lineSpacing = o.optDouble("spacing", d.lineSpacing.toDouble()).toFloat(),
                    backgroundArgb = if (o.isNull("background")) null else o.optLong("background"),
                    aspect = QuoteAspect.entries.firstOrNull { it.name == o.optString("aspect") } ?: d.aspect,
                    showTitle = o.optBoolean("title", d.showTitle),
                    showAuthor = o.optBoolean("author", d.showAuthor),
                    showChapter = o.optBoolean("chapter", d.showChapter),
                    showBranding = o.optBoolean("branding", d.showBranding),
                )
            }
        }
    }
