package app.sachnoi.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sachnoi.core.data.wifi.WifiTransfer
import app.sachnoi.core.data.wifi.WifiTransferState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class WifiTransferViewModel
    @Inject
    constructor(
        private val transfer: WifiTransfer,
    ) : ViewModel() {
        val state: StateFlow<WifiTransferState> = transfer.state

        fun start() = transfer.start()

        fun stop() = transfer.stop()

        /** Leaving the screen turns the server off: it never runs without the reader seeing it. */
        override fun onCleared() = transfer.stop()
    }

/**
 * Chuyển sách qua Wi‑Fi: the phone shows an address; the computer opens it in a browser (same Wi‑Fi)
 * and drops the book files on the page.
 */
@Composable
fun WifiTransferSection(
    onOpenBook: (String) -> Unit,
    viewModel: WifiTransferViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    // The phone must stay awake while files arrive.
    val view = LocalView.current
    DisposableEffect(s.running) {
        view.keepScreenOn = s.running
        onDispose { view.keepScreenOn = false }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Chuyển sách qua Wi‑Fi", style = MaterialTheme.typography.titleMedium)
        if (!s.running) {
            Text(
                "Không cần cáp hay thư mục Download: bật lên, mở địa chỉ trên máy tính (cùng Wi‑Fi) rồi kéo thả sách vào trang.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = viewModel::start) { Text("Bật chuyển sách") }
        } else {
            Text("Trên máy tính, mở trình duyệt và vào địa chỉ:", style = MaterialTheme.typography.bodyMedium)
            SelectionContainer {
                Text(
                    s.address.orEmpty(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                "Mã trong địa chỉ chỉ dùng cho lần bật này. Giữ màn hình này mở trong lúc chuyển; thoát màn hình sẽ tự tắt.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = viewModel::stop) { Text("Tắt chuyển sách") }
        }
        s.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        s.results.forEach { ResultRow(it, onOpenBook) }
    }
}
