package app.sachnoi

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.sachnoi.core.designsystem.SachNoiTheme
import app.sachnoi.feature.library.LibraryScreen
import app.sachnoi.feature.player.PlayerScreen
import app.sachnoi.feature.reader.ReaderScreen
import app.sachnoi.feature.settings.SettingsScreen
import app.sachnoi.feature.voices.VoicesScreen
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SachNoiTheme { SachNoiRoot() }
        }
    }
}

private enum class Destination(
    val label: String,
) {
    Library("Thư viện"),
    Reader("Đọc"),
    Player("Nghe"),
    Voices("Giọng"),
    Settings("Cài đặt"),
}

// Temporary tab shell until navigation is designed in Phase 1.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SachNoiRoot() {
    var selected by rememberSaveable { mutableStateOf(Destination.Library) }
    Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
        Column(Modifier.padding(padding)) {
            PrimaryScrollableTabRow(selectedTabIndex = selected.ordinal) {
                Destination.entries.forEach { dest ->
                    Tab(
                        selected = dest == selected,
                        onClick = { selected = dest },
                        text = { Text(dest.label) },
                    )
                }
            }
            when (selected) {
                Destination.Library -> LibraryScreen()
                Destination.Reader -> ReaderScreen()
                Destination.Player -> PlayerScreen()
                Destination.Voices -> VoicesScreen()
                Destination.Settings -> SettingsScreen()
            }
        }
    }
}
