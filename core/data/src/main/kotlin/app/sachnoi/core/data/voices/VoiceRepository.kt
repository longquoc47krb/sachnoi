package app.sachnoi.core.data.voices

import android.app.ActivityManager
import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import app.sachnoi.core.data.PlaybackSettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

enum class VoiceState { NOT_INSTALLED, WAITING, DOWNLOADING, INSTALLED, FAILED }

data class VoiceStatus(
    val voice: VoicePackage,
    val state: VoiceState,
    /** 0..1 while downloading. */
    val progress: Float = 0f,
    val error: String? = null,
)

/** RAM and CPU of this device, to compare with a voice's recommendation. */
data class DeviceProfile(
    val ramGb: Int,
    val cores: Int,
) {
    fun meets(voice: VoicePackage): Boolean = ramGb >= voice.minRamGb && cores >= voice.recommendedCores
}

@Singleton
class VoiceRepository
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val settings: PlaybackSettingsRepository,
    ) {
        private val workManager get() = WorkManager.getInstance(context)
        private val voicesDir get() = checkNotNull(context.getExternalFilesDir("voices"))

        init {
            // Voice packs of the online catalog read the last time are listed from the start, offline too.
            VoiceCatalogSync.loadSaved(context)
        }

        /** Bumped after deletes so installed state is re-read. */
        private val changes = MutableStateFlow(0)

        val device: DeviceProfile by lazy {
            val info = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
            DeviceProfile(
                ramGb = (info.totalMem / BYTES_PER_GB).roundToInt(),
                cores = Runtime.getRuntime().availableProcessors(),
            )
        }

        @OptIn(ExperimentalCoroutinesApi::class)
        fun observe(): Flow<List<VoiceStatus>> =
            VoiceCatalog.packs.flatMapLatest { packs ->
                val perVoice =
                    packs.map { voice ->
                        combine(workManager.getWorkInfosForUniqueWorkFlow(workName(voice)), changes) { infos, _ ->
                            status(voice, infos.lastOrNull())
                        }
                    }
                combine(perVoice) { it.toList() }
            }

        fun download(voice: VoicePackage) {
            val request =
                OneTimeWorkRequestBuilder<VoiceDownloadWorker>()
                    .setInputData(workDataOf(VoiceDownloadWorker.KEY_VOICE_ID to voice.voiceId))
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                    .build()
            workManager.enqueueUniqueWork(workName(voice), ExistingWorkPolicy.KEEP, request)
        }

        /** Stops the download; the partial file is kept so a later download resumes. */
        fun cancel(voice: VoicePackage) {
            workManager.cancelUniqueWork(workName(voice))
        }

        suspend fun delete(voice: VoicePackage) {
            cancel(voice)
            withContext(Dispatchers.IO) {
                File(voicesDir, voice.dirName).deleteRecursively()
                File(voicesDir, ".downloads/${voice.dirName}").deleteRecursively()
            }
            if (settings.prefs.first().voiceId ==
                voice.voiceId
            ) {
                settings.setVoice(PlaybackSettingsRepository.DEFAULT_VOICE)
            }
            workManager.pruneWork()
            changes.value++
        }

        fun isInstalled(voice: VoicePackage): Boolean {
            val dir = File(voicesDir, voice.dirName)
            return File(dir, VoiceDownloadWorker.COMPLETE_MARKER).isFile ||
                voice.files.all { File(dir, it.name).isFile }
        }

        private fun status(
            voice: VoicePackage,
            info: WorkInfo?,
        ): VoiceStatus =
            when (info?.state) {
                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED ->
                    if (isInstalled(
                            voice,
                        )
                    ) {
                        VoiceStatus(
                            voice,
                            VoiceState.INSTALLED,
                        )
                    } else {
                        VoiceStatus(voice, VoiceState.WAITING, progressOf(info))
                    }
                WorkInfo.State.RUNNING -> VoiceStatus(voice, VoiceState.DOWNLOADING, progressOf(info))
                WorkInfo.State.FAILED ->
                    if (isInstalled(voice)) {
                        VoiceStatus(voice, VoiceState.INSTALLED)
                    } else {
                        VoiceStatus(
                            voice,
                            VoiceState.FAILED,
                            error = info.outputData.getString(VoiceDownloadWorker.KEY_ERROR),
                        )
                    }
                else -> VoiceStatus(voice, if (isInstalled(voice)) VoiceState.INSTALLED else VoiceState.NOT_INSTALLED)
            }

        private fun progressOf(info: WorkInfo): Float {
            val done = info.progress.getLong(VoiceDownloadWorker.KEY_DONE, 0)
            val total = info.progress.getLong(VoiceDownloadWorker.KEY_TOTAL, 0)
            return if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
        }

        private fun workName(voice: VoicePackage) = "voice-download:${voice.voiceId}"

        private companion object {
            const val BYTES_PER_GB = 1024.0 * 1024 * 1024
            const val BACKOFF_SECONDS = 30L
        }
    }
