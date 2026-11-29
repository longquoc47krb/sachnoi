package app.sachnoi.core.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import app.sachnoi.core.model.BookFormat
import app.sachnoi.parser.api.ParsedBook
import java.io.File
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.roundToInt

/** Saves a small JPEG cover: the book's own cover image, or the first PDF page. */
class CoverExtractor
    @Inject
    constructor() {
        suspend fun extract(
            book: ParsedBook,
            format: BookFormat,
            source: File,
            target: File,
        ): Boolean {
            val bitmap =
                runCatching {
                    book.coverImage()?.let(::decodeScaled)
                        ?: if (format == BookFormat.PDF) renderFirstPdfPage(source) else null
                }.getOrNull() ?: return false
            target.parentFile?.mkdirs()
            target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
            bitmap.recycle()
            return true
        }

        /** Saves any image (a cover the reader picked) as the same small JPEG. */
        fun saveImage(
            bytes: ByteArray,
            target: File,
        ): Boolean {
            val bitmap = runCatching { decodeScaled(bytes) }.getOrNull() ?: return false
            target.parentFile?.mkdirs()
            target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
            bitmap.recycle()
            return true
        }

        private fun decodeScaled(bytes: ByteArray): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
            val decoded =
                BitmapFactory.decodeByteArray(
                    bytes,
                    0,
                    bytes.size,
                    BitmapFactory.Options().apply {
                        inSampleSize =
                            sample
                    },
                )
                    ?: return null
            return fit(decoded)
        }

        private fun renderFirstPdfPage(file: File): Bitmap? =
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { renderer ->
                    if (renderer.pageCount == 0) return null
                    renderer.openPage(0).use { page ->
                        val scale = MAX_SIDE.toFloat() / max(page.width, page.height)
                        val bitmap =
                            Bitmap.createBitmap(
                                (page.width * scale).roundToInt().coerceAtLeast(1),
                                (page.height * scale).roundToInt().coerceAtLeast(1),
                                Bitmap.Config.ARGB_8888,
                            )
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmap
                    }
                }
            }

        private fun fit(bitmap: Bitmap): Bitmap {
            val longest = max(bitmap.width, bitmap.height)
            if (longest <= MAX_SIDE) return bitmap
            val scale = MAX_SIDE.toFloat() / longest
            val scaled =
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scale).roundToInt(),
                    (bitmap.height * scale).roundToInt(),
                    true,
                )
            if (scaled !== bitmap) bitmap.recycle()
            return scaled
        }

        private companion object {
            const val MAX_SIDE = 900
            const val JPEG_QUALITY = 85
        }
    }
