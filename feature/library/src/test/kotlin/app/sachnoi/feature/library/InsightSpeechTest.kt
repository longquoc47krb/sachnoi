package app.sachnoi.feature.library

import app.sachnoi.core.data.ai.ChapterInsight
import app.sachnoi.core.data.ai.InsightCharacter
import org.junit.Assert.assertEquals
import org.junit.Test

class InsightSpeechTest {
    private val insight =
        ChapterInsight(
            summary = "Cậu bé lên đường",
            keyPoints = listOf("Rời làng.", "Gặp một ông lão"),
            characters = listOf(InsightCharacter("Santiago", "cậu bé chăn cừu"), InsightCharacter("Ông lão", "")),
            themes = listOf("Số phận", "Ước mơ"),
            analysis = "Hành trình là điều quan trọng",
            reflection = "Nên dám theo đuổi ước mơ.",
            model = null,
            createdAt = 0,
        )

    @Test
    fun `the summary is read with its key points as sentences`() {
        assertEquals(
            "Chương 1.\nCậu bé lên đường.\nÝ chính: Rời làng. Gặp một ông lão.",
            InsightSpeech.chapter("Chương 1", insight, InsightSpeech.Part.SUMMARY),
        )
    }

    @Test
    fun `the analysis lists themes and people before the text`() {
        assertEquals(
            "Chương 1.\nChủ đề: Số phận. Ước mơ.\nNhân vật: Santiago, cậu bé chăn cừu. Ông lão.\n" +
                "Hành trình là điều quan trọng.",
            InsightSpeech.chapter("Chương 1", insight, InsightSpeech.Part.ANALYSIS),
        )
    }

    @Test
    fun `empty parts are left out`() {
        val bare = insight.copy(reflection = "  ")
        assertEquals("Chương 1.", InsightSpeech.chapter("Chương 1", bare, InsightSpeech.Part.REFLECTION))
    }
}
