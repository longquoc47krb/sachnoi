package app.sachnoi

import android.app.Application
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import app.sachnoi.core.common.ApplicationScope
import app.sachnoi.core.data.LibraryScanner
import app.sachnoi.core.data.PerformanceSettings
import app.sachnoi.feature.voices.VoiceFolderScanner
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class SachNoiApplication : Application() {
    @Inject lateinit var scanner: LibraryScanner

    @Inject lateinit var voiceScanner: VoiceFolderScanner

    @Inject lateinit var performance: PerformanceSettings

    @Inject
    @ApplicationScope
    lateinit var appScope: CoroutineScope

    @OptIn(ExperimentalFoundationApi::class)
    override fun onCreate() {
        // Smart selection hands the whole field's text to the system TextClassifier over binder; a
        // chapter in the edit field is hundreds of KB, past binder's limit, and the app dies
        // (DeadSystemException) as soon as a word is selected.
        ComposeFoundationFlags.isSmartSelectionEnabled = false
        super.onCreate()
        // "Tự quét khi mở app": adds new book files from the scanned folder (does nothing when off).
        // A phone in the light mode does no scanning by itself (the reader can still scan by hand).
        if (!performance.current.backgroundScans) return
        appScope.launch { runCatching { scanner.autoScan() } }
        // Voice zips put in Download are installed too, after the app has settled (it loads each voice once).
        appScope.launch {
            delay(VOICE_SCAN_DELAY_MS)
            runCatching { voiceScanner.autoScan() }
        }
    }

    private companion object {
        const val VOICE_SCAN_DELAY_MS = 8_000L
    }
}
