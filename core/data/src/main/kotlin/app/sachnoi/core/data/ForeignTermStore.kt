package app.sachnoi.core.data

import android.content.Context
import app.sachnoi.core.model.ForeignTerm
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The foreign words found in each book (see the player's ForeignWords scan), kept on disk so the
 * dictionary opens at once: `files/foreign/<bookId>.tsv`, one "term<TAB>count<TAB>example" per line.
 */
@Singleton
class ForeignTermStore
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        private fun file(bookId: String) = File(context.filesDir, "foreign/$bookId.tsv")

        fun has(bookId: String): Boolean = file(bookId).isFile

        fun read(bookId: String): List<ForeignTerm> =
            file(bookId)
                .takeIf { it.isFile }
                ?.readLines()
                ?.mapNotNull { line ->
                    val parts = line.split(TAB)
                    if (parts.size < 3) null else ForeignTerm(parts[0], parts[1].toIntOrNull() ?: 0, parts[2])
                }.orEmpty()

        fun write(
            bookId: String,
            terms: List<ForeignTerm>,
        ) {
            val f = file(bookId)
            f.parentFile?.mkdirs()
            f.writeText(terms.joinToString("") { "${clean(it.term)}$TAB${it.count}$TAB${clean(it.example)}\n" })
        }

        fun delete(bookId: String) {
            file(bookId).delete()
            askedFile(bookId).delete()
        }

        private fun askedFile(bookId: String) = File(context.filesDir, "foreign/$bookId.asked")

        /** Lookup keys of the words already sent to the AI model for [bookId]. */
        fun asked(bookId: String): Set<String> =
            askedFile(bookId)
                .takeIf { it.isFile }
                ?.readLines()
                ?.filter { it.isNotBlank() }
                ?.toSet()
                .orEmpty()

        fun markAsked(
            bookId: String,
            keys: Collection<String>,
        ) {
            val f = askedFile(bookId)
            f.parentFile?.mkdirs()
            f.appendText(keys.joinToString("") { it.replace('\n', ' ') + "\n" })
        }

        private fun clean(s: String) = s.replace(TAB, ' ').replace('\n', ' ')

        private companion object {
            const val TAB = '\t'
        }
    }
