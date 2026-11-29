package app.sachnoi.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.sachnoi.core.data.ai.AiSettings
import app.sachnoi.core.data.ai.OpenRouterClient
import app.sachnoi.core.designsystem.SoftCard
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AiSettingsUiState(
    val settings: AiSettings = AiSettings(),
    val freeModels: List<String> = emptyList(),
    val testing: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class AiSettingsViewModel
    @Inject
    constructor(
        private val ai: OpenRouterClient,
    ) : ViewModel() {
        private val local = MutableStateFlow(AiSettingsUiState())

        val state: StateFlow<AiSettingsUiState> =
            combine(local, ai.settings, ai.freeModels) { l, s, free -> l.copy(settings = s, freeModels = free) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), local.value)

        init {
            viewModelScope.launch { ai.refreshFreeModels() }
        }

        fun save(
            key: String,
            model: String,
        ) {
            val ok = ai.save(key, model)
            local.update { it.copy(message = if (ok) "Đã lưu." else "Chỉ dùng được model miễn phí (đuôi “:free”).") }
        }

        fun setAuto(enabled: Boolean) = ai.setAutoTransliterate(enabled)

        fun clearKey() {
            ai.clearKey()
            local.update { it.copy(message = "Đã xoá khoá API.") }
        }

        /** Sends a tiny request to check the key and the model. */
        fun test() {
            if (local.value.testing) return
            viewModelScope.launch {
                local.update { it.copy(testing = true, message = null) }
                val result =
                    runCatching {
                        var used: String? = null
                        ai.completeJson("Chỉ trả về JSON {\"ok\": true}.", "Kiểm tra kết nối.") { used = it }
                        used
                    }
                local.update {
                    it.copy(
                        testing = false,
                        message =
                            result.fold(
                                { used ->
                                    "Kết nối được" + (
                                        used?.let { m ->
                                            " (model bận, đã dùng $m)"
                                        } ?: ""
                                    ) + "."
                                },
                                { e -> "Lỗi: ${e.message}" },
                            ),
                    )
                }
            }
        }
    }

/** Trợ lý AI (OpenRouter): key, free model, automatic transliteration. Used by the spelling check and book dictionaries. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiSettingsScreen(
    modifier: Modifier = Modifier,
    viewModel: AiSettingsViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    var key by rememberSaveable { mutableStateOf("") }
    var model by rememberSaveable(s.settings.model) { mutableStateOf(s.settings.model) }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            "Các chức năng AI (soát chính tả, phiên âm từ điển của sách) gửi chữ tới model AI qua OpenRouter. " +
                "App chỉ dùng model miễn phí (đuôi “:free”). Không có khoá thì app vẫn đọc sách bình thường.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SoftCard(padding = 16.dp) {
            Text("Khoá API", style = MaterialTheme.typography.titleMedium)
            Text(
                if (s.settings.configured) {
                    "Đã lưu khoá ••••${s.settings.apiKey.takeLast(KEY_TAIL)}"
                } else {
                    "Tạo khoá tại openrouter.ai/keys (đăng ký miễn phí), rồi dán vào đây. Khoá chỉ lưu trên máy này."
                },
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedTextField(
                value = key,
                onValueChange = { key = it.trim() },
                label = {
                    Text(
                        if (s.settings.configured) "Khoá mới (để trống: giữ khoá cũ)" else "Khoá API OpenRouter",
                    )
                },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            if (s.settings.configured) TextButton(onClick = viewModel::clearKey) { Text("Xoá khoá") }
        }
        SoftCard(padding = 16.dp) {
            Text("Model miễn phí", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                s.freeModels.forEach { m ->
                    FilterChip(
                        selected = m == model,
                        onClick = { model = m },
                        label = {
                            Text(
                                m.removeSuffix(OpenRouterClient.FREE_SUFFIX),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                    )
                }
            }
            OutlinedTextField(
                value = model,
                onValueChange = { model = it.trim() },
                label = { Text("Hoặc nhập tên model “…:free”") },
                singleLine = true,
                isError = !OpenRouterClient.isFree(model),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Model bận thì app tự thử lại rồi chuyển sang model miễn phí khác.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    viewModel.save(key, model)
                    key = ""
                },
                enabled = (key.isNotBlank() || s.settings.configured) && OpenRouterClient.isFree(model),
            ) { Text("Lưu") }
            OutlinedButton(
                onClick = viewModel::test,
                enabled = s.settings.configured && !s.testing,
            ) { Text("Kiểm tra kết nối") }
        }
        if (s.testing) LinearProgressIndicator(Modifier.fillMaxWidth())
        s.message?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        SoftCard(padding = 16.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Tự phiên âm sách mới", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Lần đầu mở một cuốn sách, từ nước ngoài và chữ viết tắt được AI phiên âm vào từ điển của sách.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = s.settings.autoTransliterate, onCheckedChange = viewModel::setAuto)
            }
        }
    }
}

private const val KEY_TAIL = 4
