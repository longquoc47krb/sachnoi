package app.sachnoi.feature.reader.quote

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sachnoi.core.data.QuoteRepository
import app.sachnoi.core.model.Quote
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class QuotesViewModel
    @Inject
    constructor(
        private val repository: QuoteRepository,
    ) : ViewModel() {
        /** Null until the first read, so the screen can tell "loading" from "no quotes yet". */
        val quotes: StateFlow<List<Quote>?> =
            repository.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

        fun save(draft: QuoteDraft) {
            viewModelScope.launch { repository.save(draft.toQuote()) }
        }

        fun delete(id: String) {
            viewModelScope.launch { repository.delete(id) }
        }

        fun setFavorite(
            id: String,
            favorite: Boolean,
        ) {
            viewModelScope.launch { repository.setFavorite(id, favorite) }
        }

        fun setCollection(
            id: String,
            collection: String,
        ) {
            viewModelScope.launch { repository.setCollection(id, collection) }
        }
    }

/** The filters of the quote library; blank or false means "no filter". */
data class QuoteFilter(
    val query: String = "",
    val book: String = "",
    val author: String = "",
    val collection: String = "",
    val favoritesOnly: Boolean = false,
)

/** Quotes matching every filter; the search looks in the text, book, author and collection. */
fun List<Quote>.filtered(f: QuoteFilter): List<Quote> {
    val q = f.query.trim().lowercase()
    return filter { quote ->
        (f.book.isBlank() || quote.bookTitle == f.book) &&
            (f.author.isBlank() || quote.author == f.author) &&
            (f.collection.isBlank() || quote.collection == f.collection) &&
            (!f.favoritesOnly || quote.favorite) &&
            (
                q.isEmpty() ||
                    quote.content.lowercase().contains(q) ||
                    quote.bookTitle.lowercase().contains(q) ||
                    quote.author.lowercase().contains(q) ||
                    quote.collection.lowercase().contains(q)
            )
    }
}
