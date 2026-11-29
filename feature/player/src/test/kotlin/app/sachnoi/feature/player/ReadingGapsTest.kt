package app.sachnoi.feature.player

import app.sachnoi.core.model.PauseSettings
import app.sachnoi.core.model.PauseType
import app.sachnoi.core.model.PlaybackPrefs
import app.sachnoi.core.model.ReadingRhythm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingGapsTest {
    private val sentences = listOf("Chương 1", "Trời sáng.", "Ai đấy?", "Cháu đây!", "Thôi vậy…")

    @Test
    fun `pause follows punctuation, paragraphs and the chapter end`() {
        // Paragraphs start at 0, 1 and 3.
        val gaps = ReadingGaps.of(sentences, { it in setOf(0, 1, 3) }, PauseSettings())
        assertEquals(
            listOf(
                PauseType.HEADING.defaultMs,
                PauseType.PERIOD.defaultMs,
                PauseType.PARAGRAPH.defaultMs,
                PauseType.EXCLAMATION.defaultMs,
                PauseType.CHAPTER.defaultMs,
            ),
            gaps,
        )
    }

    @Test
    fun `user pauses are used and kept within limits`() {
        val pauses = PauseSettings().with(PauseType.QUESTION, 900).with(PauseType.PERIOD, 99_999)
        val gaps = ReadingGaps.of(sentences, { false }, pauses, chapterEnd = false)
        assertEquals(900, gaps[2])
        assertEquals(PauseType.PERIOD.maxMs, gaps[1])
    }

    @Test
    fun `a rhythm preset is recognised after it is applied`() {
        val r = ReadingRhythm.BEDTIME
        val prefs =
            PlaybackPrefs(
                speed = r.speed,
                pitch = r.pitch,
                volume = r.volume,
                expressiveness = r.expressiveness,
                pauses = PauseSettings().scaled(r.pauseScale),
            )
        assertTrue(r.matches(prefs))
        assertTrue(!ReadingRhythm.FAST.matches(prefs))
        assertTrue(ReadingRhythm.NORMAL.matches(PlaybackPrefs()))
    }

    @Test
    fun `a book's own speed wins over the default speed`() {
        val prefs = PlaybackPrefs(speed = 1.2f, bookSpeeds = mapOf("b1" to 0.9f))
        assertEquals(0.9f, prefs.speedFor("b1"))
        assertEquals(1.2f, prefs.speedFor("b2"))
    }
}
