package app.sachnoi.feature.voices

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.sachnoi.feature.player.Engines
import app.sachnoi.tts.api.Voice
import app.sachnoi.tts.onnx.SherpaPiperEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Normalizer
import java.util.zip.ZipInputStream

/**
 * Installs a Piper voice the user trained or downloaded: a .zip with one `.onnx` model (exported
 * for sherpa-onnx, i.e. with its metadata) and its `tokens.txt`. The voice is checked before it is
 * installed: the token set must carry the tone digits our phonemizer writes, and the model must
 * load and speak a test sentence.
 */
class VoiceImporter(
    private val context: Context,
) {
    class ImportException(
        message: String,
    ) : Exception(message)

    /** Returns the new voice id ("piper:<dir>"). */
    suspend fun import(uri: Uri): String =
        withContext(Dispatchers.IO) {
            val voicesDir = Engines.voicesDir(context)
            val name = displayName(uri)?.substringBeforeLast('.') ?: "giong-rieng"
            val dirName = uniqueDir(voicesDir, "user-" + slug(name))
            val staging = File(voicesDir, ".import")
            staging.deleteRecursively()
            val target = File(staging, dirName)
            target.mkdirs()
            try {
                extract(uri, target)
                val model = target.listFiles { f -> f.extension == "onnx" }?.singleOrNull()
                val tokens = File(target, "tokens.txt")
                if (model == null || !tokens.isFile) {
                    throw ImportException("File zip phải có đúng một file .onnx và file tokens.txt")
                }
                if (!SherpaPiperEngine.isCompatibleTokens(tokens.readLines())) {
                    throw ImportException(
                        "Giọng này dùng bộ âm vị khác với Sách Nói (tokens.txt thiếu ký hiệu thanh điệu 2, 4, 5, 6). " +
                            "Hãy train tiếp từ giọng vi_VN-vais1000 với âm vị espeak tiếng Việt.",
                    )
                }
                // Load and speak once: a broken or un-exported model fails here, not while reading a book.
                val engine = SherpaPiperEngine(staging)
                try {
                    engine.init(
                        Voice(
                            id = SherpaPiperEngine.VOICE_PREFIX + dirName,
                            engineId = engine.id,
                            displayName = name,
                            language = "vi-VN",
                        ),
                    )
                    val pcm = engine.synthesize("Xin chào.", 1f)
                    if (pcm.samples.isEmpty()) throw ImportException("Giọng không đọc ra âm thanh")
                } catch (e: ImportException) {
                    throw e
                } catch (e: Exception) {
                    throw ImportException("Không chạy được model: ${e.message ?: e.javaClass.simpleName}")
                } finally {
                    engine.release()
                }
                File(target, COMPLETE_MARKER).writeText(name)
                val installed = File(voicesDir, dirName)
                if (!target.renameTo(installed)) throw ImportException("Không cài được giọng vào bộ nhớ máy")
                SherpaPiperEngine.VOICE_PREFIX + dirName
            } finally {
                staging.deleteRecursively()
            }
        }

    /** Copies the .onnx and tokens.txt of the archive into [dir] (entry folders are ignored). */
    private fun extract(
        uri: Uri,
        dir: File,
    ) {
        val input = context.contentResolver.openInputStream(uri) ?: throw ImportException("Không mở được file")
        var total = 0L
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                // Only the base name: never write outside [dir] ("zip slip").
                val base = entry.name.substringAfterLast('/').substringAfterLast('\\')
                val keep = base.endsWith(".onnx", ignoreCase = true) || base == "tokens.txt"
                if (!keep || base.startsWith(".")) continue
                File(dir, base).outputStream().use { out ->
                    val buf = ByteArray(BUFFER)
                    while (true) {
                        val n = zip.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_BYTES) throw ImportException("File giọng quá lớn (tối đa 500 MB)")
                        out.write(buf, 0, n)
                    }
                }
            }
        }
        if (total == 0L) throw ImportException("Không phải file zip giọng đọc")
    }

    private fun displayName(uri: Uri): String? =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()

    private fun uniqueDir(
        root: File,
        base: String,
    ): String {
        var name = base
        var n = 2
        while (File(root, name).exists()) name = "$base-${n++}"
        return name
    }

    companion object {
        const val COMPLETE_MARKER = ".complete"
        private const val BUFFER = 64 * 1024
        private const val MAX_BYTES = 500L * 1024 * 1024

        /** "Giọng Hà Nội (v2)" → "giong-ha-noi-v2". */
        fun slug(name: String): String =
            Normalizer
                .normalize(name.replace('đ', 'd').replace('Đ', 'D'), Normalizer.Form.NFD)
                .replace(Regex("""\p{M}+"""), "")
                .lowercase()
                .replace(Regex("""[^a-z0-9]+"""), "-")
                .trim('-')
                .take(MAX_SLUG)
                .ifEmpty { "giong" }

        private const val MAX_SLUG = 40

        /** Display name stored at import time. */
        fun storedName(dir: File): String? =
            File(dir, COMPLETE_MARKER).takeIf { it.isFile }?.readText()?.takeIf { it.isNotBlank() }
    }
}
