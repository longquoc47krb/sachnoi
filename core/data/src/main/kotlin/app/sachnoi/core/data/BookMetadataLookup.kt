package app.sachnoi.core.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/** A book found online: what can fill in a book's missing author or cover. */
data class BookMatch(
    val title: String,
    val authors: List<String>,
    val year: String?,
    val coverUrl: String?,
    /** "Open Library" or "Google Books". */
    val source: String,
)

/**
 * Looks a book up on Open Library and Google Books by its title (and author). Only when the reader asks:
 * the title is sent to those two services then, nothing else, and nothing at any other time.
 */
@Singleton
class BookMetadataLookup
    @Inject
    constructor() {
        class LookupException(
            message: String,
        ) : IOException(message)

        /** Matches of both services, Open Library first, without repeats; throws if neither could be reached. */
        suspend fun search(
            title: String,
            author: String? = null,
        ): List<BookMatch> =
            withContext(Dispatchers.IO) {
                val t = title.trim()
                if (t.isEmpty()) return@withContext emptyList()
                val a = author?.trim()?.takeIf { it.isNotEmpty() }
                val open = runCatching { parseOpenLibrary(get(openLibraryUrl(t, a))) }
                val google = runCatching { parseGoogleBooks(get(googleBooksUrl(t, a))) }
                if (open.isFailure && google.isFailure) {
                    throw LookupException("Không kết nối được. Kiểm tra mạng rồi thử lại.")
                }
                dedupe(open.getOrDefault(emptyList()) + google.getOrDefault(emptyList())).take(MAX_RESULTS)
            }

        /** The cover image at [url] (at most [MAX_COVER_BYTES]), or null. */
        suspend fun cover(url: String): ByteArray? =
            withContext(Dispatchers.IO) {
                runCatching {
                    val conn = open(url)
                    conn.inputStream.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(BUFFER)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            if (out.size() > MAX_COVER_BYTES) return@runCatching null
                        }
                        out.toByteArray().takeIf { it.size > MIN_COVER_BYTES }
                    }
                }.getOrNull()
            }

        private fun get(url: String): String = open(url).inputStream.bufferedReader().use { it.readText() }

        private fun open(url: String): HttpURLConnection {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "SachNoi/1.0 (Android audiobook reader)")
            if (conn.responseCode !in HTTP_OK) throw IOException("HTTP ${conn.responseCode}")
            return conn
        }

        companion object {
            const val MAX_RESULTS = 8
            private const val TIMEOUT_MS = 15_000
            private const val BUFFER = 16 * 1024
            private const val MAX_COVER_BYTES = 6 * 1024 * 1024
            private const val MIN_COVER_BYTES = 2_000
            private val HTTP_OK = 200..299

            private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

            fun openLibraryUrl(
                title: String,
                author: String?,
            ): String =
                "https://openlibrary.org/search.json?title=${enc(title)}" +
                    (author?.let { "&author=${enc(it)}" } ?: "") +
                    "&limit=6&fields=title,author_name,first_publish_year,cover_i"

            fun googleBooksUrl(
                title: String,
                author: String?,
            ): String =
                "https://www.googleapis.com/books/v1/volumes?q=${enc(
                    "intitle:$title" + (author?.let { " inauthor:$it" } ?: ""),
                )}" +
                    "&maxResults=6&printType=books"

            fun parseOpenLibrary(json: String): List<BookMatch> {
                val docs = JSONObject(json).optJSONArray("docs") ?: return emptyList()
                return (0 until docs.length()).mapNotNull { i ->
                    val d = docs.optJSONObject(i) ?: return@mapNotNull null
                    val title = d.optString("title").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    val authors =
                        d.optJSONArray("author_name")?.let { a ->
                            (0 until a.length()).map { a.optString(it) }
                        }
                    val cover = d.optLong("cover_i", 0L).takeIf { it > 0 }
                    BookMatch(
                        title = title,
                        authors = authors.orEmpty().filter { it.isNotBlank() },
                        year = d.optInt("first_publish_year", 0).takeIf { it > 0 }?.toString(),
                        coverUrl = cover?.let { "https://covers.openlibrary.org/b/id/$it-L.jpg?default=false" },
                        source = "Open Library",
                    )
                }
            }

            fun parseGoogleBooks(json: String): List<BookMatch> {
                val items = JSONObject(json).optJSONArray("items") ?: return emptyList()
                return (0 until items.length()).mapNotNull { i ->
                    val v = items.optJSONObject(i)?.optJSONObject("volumeInfo") ?: return@mapNotNull null
                    val title = v.optString("title").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    val authors = v.optJSONArray("authors")?.let { a -> (0 until a.length()).map { a.optString(it) } }
                    val thumb = v.optJSONObject("imageLinks")?.optString("thumbnail")?.takeIf { it.isNotBlank() }
                    BookMatch(
                        title = title,
                        authors = authors.orEmpty().filter { it.isNotBlank() },
                        year = v.optString("publishedDate").take(YEAR_LENGTH).takeIf { it.length == YEAR_LENGTH },
                        coverUrl = thumb?.replace("http://", "https://")?.replace("&edge=curl", ""),
                        source = "Google Books",
                    )
                }
            }

            private const val YEAR_LENGTH = 4

            /** The same title and first author found by both services is shown once (the one with a cover wins). */
            fun dedupe(matches: List<BookMatch>): List<BookMatch> =
                matches
                    .groupBy { it.title.lowercase().trim() to it.authors.firstOrNull()?.lowercase() }
                    .values
                    .map { same -> same.firstOrNull { it.coverUrl != null } ?: same.first() }
        }
    }
