package app.sachnoi

import android.app.Application
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class SachNoiApplication : Application() {
    @OptIn(ExperimentalFoundationApi::class)
    override fun onCreate() {
        // Smart selection hands the whole field's text to the system TextClassifier over binder; a
        // chapter in the edit field is hundreds of KB, past binder's limit, and the app dies
        // (DeadSystemException) as soon as a word is selected.
        ComposeFoundationFlags.isSmartSelectionEnabled = false
        super.onCreate()
    }
}
