package app.sachnoi.core.data.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightCodecTest {
    @Test
    fun `long chapters are split on paragraphs, keeping order and every word`() {
        val paragraphs = (1..10).map { "Đoạn $it " + "chữ ".repeat(30) }
        val parts = InsightCodec.parts(paragraphs, 400)
        assertTrue(parts.size > 1)
        assertTrue(parts.all { it.length <= 400 })
        assertEquals(paragraphs.joinToString("\n"), parts.joinToString("\n"))
        // A paragraph longer than a part is cut, not dropped.
        assertEquals(listOf("a".repeat(400), "a".repeat(100)), InsightCodec.parts(listOf("a".repeat(500)), 400))
    }

    @Test
    fun `chapter insight survives saving, and an untidy answer is cleaned`() {
        val answer =
            JSONObject(
                """
                {"summary": " Zlatan sang Barca. ", "key_points": ["Gặp Pep", "", "Mất vị trí"],
                 "characters": [{"name": "Pep", "role": "HLV"}, {"name": "", "role": "x"}],
                 "themes": ["cá tính"], "analysis": "Phân tích.", "reflection": "Cảm nghĩ."}
                """.trimIndent(),
            )
        val i = InsightCodec.chapterFrom(answer).copy(model = "m:free", createdAt = 42)
        assertEquals("Zlatan sang Barca.", i.summary)
        assertEquals(listOf("Gặp Pep", "Mất vị trí"), i.keyPoints)
        assertEquals(1, i.characters.size)
        assertEquals(i, InsightCodec.chapterFrom(InsightCodec.toJson(i)))
    }
}
