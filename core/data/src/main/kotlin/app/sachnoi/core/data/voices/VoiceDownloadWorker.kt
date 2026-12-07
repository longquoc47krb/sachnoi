package app.sachnoi.core.data.voices

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Downloads one [VoicePackage] in the background:
 * - resumes interrupted files with HTTP Range (`<file>.part` survives retries and app restarts);
 * - checks every file's size and SHA-256 before installing;
 * - installs atomically: files land in `voices/<dir>/` and `.complete` is written last.
 * Network errors return [Result.retry] (WorkManager backs off and resumes).
 */
class VoiceDownloadWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        VoiceCatalogSync.loadSaved(applicationContext)
        val voice = inputData.getString(KEY_VOICE_ID)?.let(VoiceCatalog::byId) ?: return Result.failure()
        val voicesDir = applicationContext.getExternalFilesDir("voices") ?: return Result.failure()
        val staging = File(voicesDir, ".downloads/${voice.dirName}").apply { mkdirs() }
        runCatching { setForeground(foregroundInfo(voice, 0)) }
        return withContext(Dispatchers.IO) {
            try {
                var done =
                    voice.files.sumOf { f ->
                        listOf(
                            File(staging, f.name),
                            File(staging, f.name + ".part"),
                        ).firstOrNull { it.isFile }?.length()
                            ?: 0L
                    }
                for (file in voice.files) {
                    val target = File(staging, file.name)
                    if (target.isFile && target.length() == file.sizeBytes && sha256(target) == file.sha256) continue
                    val part = File(staging, file.name + ".part")
                    download(file, part) { bytes ->
                        done += bytes
                        report(voice, done)
                    }
                    check(
                        part.length() == file.sizeBytes,
                    ) { "${file.name}: size ${part.length()} != ${file.sizeBytes}" }
                    if (sha256(part) != file.sha256) {
                        part.delete()
                        error("${file.name}: checksum mismatch")
                    }
                    check(part.renameTo(target)) { "cannot move ${file.name}" }
                }
                install(voice, staging, File(voicesDir, voice.dirName))
                Result.success()
            } catch (e: IOException) {
                Log.w(TAG, "download interrupted, will resume", e)
                if (runAttemptCount <
                    MAX_ATTEMPTS
                ) {
                    Result.retry()
                } else {
                    Result.failure(workDataOf(KEY_ERROR to e.message))
                }
            } catch (e: IllegalStateException) {
                Log.e(TAG, "download failed", e)
                Result.failure(workDataOf(KEY_ERROR to e.message))
            }
        }
    }

    private suspend fun download(
        file: RemoteFile,
        part: File,
        onBytes: suspend (Long) -> Unit,
    ) {
        val already = if (part.isFile) part.length() else 0L
        if (already >= file.sizeBytes) return
        val conn = (URL(file.url).openConnection() as HttpURLConnection)
        conn.connectTimeout = TIMEOUT_MS
        conn.readTimeout = TIMEOUT_MS
        conn.instanceFollowRedirects = true
        if (already > 0) conn.setRequestProperty("Range", "bytes=$already-")
        try {
            val code = conn.responseCode
            val resumed = code == HttpURLConnection.HTTP_PARTIAL
            if (code != HttpURLConnection.HTTP_OK && !resumed) throw IOException("HTTP $code for ${file.name}")
            RandomAccessFile(part, "rw").use { out ->
                if (resumed) out.seek(already) else out.setLength(0)
                if (!resumed && already > 0) onBytes(-already) // server ignored Range: start over
                conn.inputStream.use { input ->
                    val buffer = ByteArray(BUFFER)
                    var sinceReport = 0L
                    while (true) {
                        currentCoroutineContextEnsureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        sinceReport += n
                        if (sinceReport >= REPORT_EVERY) {
                            onBytes(sinceReport)
                            sinceReport = 0
                        }
                    }
                    onBytes(sinceReport)
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun currentCoroutineContextEnsureActive() =
        kotlinx.coroutines.currentCoroutineContext().ensureActive()

    private fun install(
        voice: VoicePackage,
        staging: File,
        target: File,
    ) {
        target.deleteRecursively()
        target.mkdirs()
        for (file in voice.files) {
            check(File(staging, file.name).renameTo(File(target, file.name))) { "cannot install ${file.name}" }
        }
        File(target, COMPLETE_MARKER).writeText(voice.files.joinToString("\n") { "${it.name} ${it.sha256}" })
        staging.deleteRecursively()
    }

    private suspend fun report(
        voice: VoicePackage,
        done: Long,
    ) {
        setProgress(workDataOf(KEY_DONE to done, KEY_TOTAL to voice.totalBytes))
        val percent = (done * 100 / voice.totalBytes).toInt()
        if (percent != lastPercent) {
            lastPercent = percent
            runCatching { setForeground(foregroundInfo(voice, percent)) }
        }
    }

    private var lastPercent = -1

    private fun foregroundInfo(
        voice: VoicePackage,
        percent: Int,
    ): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Tải giọng đọc", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification =
            NotificationCompat
                .Builder(applicationContext, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Đang tải ${voice.displayName}")
                .setContentText("$percent%")
                .setProgress(100, percent, false)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val KEY_VOICE_ID = "voice_id"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        const val KEY_ERROR = "error"
        const val COMPLETE_MARKER = ".complete"
        private const val TAG = "VoiceDownload"
        private const val CHANNEL = "voice_downloads"
        private const val NOTIFICATION_ID = 4201
        private const val TIMEOUT_MS = 30_000
        private const val BUFFER = 64 * 1024
        private const val REPORT_EVERY = 512 * 1024L
        private const val MAX_ATTEMPTS = 10

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(BUFFER)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
