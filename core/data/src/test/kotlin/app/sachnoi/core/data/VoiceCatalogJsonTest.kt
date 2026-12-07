package app.sachnoi.core.data

import app.sachnoi.core.data.voices.VoiceCatalogJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCatalogJsonTest {
    private val sha = "a".repeat(64)

    private fun file(
        name: String,
        url: String = "https://example.com/$name",
        size: Long = 10,
        hash: String = sha,
    ) = """{"name":"$name","url":"$url","size":$size,"sha256":"$hash"}"""

    private fun voice(
        dir: String,
        files: String = "${file("model.onnx")},${file("tokens.txt")}",
        name: String = "Lạc Phi (nữ)",
    ) = """{"dir":"$dir","name":"$name","files":[$files]}"""

    private fun catalog(vararg voices: String) = """{"version":1,"voices":[${voices.joinToString(",")}]}"""

    @Test
    fun `a voice becomes a pack with its files and defaults`() {
        val v = VoiceCatalogJson.parse(catalog(voice("user-lac-phi"))).single()
        assertEquals("piper:user-lac-phi", v.voiceId)
        assertEquals("user-lac-phi", v.dirName)
        assertEquals("Lạc Phi (nữ)", v.displayName)
        assertEquals(listOf("model.onnx", "tokens.txt"), v.files.map { it.name })
        assertEquals(20L, v.totalBytes)
        assertEquals(4, v.minRamGb)
    }

    @Test
    fun `a bad voice is skipped and the others stay`() {
        val voices =
            VoiceCatalogJson.parse(
                catalog(
                    voice("ok"),
                    voice("../escape"),
                    voice("plain", files = "${file("model.onnx")},${file("tokens.txt", url = "http://example.com/t")}"),
                    voice("hash", files = "${file("model.onnx")},${file("tokens.txt", hash = "zz")}"),
                    voice("nomodel", files = file("tokens.txt")),
                    voice("path", files = "${file("model.onnx")},${file("../tokens.txt")}"),
                    voice("empty", name = " "),
                ),
            )
        assertEquals(listOf("ok"), voices.map { it.dirName })
    }

    @Test
    fun `the same folder twice counts once and junk gives nothing`() {
        assertEquals(1, VoiceCatalogJson.parse(catalog(voice("a"), voice("a"))).size)
        assertTrue(VoiceCatalogJson.parse("not json").isEmpty())
        assertTrue(VoiceCatalogJson.parse("""{"voices":5}""").isEmpty())
    }
}
