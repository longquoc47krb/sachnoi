package app.sachnoi.feature.voices

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.core.data.voices.DeviceProfile
import app.sachnoi.core.data.voices.VoiceCatalog
import app.sachnoi.core.data.voices.VoicePackage
import app.sachnoi.core.data.voices.VoiceRepository
import app.sachnoi.core.data.voices.VoiceStatus
import app.sachnoi.feature.player.Engines
import app.sachnoi.feature.player.VoicePreview
import app.sachnoi.tts.onnx.SherpaPiperEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

data class VoicesUiState(
    val voices: List<VoiceStatus> = emptyList(),
    val currentVoiceId: String = PlaybackSettingsRepository.DEFAULT_VOICE,
    val device: DeviceProfile? = null,
    /** Voice id being previewed. */
    val previewing: String? = null,
    val message: String? = null,
    val pendingDelete: VoicePackage? = null,
    /** Piper voices the user imported from a .zip (id to name). */
    val userVoices: List<Pair<String, String>> = emptyList(),
    val importing: Boolean = false,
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

        private val importer = VoiceImporter(context)

        init {
            refreshUserVoices()
        }

        private fun refreshUserVoices() {
            viewModelScope.launch(Dispatchers.IO) {
                val root = Engines.voicesDir(context)
                val catalog = VoiceCatalog.all.map { it.voiceId }.toSet()
                val voices =
                    runCatching { SherpaPiperEngine(root).availableVoices() }
                        .getOrDefault(emptyList())
                        .filter { it.id !in catalog }
                        .map { v ->
                            val dir = File(root, v.id.removePrefix(SherpaPiperEngine.VOICE_PREFIX))
                            v.id to (VoiceImporter.storedName(dir) ?: dir.name)
                        }
                local.update { it.copy(userVoices = voices) }
            }
        }

        /** Installs a voice from a .zip the user picked. */
        fun importVoice(uri: Uri) {
            viewModelScope.launch {
                local.update { it.copy(importing = true, message = null) }
                try {
                    val id = importer.import(uri)
                    refreshUserVoices()
                    local.update { it.copy(message = "Đã thêm giọng. Bấm \"Dùng\" để đọc sách bằng giọng này.") }
                    settings.prefs.first() // keep the current voice; the user chooses
                    android.util.Log.i("VoicesViewModel", "imported $id")
                } catch (e: VoiceImporter.ImportException) {
                    local.update { it.copy(message = e.message) }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    local.update { it.copy(message = "Không thêm được giọng: ${e.message}") }
                } finally {
                    local.update { it.copy(importing = false) }
                }
            }
        }

        fun deleteUserVoice(id: String) {
            viewModelScope.launch {
                withContext(Dispatchers.IO) {
                    File(
                        Engines.voicesDir(context),
                        id.removePrefix(SherpaPiperEngine.VOICE_PREFIX),
                    ).deleteRecursively()
                }
                if (settings.prefs.first().voiceId == id) settings.setVoice(PlaybackSettingsRepository.DEFAULT_VOICE)
                refreshUserVoices()
            }
        }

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
