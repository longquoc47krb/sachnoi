package app.sachnoi

import android.app.Application
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import app.sachnoi.core.common.ApplicationScope
import app.sachnoi.core.data.LibraryScanner
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class SachNoiApplication : Application() {
    @Inject lateinit var scanner: LibraryScanner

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
        appScope.launch { runCatching { scanner.autoScan() } }
    }
}
