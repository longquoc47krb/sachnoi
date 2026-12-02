package app.sachnoi.feature.voices

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.sachnoi.feature.player.Engines
import app.sachnoi.tts.api.Voice
import app.sachnoi.tts.onnx.SherpaPiperEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    /**
     * Returns the new voice id ("piper:<dir>"). [nameHint] is the file name when [uri] is a plain
     * file (no display name to ask for). One import at a time: they share a staging folder.
     */
    suspend fun import(
        uri: Uri,
        nameHint: String? = null,
    ): String =
        lock.withLock {
            withContext(Dispatchers.IO) { install(uri, nameHint) }
        }

    private suspend fun install(
        uri: Uri,
        nameHint: String?,
    ): String =
        run {
            val voicesDir = Engines.voicesDir(context)
            val name = (nameHint ?: displayName(uri))?.substringBeforeLast('.') ?: "giong-rieng"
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
                // sherpa-onnx exits the whole process (it does not throw) on a malformed token list or a
                // model without its metadata: check both here, before anything is loaded.
                normalizeTokens(tokens)
                if (!hasSherpaMetadata(model)) {
                    throw ImportException(
                        "Model chưa có thông tin cho sherpa-onnx (model_type, sample_rate…). " +
                            "Hãy chuyển bằng tools/voice-training/piper_to_sachnoi.py rồi nhập file .zip mới.",
                    )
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
                val keep =
                    base.endsWith(".onnx", ignoreCase = true) ||
                        base == "tokens.txt" ||
                        base == SherpaPiperEngine.SPEAKERS_FILE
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

    /**
     * Rewrites tokens.txt with Unix line ends (files made on Windows carry "\r", which sherpa-onnx
     * reads into the id) and checks every line is "<symbol> <id>" with distinct ids.
     *
     * Symbols of more than one character ("aɪ", "oʊ": English diphthongs that newer Piper configs
     * list) are dropped: sherpa-onnx accepts one character per symbol and exits the whole app on
     * any other. Our phonemizer never writes them, so the voice reads the same without them.
     */
    private fun normalizeTokens(tokens: File) {
        val lines =
            tokens
                .readText(Charsets.UTF_8)
                .replace("\r", "")
                .split('\n')
                .filter { it.isNotEmpty() }
        val ids = HashSet<Int>()
        val kept = ArrayList<String>(lines.size)
        for (line in lines) {
            val cut = line.lastIndexOf(' ')
            val id = if (cut > 0 || line.startsWith(" ")) line.substring(cut + 1).toIntOrNull() else null
            if (cut < 0 ||
                id == null ||
                !ids.add(id)
            ) {
                throw ImportException("tokens.txt không đúng định dạng (dòng \"$line\")")
            }
            // The space symbol is the line " <id>".
            val symbol = if (cut == 0) " " else line.substring(0, cut)
            if (symbol.codePointCount(0, symbol.length) == 1) kept += line
        }
        if (kept.isEmpty()) throw ImportException("tokens.txt trống")
        tokens.writeText(kept.joinToString("\n", postfix = "\n"), Charsets.UTF_8)
    }

    /** The metadata keys sherpa-onnx needs are stored as plain strings in the ONNX file. */
    private fun hasSherpaMetadata(model: File): Boolean {
        val keys = listOf("model_type", "sample_rate").map { it.toByteArray() }
        val found = BooleanArray(keys.size)
        val buf = ByteArray(BUFFER + MAX_KEY)
        var carry = 0
        model.inputStream().use { input ->
            while (true) {
                val n = input.read(buf, carry, BUFFER)
                if (n < 0) break
                val end = carry + n
                keys.forEachIndexed { k, key -> if (!found[k] && contains(buf, end, key)) found[k] = true }
                if (found.all { it }) return true
                // Keep the tail so a key split between two reads is still found.
                carry = minOf(MAX_KEY, end)
                System.arraycopy(buf, end - carry, buf, 0, carry)
            }
        }
        return false
    }

    private fun contains(
        buf: ByteArray,
        end: Int,
        key: ByteArray,
    ): Boolean {
        outer@ for (i in 0..end - key.size) {
            for (j in key.indices) if (buf[i + j] != key[j]) continue@outer
            return true
        }
        return false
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
        private val lock = Mutex()
        const val COMPLETE_MARKER = ".complete"
        private const val BUFFER = 64 * 1024
        private const val MAX_KEY = 32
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
