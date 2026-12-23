package app.sachnoi.text.phonemizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PronunciationDiagnosticsTest {
    @Test
    fun `shows onset rhyme tone and phonemes per word`() {
        val words = PronunciationDiagnostics.analyze("Người khuỷu gì")
        assertEquals(listOf("ng", "kh", "g"), words.map { it.onset })
        assertEquals(listOf("ươi", "uyu", "i"), words.map { it.rhyme })
        assertEquals(listOf("huyền", "hỏi", "huyền"), words.map { it.tone })
        assertTrue(words.all { it.known })
    }

    /**
     * Prints the analysis of a text given on the command line:
     *   ./gradlew :text:phonemizer-vi:test --tests '*PronunciationDiagnosticsTest*' -Dpron.text="Nguyễn ngồi"
     * or, where the console mangles accents (Windows), -Dpron.file=<UTF-8 text file>, one text per line.
     * Without either it prints a sample.
     */
    @Test
    fun `prints a report`() {
        val file = System.getProperty("pron.file")?.takeIf { it.isNotBlank() }?.let(::File)
        val text =
            file?.readText(Charsets.UTF_8)
                ?: System.getProperty("pron.text")?.takeIf { it.isNotBlank() }
                ?: "Mẹ bảo rằng sữa vẫn còn trong tủ lạnh"
        text.lines().filter { it.isNotBlank() }.forEach { println(PronunciationDiagnostics.report(it)) }
        return
    }
}
