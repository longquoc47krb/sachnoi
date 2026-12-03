package app.sachnoi.feature.settings

import app.sachnoi.core.model.BookFormat
import app.sachnoi.core.model.LibraryBook
import org.junit.Assert.assertEquals
import org.junit.Test

class StorageCleanupTest {
    private val day = StorageCleanup.DAY_MS
    private val now = 1_000 * day

    private fun book(
        id: String,
        size: Long,
        opened: Long?,
        added: Long = 0,
    ) = LibraryBook(
        id = id,
        title = id,
        authors = emptyList(),
        language = null,
        format = BookFormat.EPUB,
        filePath = "",
        fileSizeBytes = size,
        coverPath = null,
        chapterCount = 1,
        addedAtMillis = added,
        lastOpenedAtMillis = opened,
        position = null,
    )

    @Test
    fun `books not opened for the chosen days are offered, biggest first`() {
        val books =
            listOf(
                book("recent", 900, now - 5 * day),
                book("old small", 10, now - 200 * day),
                book("old big", 500, now - 100 * day),
                book("never opened, added long ago", 300, null, added = now - 400 * day),
                book("never opened, just added", 700, null, added = now - 2 * day),
            )
        val ninety = StorageCleanup.staleBooks(books, now, 90).map { it.id }
        assertEquals(listOf("old big", "never opened, added long ago", "old small"), ninety)
        val half = StorageCleanup.staleBooks(books, now, 180).map { it.id }
        assertEquals(listOf("never opened, added long ago", "old small"), half)
    }

    @Test
    fun `the voice in use is never offered and unseen voices come first`() {
        fun v(
            name: String,
            used: Long?,
            size: Long,
            current: Boolean = false,
        ) = InstalledVoice(name, "piper:$name", name, size, used, current, fromCatalog = true)
        val offered =
            StorageCleanup.voicesToOffer(
                listOf(
                    v("in use", now, 100, current = true),
                    v("used lately", now - day, 100),
                    v("used long ago", now - 90 * day, 100),
                    v("never seen small", null, 10),
                    v("never seen big", null, 99),
                ),
            )
        val expected = listOf("never seen big", "never seen small", "used long ago", "used lately")
        assertEquals(expected, offered.map { it.name })
    }

    @Test
    fun `the last use is written in days`() {
        assertEquals("chưa ghi nhận lần dùng nào", StorageCleanup.lastUsedText(null, now))
        assertEquals("dùng hôm nay", StorageCleanup.lastUsedText(now - 3_600_000, now))
        assertEquals("dùng 12 ngày trước", StorageCleanup.lastUsedText(now - 12 * day - 5, now))
    }
}
