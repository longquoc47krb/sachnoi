package app.sachnoi.core.data.ocr

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.ocr.OcrLanguageData
import app.sachnoi.ocr.PdfPageRenderer
import app.sachnoi.ocr.TesseractOcr
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** OCR progress of one book, for the reader. */
data class OcrStatus(
    val state: State,
    /** 0..1 over the pages of the book. */
    val progress: Float = 0f,
    val message: String? = null,
) {
    enum class State { QUEUED, RUNNING, DONE, FAILED }
}

/**
 * Recognises the text of scanned PDF pages (Tesseract, Vietnamese) in the background, page by
 * page, with a progress notification. Pages that already have a text layer are skipped unless
 * [Ocr.start] is asked to redo everything; pages already recognised are skipped, so a stopped
 * run continues where it left off.
 */
object Ocr {
    fun start(
        context: Context,
        bookId: String,
        allPages: Boolean,
    ) {
        val request =
            OneTimeWorkRequestBuilder<OcrWorker>()
                .setInputData(workDataOf(OcrWorker.KEY_BOOK_ID to bookId, OcrWorker.KEY_ALL_PAGES to allPages))
                .build()
        WorkManager.getInstance(context).enqueueUniqueWork(workName(bookId), ExistingWorkPolicy.KEEP, request)
    }

    fun cancel(
        context: Context,
        bookId: String,
    ) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(bookId))
    }

    fun observe(
        context: Context,
        bookId: String,
    ): Flow<OcrStatus?> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(workName(bookId)).map { infos ->
            val info = infos.lastOrNull() ?: return@map null
            val progress = info.progress.getFloat(OcrWorker.KEY_PROGRESS, 0f)
            when (info.state) {
                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> OcrStatus(OcrStatus.State.QUEUED, progress)
                WorkInfo.State.RUNNING -> OcrStatus(OcrStatus.State.RUNNING, progress)
                WorkInfo.State.SUCCEEDED -> OcrStatus(OcrStatus.State.DONE, 1f)
                WorkInfo.State.FAILED ->
                    OcrStatus(
                        OcrStatus.State.FAILED,
                        message = info.outputData.getString(OcrWorker.KEY_ERROR),
                    )
                WorkInfo.State.CANCELLED -> null
            }
        }

    private fun workName(bookId: String) = "ocr:$bookId"
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface OcrDependencies {
    fun library(): LibraryRepository
}

class OcrWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val library = EntryPointAccessors.fromApplication(applicationContext, OcrDependencies::class.java).library()
        val bookId = inputData.getString(KEY_BOOK_ID) ?: return Result.failure()
        val allPages = inputData.getBoolean(KEY_ALL_PAGES, false)
        val book = library.book(bookId) ?: return Result.success()
        val file = library.bookFile(bookId) ?: return Result.success()
        val pages = library.pageCount(bookId) ?: return failure("Chỉ nhận dạng chữ được cho sách PDF")
        // Foreground: OCR takes seconds per page and some ROMs freeze background work otherwise.
        runCatching { setForeground(foregroundInfo(book.title, 0f)) }
            .onFailure { Log.i(TAG, "running without a foreground notification", it) }

        if (allPages) library.clearOcr(bookId)
        return try {
            val data = OcrLanguageData(applicationContext)
            val model = data.bestInstalled()
            var recognised = 0
            TesseractOcr(data.dataPath(model)).use { ocr ->
                PdfPageRenderer(file).use { renderer ->
                    for (page in 0 until pages) {
                        if (isStopped) return Result.success()
                        val skip =
                            library.hasOcrPage(bookId, page) ||
                                (!allPages && library.layerLetters(bookId, page) >= MIN_LAYER_LETTERS)
                        if (!skip) {
                            val bitmap = renderer.render(page)
                            val text =
                                try {
                                    ocr.recognize(bitmap)
                                } finally {
                                    bitmap.recycle()
                                }
                            library.saveOcrPage(bookId, page, text)
                            recognised++
                        }
                        val progress = (page + 1f) / pages
                        setProgress(workDataOf(KEY_PROGRESS to progress))
                        if (!skip &&
                            recognised % NOTIFY_EVERY == 0
                        ) {
                            runCatching { setForeground(foregroundInfo(book.title, progress)) }
                        }
                        // Make finished chapters readable while the rest is still being recognised.
                        if (recognised > 0 && recognised % REFRESH_EVERY == 0) library.textSourcesChanged(bookId)
                    }
                }
            }
            library.textSourcesChanged(bookId)
            Result.success()
        } catch (e: Exception) {
            Log.w(TAG, "OCR failed for $bookId", e)
            failure(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun failure(message: String) = Result.failure(workDataOf(KEY_ERROR to message))

    private fun foregroundInfo(
        title: String,
        progress: Float,
    ): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Nhận dạng chữ", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification =
            NotificationCompat
                .Builder(applicationContext, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setContentTitle("Đang nhận dạng chữ: $title")
                .setProgress(PROGRESS_MAX, (progress * PROGRESS_MAX).toInt(), false)
                .setOngoing(true)
                .setSilent(true)
                .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val KEY_BOOK_ID = "bookId"
        const val KEY_ALL_PAGES = "allPages"
        const val KEY_PROGRESS = "progress"
        const val KEY_ERROR = "error"
        private const val MIN_LAYER_LETTERS = 40
        private const val NOTIFY_EVERY = 3
        private const val REFRESH_EVERY = 20
        private const val CHANNEL = "ocr"
        private const val NOTIFICATION_ID = 4301
        private const val PROGRESS_MAX = 1000
        private const val TAG = "OcrWorker"
    }
}
