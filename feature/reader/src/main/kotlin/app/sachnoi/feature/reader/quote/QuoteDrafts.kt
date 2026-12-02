package app.sachnoi.feature.reader.quote

import app.sachnoi.core.model.Quote
import app.sachnoi.core.model.QuoteStyle
import java.util.UUID

/** The saved form of a draft: a new quote gets an id and a date, an edited one keeps its own. */
fun QuoteDraft.toQuote(): Quote =
    Quote(
        id = id ?: UUID.randomUUID().toString(),
        bookId = bookId,
        bookTitle = source.title,
        author = source.author,
        chapterIndex = chapterIndex,
        chapterTitle = source.chapter,
        sentenceIndex = sentenceIndex,
        content = text.trim(),
        templateId = templateId,
        style = style,
        collection = collection,
        favorite = favorite,
        createdAtMillis = createdAtMillis.takeIf { it > 0 } ?: System.currentTimeMillis(),
    )

/** The editor's starting point for a saved quote. */
fun Quote.toDraft(): QuoteDraft =
    QuoteDraft(
        id = id,
        bookId = bookId,
        source = QuoteSource(bookTitle, author, chapterTitle),
        chapterIndex = chapterIndex,
        sentenceIndex = sentenceIndex,
        text = content,
        templateId = templateId,
        style = style,
        collection = collection,
        favorite = favorite,
        createdAtMillis = createdAtMillis,
    )

/** A fresh quote from the sentences [range] of the chapter on screen. */
fun newQuoteDraft(
    bookId: String,
    source: QuoteSource,
    chapterIndex: Int,
    sentences: List<String>,
    range: IntRange,
): QuoteDraft =
    QuoteDraft(
        id = null,
        bookId = bookId,
        source = source,
        chapterIndex = chapterIndex,
        sentenceIndex = range.first,
        text = sentences.subList(range.first, range.last + 1).joinToString(" "),
        templateId = QuoteTemplates.all.first().id,
        style = QuoteStyle(),
        sentences = sentences,
        first = range.first,
        last = range.last,
    )
