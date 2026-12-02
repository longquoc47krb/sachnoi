package app.sachnoi.feature.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.sachnoi.audio.cache.AudioCache
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.data.PerformanceSettings
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.core.data.PronunciationRepository
import app.sachnoi.core.data.SentenceRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeout

/** Where a book's pre-rendering stands, for the reader. */
data class PrerenderStatus(
    val state: State,
    /** 0..1 over the requested chapters. */
    val progress: Float = 0f,
    val message: String? = null,
) {
    enum class State { WAITING_FOR_CHARGER, RUNNING, DONE, FULL, FAILED }
}

/**
 * Renders chapters ahead into [AudioCache] while the phone charges (`requiresCharging`), with the
 * voice, speed, pitch and pronunciations in use when it runs. Sentences already cached are skipped,
 * so a run stopped by unplugging continues where it left off next time.
 */
object Prerender {
    fun enqueue(
        context: Context,
        bookId: String,
        fromChapter: Int,
        toChapter: Int,
    ) {
        val request =
            OneTimeWorkRequestBuilder<PrerenderWorker>()
                .setInputData(
                    workDataOf(
                        PrerenderWorker.KEY_BOOK_ID to bookId,
                        PrerenderWorker.KEY_FROM to fromChapter,
                        PrerenderWorker.KEY_TO to toChapter,
                    ),
                ).setConstraints(
                    Constraints
                        .Builder()
                        .setRequiresCharging(true)
                        .setRequiresStorageNotLow(true)
                        .build(),
                ).build()
        WorkManager.getInstance(context).enqueueUniqueWork(workName(bookId), ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(
        context: Context,
        bookId: String,
    ) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(bookId))
    }

    /** Null when nothing was requested for this book (or it was cancelled). */
    fun observe(
        context: Context,
        bookId: String,
    ): Flow<PrerenderStatus?> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(workName(bookId)).map { infos ->
            val info = infos.lastOrNull() ?: return@map null
            when (info.state) {
                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED ->
                    PrerenderStatus(
                        PrerenderStatus.State.WAITING_FOR_CHARGER,
                        info.progress.getFloat(PrerenderWorker.KEY_PROGRESS, 0f),
                    )
                WorkInfo.State.RUNNING ->
                    PrerenderStatus(
                        PrerenderStatus.State.RUNNING,
                        info.progress.getFloat(PrerenderWorker.KEY_PROGRESS, 0f),
                    )
                WorkInfo.State.SUCCEEDED ->
                    if (info.outputData.getBoolean(PrerenderWorker.KEY_FULL, false)) {
                        PrerenderStatus(
                            PrerenderStatus.State.FULL,
                            info.outputData.getFloat(PrerenderWorker.KEY_PROGRESS, 0f),
                        )
                    } else {
                        PrerenderStatus(PrerenderStatus.State.DONE, 1f)
                    }
                WorkInfo.State.FAILED ->
                    PrerenderStatus(
                        PrerenderStatus.State.FAILED,
                        message = info.outputData.getString(PrerenderWorker.KEY_ERROR),
                    )
                WorkInfo.State.CANCELLED -> null
            }
        }

    private fun workName(bookId: String) = "prerender:$bookId"
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface PrerenderDependencies {
    fun library(): LibraryRepository

    fun sentences(): SentenceRepository

    fun settings(): PlaybackSettingsRepository

    fun pronunciations(): PronunciationRepository

    fun audioCache(): AudioCache

    fun performance(): PerformanceSettings
}

class PrerenderWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val deps = EntryPointAccessors.fromApplication(applicationContext, PrerenderDependencies::class.java)
        val cache = deps.audioCache()
        if (!cache.enabled) return failure("Máy cần Android 10 trở lên để lưu audio đọc trước.")
        val bookId = inputData.getString(KEY_BOOK_ID) ?: return failure("Thiếu sách")
        val book = deps.library().book(bookId)?.takeIf { it.chapterCount > 0 } ?: return Result.success()
        val from = inputData.getInt(KEY_FROM, 0).coerceIn(0, book.chapterCount - 1)
        val to = inputData.getInt(KEY_TO, book.chapterCount - 1).coerceIn(from, book.chapterCount - 1)
        val prefs = deps.settings().prefs.first()
        val dictionary = deps.pronunciations().dictionaryFor(bookId).first()
        runCatching { setForeground(foregroundInfo(book.title, 0f)) }
            .onFailure { Log.i(TAG, "running without a foreground notification", it) }

        val tuning = Expressiveness.piperTuning(prefs.expressiveness)
        val engines =
            EngineHolder(
                { Engines.create(applicationContext, it, tuning, deps.performance().current.threads) },
                Engines::engineIdOf,
            )
        try {
            return coroutineScope {
                val audio =
                    SentenceAudio(
                        engines,
                        plan =
                            SpeechText.planner(
                                { dictionary },
                                vietnamizeEnglish = { prefs.vietnamizeEnglish },
                                englishPhonemes = { prefs.englishPhonemes },
                                normalize = { prefs.normalizeText },
                            ),
                        cache = cache,
                        scope = this,
                        cacheTag = { tuning.cacheTag },
                        innerPauses = {
                            prefs.pauses.takeIf { it.innerPauses }?.let { p ->
                                { kind: app.sachnoi.text.normalizer.PauseKind -> ReadingGaps.msFor(p, kind) }
                            }
                        },
                    )
                val chapters = to - from + 1
                for (chapter in from..to) {
                    val sentences = deps.sentences().sentences(bookId, chapter)
                    val voices =
                        LanguageVoices.assign(
                            sentences,
                            prefs.voiceId,
                            englishVoiceFor(prefs),
                        )
                    sentences.forEachIndexed { i, sentence ->
                        if (isStopped) return@coroutineScope Result.success()
                        if (cache.isNearlyFull()) {
                            val progress = (chapter - from + i.toFloat() / sentences.size) / chapters
                            return@coroutineScope Result.success(workDataOf(KEY_FULL to true, KEY_PROGRESS to progress))
                        }
                        try {
                            withTimeout(SENTENCE_TIMEOUT_MS) {
                                audio.prerender(
                                    sentence,
                                    voices[i],
                                    prefs.speedFor(bookId),
                                    prefs.pitch,
                                    englishVoiceFor(prefs),
                                )
                            }
                        } catch (e: TimeoutCancellationException) {
                            Log.w(TAG, "sentence $chapter/$i timed out", e)
                            engines.reset()
                        } catch (e: Exception) {
                            Log.w(TAG, "sentence $chapter/$i failed", e)
                        }
                        if (i % PROGRESS_EVERY == 0) {
                            val progress = (chapter - from + i.toFloat() / sentences.size) / chapters
                            setProgress(workDataOf(KEY_PROGRESS to progress))
                        }
                    }
                    val progress = (chapter - from + 1f) / chapters
                    setProgress(workDataOf(KEY_PROGRESS to progress))
                    runCatching { setForeground(foregroundInfo(book.title, progress)) }
                }
                Result.success()
            }
        } finally {
            engines.release()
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
                NotificationChannel(CHANNEL, "Chuẩn bị audio", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification =
            NotificationCompat
                .Builder(applicationContext, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Đang chuẩn bị audio: $title")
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
        const val KEY_FROM = "from"
        const val KEY_TO = "to"
        const val KEY_PROGRESS = "progress"
        const val KEY_FULL = "full"
        const val KEY_ERROR = "error"
        private const val CHANNEL = "prerender"
        private const val NOTIFICATION_ID = 4201
        private const val PROGRESS_MAX = 1000
        private const val PROGRESS_EVERY = 10
        private const val SENTENCE_TIMEOUT_MS = 60_000L
        private const val TAG = "PrerenderWorker"
    }
}
