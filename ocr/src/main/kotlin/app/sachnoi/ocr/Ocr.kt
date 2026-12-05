package app.sachnoi.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Tesseract language data for Vietnamese (Apache-2.0, github.com/tesseract-ocr). */
enum class OcrModel(
    val label: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
) {
    /** tessdata_best: LSTM float model, slower but noticeably more accurate on diacritics. */
    ACCURATE(
        "Chính xác",
        "https://raw.githubusercontent.com/tesseract-ocr/tessdata_best/main/vie.traineddata",
        12_435_550,
        "b6b49293d95d0b6dbd8780174627e82c75be957b6f4ed9862155540d6b00bb45",
    ),

    /** tessdata_fast: integer model, a few times faster. */
    FAST(
        "Nhanh",
        "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/main/vie.traineddata",
        531_275,
        "79df64caf7bcfb2a27df5042ecb6121e196eada34da774956995747636d5bfa1",
    ),
}

/** Where language data lives (`files/tessdata-<model>/tessdata/vie.traineddata`) and how it gets there. */
class OcrLanguageData(
    context: Context,
) {
    private val root = context.applicationContext.filesDir
    private val assets = context.applicationContext.assets

    /** The directory Tesseract's `init` wants: the parent of `tessdata/`. */
    fun dataPath(model: OcrModel): File = File(root, "tessdata-${model.name.lowercase()}")

    private fun file(model: OcrModel) = File(dataPath(model), "tessdata/$LANGUAGE.traineddata")

    fun isInstalled(model: OcrModel): Boolean = file(model).let { it.isFile && it.length() == model.sizeBytes }

    /** The model OCR uses: [OcrModel.ACCURATE] once downloaded, else the bundled [OcrModel.FAST]. */
    fun bestInstalled(): OcrModel {
        if (isInstalled(OcrModel.ACCURATE)) return OcrModel.ACCURATE
        installBundled()
        return OcrModel.FAST
    }

    /** Copies the [OcrModel.FAST] data shipped in the APK into place (once). */
    @Synchronized
    fun installBundled() {
        if (isInstalled(OcrModel.FAST)) return
        val target = file(OcrModel.FAST)
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        assets.open("tessdata/$LANGUAGE.traineddata").use { input -> tmp.outputStream().use { input.copyTo(it) } }
        if (!tmp.renameTo(target)) throw IOException("Không cài được dữ liệu OCR")
    }

    /** Downloads (resuming a partial file) and verifies [model]; [onProgress] gets 0..1. */
    suspend fun download(
        model: OcrModel,
        onProgress: (Float) -> Unit = {},
    ) = withContext(Dispatchers.IO) {
        if (isInstalled(model)) return@withContext
        val target = file(model)
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, target.name + ".part")
        if (part.length() > model.sizeBytes) part.delete()
        var done = part.length()
        if (done < model.sizeBytes) {
            val conn = URL(model.url).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = TIMEOUT_MS
                conn.readTimeout = TIMEOUT_MS
                if (done > 0) conn.setRequestProperty("Range", "bytes=$done-")
                val code = conn.responseCode
                if (code != HttpURLConnection.HTTP_OK &&
                    code != HttpURLConnection.HTTP_PARTIAL
                ) {
                    throw IOException("HTTP $code")
                }
                if (code == HttpURLConnection.HTTP_OK) done = 0 // server ignored the range
                RandomAccessFile(part, "rw").use { out ->
                    out.setLength(done)
                    out.seek(done)
                    conn.inputStream.use { input ->
                        val buf = ByteArray(BUFFER)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            onProgress(done.toFloat() / model.sizeBytes)
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
        }
        if (part.length() != model.sizeBytes || sha256(part) != model.sha256) {
            part.delete()
            throw IOException("Dữ liệu OCR tải về bị lỗi, hãy thử lại")
        }
        if (!part.renameTo(target)) throw IOException("Không lưu được dữ liệu OCR")
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(BUFFER)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val LANGUAGE = "vie"
        private const val TIMEOUT_MS = 30_000
        private const val BUFFER = 64 * 1024
    }
}

/** Renders PDF pages to white-background bitmaps for OCR ([PdfRenderer], Android 5+). */
class PdfPageRenderer(
    file: File,
) : Closeable {
    private val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(fd)

    val pageCount: Int get() = renderer.pageCount

    /** [dpi] dots per inch, capped so the longer side stays under [maxSide] pixels. */
    fun render(
        pageIndex: Int,
        dpi: Int = DEFAULT_DPI,
        maxSide: Int = MAX_SIDE,
    ): Bitmap =
        synchronized(renderer) {
            renderer.openPage(pageIndex).use { page ->
                var scale = dpi / POINTS_PER_INCH
                val longest = maxOf(page.width, page.height) * scale
                if (longest > maxSide) scale *= maxSide / longest
                val w = (page.width * scale).toInt().coerceAtLeast(1)
                val h = (page.height * scale).toInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(
                    bitmap,
                    null,
                    Matrix().apply { setScale(scale, scale) },
                    PdfRenderer.Page.RENDER_MODE_FOR_PRINT,
                )
                bitmap
            }
        }

    /** Width and height of a page in PDF points (1/72 inch). */
    fun pageSize(pageIndex: Int): Pair<Int, Int> =
        synchronized(renderer) { renderer.openPage(pageIndex).use { it.width to it.height } }

    /** A page for the screen: [widthPx] wide, the height following the page's own shape. */
    fun renderToWidth(
        pageIndex: Int,
        widthPx: Int,
    ): Bitmap =
        synchronized(renderer) {
            renderer.openPage(pageIndex).use { page ->
                val scale = widthPx.toFloat() / page.width
                val h = (page.height * scale).toInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, Matrix().apply { setScale(scale, scale) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            }
        }

    override fun close() {
        // Not while a page is being drawn on another thread.
        synchronized(renderer) {
            renderer.close()
            fd.close()
        }
    }

    companion object {
        const val DEFAULT_DPI = 300
        const val MAX_SIDE = 3600
        private const val POINTS_PER_INCH = 72f
    }
}

/**
 * Tesseract (LSTM) for Vietnamese. Not thread-safe: one instance per worker.
 * Output: one line per text line, a blank line between paragraphs.
 */
class TesseractOcr(
    dataPath: File,
) : Closeable {
    private val api = TessBaseAPI()

    init {
        if (!api.init(dataPath.absolutePath, OcrLanguageData.LANGUAGE, TessBaseAPI.OEM_LSTM_ONLY)) {
            api.recycle()
            throw IOException("Không khởi động được Tesseract")
        }
        api.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
    }

    /**
     * Text of [bitmap]: paragraphs separated by a blank line. Paragraphs Tesseract is not
     * confident about (usually drawings and photos read as letters) and lines that are mostly
     * not letters are left out.
     */
    fun recognize(bitmap: Bitmap): String =
        synchronized(api) {
            api.setImage(bitmap)
            api.utF8Text // runs recognition
            val paragraphs = ArrayList<String>()
            val it = api.resultIterator
            if (it != null) {
                try {
                    it.begin()
                    do {
                        val text = it.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_PARA)?.trim().orEmpty()
                        if (text.isEmpty() ||
                            it.confidence(TessBaseAPI.PageIteratorLevel.RIL_PARA) < MIN_CONFIDENCE
                        ) {
                            continue
                        }
                        val lines =
                            text.lines().map { l -> l.trim() }.filter { l ->
                                l.isNotEmpty() &&
                                    letterRatio(l) >= MIN_LETTER_RATIO
                            }
                        if (lines.isNotEmpty()) paragraphs += lines.joinToString(NL)
                    } while (it.next(TessBaseAPI.PageIteratorLevel.RIL_PARA))
                } finally {
                    it.delete()
                }
            }
            api.clear()
            // The page number and title line at the top or bottom is not part of the text.
            OcrRunningHeads.strip(OcrPostCorrect.correct(paragraphs.joinToString(NL + NL)))
        }

    private fun letterRatio(line: String): Float {
        val visible = line.count { !it.isWhitespace() }
        return if (visible == 0) 0f else line.count { it.isLetter() }.toFloat() / visible
    }

    /** Asks a running [recognize] to stop early (from another thread). */
    fun stop() = api.stop()

    override fun close() = api.recycle()

    private companion object {
        const val MIN_CONFIDENCE = 55f
        const val MIN_LETTER_RATIO = 0.6f
        val NL: String = Char(10).toString()
    }
}
