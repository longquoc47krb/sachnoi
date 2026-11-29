package app.sachnoi.feature.voices

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.core.data.voices.DeviceProfile
import app.sachnoi.core.data.voices.VoicePackage
import app.sachnoi.core.data.voices.VoiceRepository
import app.sachnoi.core.data.voices.VoiceStatus
import app.sachnoi.feature.player.VoicePreview
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class VoicesUiState(
    val voices: List<VoiceStatus> = emptyList(),
    val currentVoiceId: String = PlaybackSettingsRepository.DEFAULT_VOICE,
    val device: DeviceProfile? = null,
    /** Voice id being previewed. */
    val previewing: String? = null,
    val message: String? = null,
    val pendingDelete: VoicePackage? = null,
)

@HiltViewModel
class VoicesViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val repository: VoiceRepository,
        private val settings: PlaybackSettingsRepository,
    ) : ViewModel() {
        private val local = MutableStateFlow(VoicesUiState(device = repository.device))
        private var preview: Job? = null

        val state: StateFlow<VoicesUiState> =
            combine(local, repository.observe(), settings.prefs.map { it.voiceId }) { s, voices, current ->
                s.copy(voices = voices, currentVoiceId = current)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), local.value)

        fun download(voice: VoicePackage) = repository.download(voice)

        fun cancel(voice: VoicePackage) = repository.cancel(voice)

        fun askDelete(voice: VoicePackage) = local.update { it.copy(pendingDelete = voice) }

        fun dismissDelete() = local.update { it.copy(pendingDelete = null) }

        fun confirmDelete() {
            val voice = local.value.pendingDelete ?: return
            local.update { it.copy(pendingDelete = null) }
            viewModelScope.launch { repository.delete(voice) }
        }

        fun use(voiceId: String) = viewModelScope.launch { settings.setVoice(voiceId) }

        fun preview(voiceId: String) {
            preview?.cancel()
            preview =
                viewModelScope.launch {
                    local.update { it.copy(previewing = voiceId, message = null) }
                    try {
                        VoicePreview.play(context, voiceId)
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        local.update { it.copy(message = "Không đọc thử được: ${e.message}") }
                    } finally {
                        local.update { it.copy(previewing = null) }
                    }
                }
        }

        fun messageShown() = local.update { it.copy(message = null) }
    }
