package app.sachnoi.feature.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sachnoi.audio.cache.AudioCache
import app.sachnoi.core.data.PerformanceSettings
import app.sachnoi.core.data.PlaybackSettingsRepository
import app.sachnoi.core.data.Pronunciation
import app.sachnoi.core.data.PronunciationRepository
import app.sachnoi.core.data.UiSettings
import app.sachnoi.core.data.voices.VoiceLabels
import app.sachnoi.core.model.DeviceSpecs
import app.sachnoi.core.model.PauseType
import app.sachnoi.core.model.PerformanceMode
import app.sachnoi.core.model.PerformanceProfile
import app.sachnoi.core.model.PlaybackPrefs
import app.sachnoi.core.model.PronunciationCategory
import app.sachnoi.core.model.ReadingRhythm
import app.sachnoi.core.model.VoiceProfile
import app.sachnoi.feature.player.Engines
import app.sachnoi.feature.player.VoicePreview
import app.sachnoi.tts.api.Voice
import app.sachnoi.tts.onnx.SherpaPiperEngine
import app.sachnoi.tts.system.SystemTtsEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val prefs: PlaybackPrefs = PlaybackPrefs(),
    val performanceMode: PerformanceMode = PerformanceMode.AUTO,
    /** What the mode means on this phone (for AUTO: the level it picked). */
    val performance: PerformanceProfile? = null,
    val specs: DeviceSpecs? = null,
    val voices: List<Voice> = emptyList(),
    val loadingVoices: Boolean = true,
    val previewing: Boolean = false,
    val message: String? = null,
    val pronunciations: List<Pronunciation> = emptyList(),
    val cache: AudioCache.Usage? = null,
    val cacheSupported: Boolean = true,
    /** Offline English voices of Android TTS, for English passages. */
    val englishVoices: List<Voice> = emptyList(),
    /** Saved voice setups. */
    val profiles: List<VoiceProfile> = emptyList(),
)

@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val settings: PlaybackSettingsRepository,
        private val pronunciations: PronunciationRepository,
        private val audioCache: AudioCache,
        private val voiceLabels: VoiceLabels,
        private val ui: UiSettings,
        private val performanceSettings: PerformanceSettings,
    ) : ViewModel() {
        private val _state = MutableStateFlow(SettingsUiState())
        val state: StateFlow<SettingsUiState> = _state.asStateFlow()

        private val systemEngine = SystemTtsEngine(context)
        private val piperEngine = SherpaPiperEngine(Engines.voicesDir(context))
        private var preview: Job? = null

        init {
            viewModelScope.launch {
                performanceSettings.profile.collect { p ->
                    _state.update {
                        it.copy(
                            performanceMode = performanceSettings.mode.value,
                            performance = p,
                            specs = performanceSettings.specs,
                        )
                    }
                }
            }
            viewModelScope.launch { settings.prefs.collect { p -> _state.update { it.copy(prefs = p) } } }
            viewModelScope.launch { settings.profiles.collect { list -> _state.update { it.copy(profiles = list) } } }
            _state.update { it.copy(cacheSupported = audioCache.enabled) }
            viewModelScope.launch {
                audioCache.refresh()
                audioCache.usage.collect { u -> _state.update { it.copy(cache = u) } }
            }
            viewModelScope.launch {
                pronunciations.entries.collect { list ->
                    _state.update { it.copy(pronunciations = list) }
                }
            }
            viewModelScope.launch {
                // Neural (Piper) voices first: they sound more natural; Android TTS is the fallback.
                val piper = runCatching { piperEngine.availableVoices() }.getOrDefault(emptyList())
                val named =
                    piper.map { v ->
                        v.copy(
                            displayName =
                                voiceLabels.labelOf(v.id, v.displayName).name ?: v.displayName,
                        )
                    }
                val voices = runCatching { named + systemEngine.availableVoices() }
                val english = runCatching { systemEngine.englishVoices() }.getOrDefault(emptyList())
                _state.update {
                    it.copy(
                        voices = voices.getOrDefault(emptyList()),
                        englishVoices = english,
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

        fun previewVoice() = speak(VoicePreview.greeting(ui.name.value))

        fun setVolume(volume: Float) = viewModelScope.launch { settings.setVolume(volume) }

        fun applyRhythm(rhythm: ReadingRhythm) = viewModelScope.launch { settings.applyRhythm(rhythm) }

        fun setPause(
            type: PauseType,
            ms: Int,
        ) = viewModelScope.launch { settings.setPause(type, ms) }

        fun setNormalizeText(enabled: Boolean) = viewModelScope.launch { settings.setNormalizeText(enabled) }

        fun resetVoiceSettings() = viewModelScope.launch { settings.resetVoiceSettings() }

        fun setInnerPauses(enabled: Boolean) = viewModelScope.launch { settings.setInnerPauses(enabled) }

        fun resetPauses() = viewModelScope.launch { settings.resetPauses() }

        fun setSkipRepeatedHeadings(enabled: Boolean) =
            viewModelScope.launch { settings.setSkipRepeatedHeadings(enabled) }

        /** Reads a passage with every kind of pause, with the current pause settings. */
        fun previewPauses() = speak(VoicePreview.PAUSE_SAMPLE)

        fun saveProfile(name: String) =
            viewModelScope.launch { if (name.isNotBlank()) settings.saveProfile(name, _state.value.prefs) }

        fun applyProfile(profile: VoiceProfile) = viewModelScope.launch { settings.applyProfile(profile) }

        fun deleteProfile(name: String) = viewModelScope.launch { settings.deleteProfile(name) }

        /** Name of a saved voice, for the profile list ("" when it is no longer installed). */
        fun voiceName(voiceId: String): String =
            when (voiceId) {
                SystemTtsEngine.DEFAULT_VOICE_ID -> "Android TTS · tự chọn giọng"
                else ->
                    _state.value.voices
                        .firstOrNull { it.id == voiceId }
                        ?.displayName
                        .orEmpty()
            }

        fun setAutoLanguage(enabled: Boolean) = viewModelScope.launch { settings.setAutoLanguage(enabled) }

        fun selectEnglishVoice(id: String) = viewModelScope.launch { settings.setEnglishVoice(id) }

        /** Sets the performance mode; the audio cache takes the size of its level. */
        fun setPerformanceMode(mode: PerformanceMode) {
            performanceSettings.setMode(mode)
            performanceSettings.consumeLevelChange()?.let { audioCache.limitBytes = it.audioCacheBytes }
            _state.update { it.copy(performanceMode = mode) }
        }

        /** Piper voice and English: Việt hoá, English sounds, or Android's English voice. */
        fun setEnglishReading(
            vietnamize: Boolean,
            phonemes: Boolean,
        ) = viewModelScope.launch { settings.setEnglishReading(vietnamize, phonemes) }

        fun setVietnamizeEnglish(enabled: Boolean) = viewModelScope.launch { settings.setVietnamizeEnglish(enabled) }

        /** A Vietnamese sentence with English terms, read the way the book would be. */
        fun previewMixed() = speak(VoicePreview.MIXED_SAMPLE)

        fun setExpressiveness(level: Int) = viewModelScope.launch { settings.setExpressiveness(level) }

        /** Reads a short scene with dialogue and emotions at the chosen expressiveness. */
        fun previewExpressive() = speak(VoicePreview.EXPRESSIVE_SAMPLE)

        fun previewEnglish() = speak(VoicePreview.ENGLISH_SAMPLE, voiceId = _state.value.prefs.englishVoiceId)

        /** Reads [text] with the current voice (or [voiceId]), speed, pitch and pronunciation dictionary. */
        fun speak(
            text: String,
            voiceId: String? = null,
        ) {
            preview?.cancel()
            val p = _state.value.prefs.let { if (voiceId != null) it.copy(voiceId = voiceId) else it }
            preview =
                viewModelScope.launch {
                    _state.update { it.copy(previewing = true) }
                    try {
                        VoicePreview.play(
                            context,
                            p.voiceId,
                            p.speed,
                            p.pitch,
                            text,
                            pronunciations.dictionary.first(),
                            expressiveness = p.expressiveness,
                            vietnamizeEnglish = p.vietnamizeEnglish,
                            englishPhonemes = p.englishPhonemes,
                            volume = p.volume,
                            pauses = p.pauses,
                            normalize = p.normalizeText,
                        )
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        _state.update { it.copy(message = "Không đọc thử được: ${e.message}") }
                    } finally {
                        _state.update { it.copy(previewing = false) }
                    }
                }
        }

        fun addPronunciation(
            term: String,
            spoken: String,
            category: PronunciationCategory = PronunciationCategory.OTHER,
        ) = viewModelScope.launch {
            if (term.isNotBlank() && spoken.isNotBlank()) pronunciations.put(term, spoken, category)
        }

        fun setCacheLimit(bytes: Long) {
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { audioCache.limitBytes = bytes }
        }

        fun clearCache() = viewModelScope.launch { audioCache.clear() }

        fun deletePronunciation(id: Long) = viewModelScope.launch { pronunciations.delete(id) }

        override fun onCleared() {
            preview?.cancel()
            systemEngine.release()
            piperEngine.release()
        }

        private companion object {
            const val NO_VOICE_MESSAGE =
                "Máy chưa có giọng tiếng Việt offline. Cài “Dịch vụ Google chuyển văn bản sang lời nói” rồi tải gói tiếng Việt trong Cài đặt › Hỗ trợ tiếp cận › Chuyển văn bản sang lời nói."
        }
    }
