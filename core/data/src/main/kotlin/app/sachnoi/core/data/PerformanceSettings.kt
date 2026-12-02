package app.sachnoi.core.data

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs
import app.sachnoi.core.model.DeviceSpecs
import app.sachnoi.core.model.PerformanceMode
import app.sachnoi.core.model.PerformanceProfile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The reader's performance mode and the profile it gives on this phone. A fresh install is
 * [PerformanceMode.AUTO]. A change reaches what is built later (a voice engine, the next read);
 * the audio cache size is set once per level by [consumeLevelChange].
 */
@Singleton
class PerformanceSettings
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        private val prefs = context.getSharedPreferences("performance", Context.MODE_PRIVATE)

        /** RAM and cores do not change; free storage is read again when the profile is rebuilt. */
        private val ramGb: Double by lazy {
            val info = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
            info.totalMem / BYTES_PER_GB
        }

        val specs: DeviceSpecs
            get() = DeviceSpecs(ramGb, Runtime.getRuntime().availableProcessors(), freeStorage())

        private val _mode = MutableStateFlow(PerformanceMode.of(prefs.getString(MODE, null)))
        val mode: StateFlow<PerformanceMode> = _mode.asStateFlow()

        private val _profile = MutableStateFlow(PerformanceProfile.of(_mode.value, specs))
        val profile: StateFlow<PerformanceProfile> = _profile.asStateFlow()

        /** The profile in force now (what the player and the caches read). */
        val current: PerformanceProfile get() = _profile.value

        /** What [PerformanceMode.AUTO] chooses on this phone. */
        val detected: PerformanceMode get() = PerformanceProfile.detect(specs)

        fun setMode(mode: PerformanceMode) {
            prefs.edit().putString(MODE, mode.name).apply()
            _mode.value = mode
            _profile.value = PerformanceProfile.of(mode, specs)
        }

        /**
         * The profile to apply to the audio cache when the level differs from the last one applied
         * (the first start, or after the reader changed mode); null when nothing changed. So a cache
         * size the reader sets by hand is kept until the level changes.
         */
        fun consumeLevelChange(): PerformanceProfile? {
            val now = _profile.value
            if (prefs.getString(APPLIED, null) == now.mode.name) return null
            prefs.edit().putString(APPLIED, now.mode.name).apply()
            return now
        }

        private fun freeStorage(): Long =
            runCatching {
                StatFs(context.filesDir.path).availableBytes
            }.getOrDefault(Long.MAX_VALUE)

        private companion object {
            const val MODE = "mode"
            const val APPLIED = "applied_level"
            const val BYTES_PER_GB = 1024.0 * 1024 * 1024
        }
    }
