package app.sachnoi.feature.settings

import app.sachnoi.core.model.LibraryBook

/** What "Dọn dung lượng" offers; pure, so it is tested without a phone. */
object StorageCleanup {
    const val DAY_MS = 24 * 60 * 60 * 1000L

    /** Choices of "lâu chưa mở", in days. */
    val STALE_DAYS = listOf(30, 90, 180)

    /**
     * Books not opened for [days] (a book never opened counts from the day it was added), the biggest first.
     * A book opened a moment ago is never stale, whatever its size.
     */
    fun staleBooks(
        books: List<LibraryBook>,
        now: Long,
        days: Int,
    ): List<LibraryBook> =
        books
            .filter { now - (it.lastOpenedAtMillis ?: it.addedAtMillis) >= days * DAY_MS }
            .sortedByDescending { it.fileSizeBytes }

    /** Voices to offer for removal: all but the one in use, never-seen-in-use first, then the longest unused. */
    fun voicesToOffer(voices: List<InstalledVoice>): List<InstalledVoice> =
        voices
            .filter { !it.current }
            .sortedWith(
                compareBy<InstalledVoice> { it.lastUsedMillis ?: Long.MIN_VALUE }.thenByDescending { it.sizeBytes },
            )

    /** "dùng hôm nay", "dùng 12 ngày trước", or that the app never saw it used. */
    fun lastUsedText(
        lastUsedMillis: Long?,
        now: Long,
    ): String =
        when {
            lastUsedMillis == null -> "chưa ghi nhận lần dùng nào"
            now - lastUsedMillis < DAY_MS -> "dùng hôm nay"
            else -> "dùng ${(now - lastUsedMillis) / DAY_MS} ngày trước"
        }
}

/** A voice on the phone that can be removed. */
data class InstalledVoice(
    val dirName: String,
    val voiceId: String,
    val name: String,
    val sizeBytes: Long,
    val lastUsedMillis: Long?,
    /** The voice that reads books now: not offered. */
    val current: Boolean,
    /** Bought from the catalog (re-downloadable) or one the reader imported (gone for good). */
    val fromCatalog: Boolean,
)
