package app.sachnoi

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.sachnoi.core.designsystem.SachNoiTheme
import app.sachnoi.feature.library.LibraryScreen
import app.sachnoi.feature.reader.ReaderScreen
import app.sachnoi.feature.settings.SettingsScreen
import app.sachnoi.feature.voices.VoiceLabScreen
import app.sachnoi.feature.voices.VoicesScreen
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.serialization.Serializable

@Serializable
object LibraryRoute

/** `bookId` lands in the reader's SavedStateHandle under the same name. */
@Serializable
data class ReaderRoute(
    val bookId: String,
)

@Serializable
object VoicesRoute

@Serializable
object SettingsRoute

@Serializable
object VoiceLabRoute

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SachNoiTheme { SachNoiNavHost() }
        }
    }
}

@Composable
private fun SachNoiNavHost() {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = LibraryRoute) {
        composable<LibraryRoute> {
            LibraryScreen(
                onOpenBook = { nav.navigate(ReaderRoute(it)) },
                onOpenVoices = { nav.navigate(VoicesRoute) },
                onOpenSettings = { nav.navigate(SettingsRoute) },
            )
        }
        composable<ReaderRoute> {
            ReaderScreen(onBack = { nav.popBackStack() })
        }
        composable<VoicesRoute> {
            SimpleScreen(title = "Giọng đọc", onBack = { nav.popBackStack() }) {
                VoicesScreen(onOpenLab = { nav.navigate(VoiceLabRoute) }, modifier = it)
            }
        }
        composable<VoiceLabRoute> {
            SimpleScreen(title = "Đo hiệu năng giọng", onBack = { nav.popBackStack() }) { VoiceLabScreen(it) }
        }
        composable<SettingsRoute> {
            SimpleScreen(title = "Cài đặt", onBack = { nav.popBackStack() }) { SettingsScreen(it) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SimpleScreen(
    title: String,
    onBack: () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ Quay lại") } },
            )
        },
    ) { padding -> Box(Modifier.padding(padding)) { content(Modifier) } }
}
