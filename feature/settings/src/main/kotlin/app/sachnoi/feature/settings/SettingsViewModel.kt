package app.sachnoi.feature.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.core.model.PlaybackPrefs
import app.sachnoi.feature.player.PcmStreamPlayer
import app.sachnoi.tts.api.Voice
import app.sachnoi.tts.system.SystemTtsEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class SettingsUiState(
    val prefs: PlaybackPrefs = PlaybackPrefs(),
    val voices: List<Voice> = emptyList(),
    val loadingVoices: Boolean = true,
    val previewing: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val settings: PlaybackSettingsRepository,
    ) : ViewModel() {
        private val _state = MutableStateFlow(SettingsUiState())
        val state: StateFlow<SettingsUiState> = _state.asStateFlow()

        private val engine = SystemTtsEngine(context)
        private var preview: Job? = null

        init {
            viewModelScope.launch { settings.prefs.collect { p -> _state.update { it.copy(prefs = p) } } }
            viewModelScope.launch {
                val voices = runCatching { engine.availableVoices() }
                _state.update {
                    it.copy(
                        voices = voices.getOrDefault(emptyList()),
                        loadingVoices = false,
                        message =
                            when {
                                voices.isFailure -> "Không mở được Android TTS: ${voices.exceptionOrNull()?.message}"
                                voices.getOrNull().isNullOrEmpty() -> NO_VOICE_MESSAGE
                                else -> null
                            },
                    )
                }
            }
        }

        fun selectVoice(id: String) = viewModelScope.launch { settings.setVoice(id) }

        fun setSpeed(speed: Float) = viewModelScope.launch { settings.setSpeed(speed) }

        fun setPitch(pitch: Float) = viewModelScope.launch { settings.setPitch(pitch) }

        fun previewVoice() {
            preview?.cancel()
            val p = _state.value.prefs
            preview =
                viewModelScope.launch {
                    _state.update { it.copy(previewing = true) }
                    try {
                        engine.init(
                            Voice(
                                id = p.voiceId,
                                engineId = SystemTtsEngine.ID,
                                displayName = p.voiceId,
                                language = "vi-VN",
                            ),
                        )
                        val pcm = engine.synthesize(SAMPLE, p.speed, p.pitch)
                        withContext(Dispatchers.IO) {
                            val out = PcmStreamPlayer(pcm.sampleRate)
                            try {
                                out.write(pcm)
                                out.drain()
                            } finally {
                                out.release()
                            }
                        }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        _state.update { it.copy(message = "Không đọc thử được: ${e.message}") }
                    } finally {
                        _state.update { it.copy(previewing = false) }
                    }
                }
        }

        override fun onCleared() {
            preview?.cancel()
            engine.release()
        }

        private companion object {
            const val SAMPLE = "Xin chào. Đây là giọng đọc sách của bạn, đọc thử ngày 27/11/2026 lúc 20h30."
            const val NO_VOICE_MESSAGE =
                "Máy chưa có giọng tiếng Việt offline. Cài “Dịch vụ Google chuyển văn bản sang lời nói” rồi tải gói tiếng Việt trong Cài đặt › Hỗ trợ tiếp cận › Chuyển văn bản sang lời nói."
        }
    }
