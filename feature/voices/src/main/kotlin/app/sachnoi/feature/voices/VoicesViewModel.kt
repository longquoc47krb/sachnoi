package app.sachnoi.feature.voices

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.core.data.UiSettings
import app.sachnoi.core.data.voices.DeviceProfile
import app.sachnoi.core.data.voices.VoiceCatalog
import app.sachnoi.core.data.voices.VoiceCatalogSync
import app.sachnoi.core.data.voices.VoiceGender
import app.sachnoi.core.data.voices.VoiceLabel
import app.sachnoi.core.data.voices.VoiceLabels
import app.sachnoi.core.data.voices.VoicePackage
import app.sachnoi.core.data.voices.VoiceRegion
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
    /** Piper voices the user imported from a .zip (id to name as found on disk). */
    val userVoices: List<Pair<String, String>> = emptyList(),
    val importing: Boolean = false,
    /** User names and classes of voices (see [VoiceLabels]). */
    val labels: Map<String, VoiceLabel> = emptyMap(),
    val genderFilter: VoiceGender? = null,
    val regionFilter: VoiceRegion? = null,
) {
    /** A voice's name and class: what the user set, else guessed from [defaultName]. */
    fun labelOf(
        voiceId: String,
        defaultName: String,
    ): VoiceLabel {
        val set = labels[voiceId]
        val guessed = VoiceLabels.guess(voiceId, defaultName)
        return VoiceLabel(
            name = set?.name?.takeIf { it.isNotBlank() } ?: defaultName,
            gender = set?.gender ?: guessed.gender,
            region = set?.region ?: guessed.region,
        )
    }

    /** True when the voice passes the gender and region filters. */
    fun matches(label: VoiceLabel): Boolean =
        (genderFilter == null || label.gender == genderFilter) && (regionFilter == null || label.region == regionFilter)
}

@HiltViewModel
class VoicesViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val repository: VoiceRepository,
        private val settings: PlaybackSettingsRepository,
        private val voiceLabels: VoiceLabels,
        private val ui: UiSettings,
        private val folderScanner: VoiceFolderScanner,
        private val catalogSync: VoiceCatalogSync,
    ) : ViewModel() {
        private val local = MutableStateFlow(VoicesUiState(device = repository.device))
        private var preview: Job? = null

        private val importer = VoiceImporter(context)

        val folderScan: StateFlow<VoiceScanState> = folderScanner.state
        val folderAuto: StateFlow<Boolean> = folderScanner.auto

        init {
            refreshCatalog()
            refreshUserVoices()
            // Voices added by the scan of Download show up in the list as soon as they are installed.
            viewModelScope.launch { folderScanner.changed.collect { refreshUserVoices() } }
        }

        /** Reads the online list of voice packs; offline, the list read last time stays. */
        private fun refreshCatalog() {
            viewModelScope.launch {
                try {
                    catalogSync.refresh()
                    // Voices that were imported by hand and are packs of the catalog now belong to the catalog.
                    refreshUserVoices()
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    android.util.Log.w("VoicesViewModel", "voice catalog not read", e)
                }
            }
        }

        fun refreshFolderAccess() = folderScanner.refreshAccess()

        fun setFolderAuto(on: Boolean) = folderScanner.setAuto(on)

        /** "Quét ngay": finds the voice zips in Download and installs those not installed yet. */
        fun scanFolder() {
            viewModelScope.launch { folderScanner.scanAndInstall() }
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
                            val dir = File(root, SherpaPiperEngine.dirOf(v.id))
                            val model = VoiceImporter.storedName(dir) ?: dir.name
                            // A multi-speaker model lists each speaker: "csa-voice · Ngọc Lan (nữ Bắc)".
                            val multi = SherpaPiperEngine.SPEAKER_SEPARATOR in v.id
                            v.id to (if (multi) "$model · ${v.displayName}" else model)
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
                    // The whole model goes, with every speaker it has.
                    File(Engines.voicesDir(context), SherpaPiperEngine.dirOf(id)).deleteRecursively()
                }
                voiceLabels.remove(SherpaPiperEngine.VOICE_PREFIX + SherpaPiperEngine.dirOf(id))
                val current = settings.prefs.first().voiceId
                if (current.startsWith(SherpaPiperEngine.VOICE_PREFIX) &&
                    SherpaPiperEngine.dirOf(current) == SherpaPiperEngine.dirOf(id)
                ) {
                    settings.setVoice(PlaybackSettingsRepository.DEFAULT_VOICE)
                }
                refreshUserVoices()
            }
        }

        val state: StateFlow<VoicesUiState> =
            combine(
                local,
                repository.observe(),
                settings.prefs.map {
                    it.voiceId
                },
                voiceLabels.labels,
            ) { s, voices, current, labels ->
                s.copy(voices = voices, currentVoiceId = current, labels = labels)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), local.value)

        fun download(voice: VoicePackage) = repository.download(voice)

        /** Renames / reclassifies a voice. */
        fun saveLabel(
            voiceId: String,
            label: VoiceLabel,
        ) = voiceLabels.set(voiceId, label)

        fun setGenderFilter(gender: VoiceGender?) = local.update { it.copy(genderFilter = gender) }

        fun setRegionFilter(region: VoiceRegion?) = local.update { it.copy(regionFilter = region) }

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
                        VoicePreview.play(context, voiceId, text = VoicePreview.greeting(ui.name.value))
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
