package app.sachnoi.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.sachnoi.core.model.PlaybackPrefs
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.playbackStore: DataStore<Preferences> by preferencesDataStore(name = "playback")

@Singleton
class PlaybackSettingsRepository
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        val prefs: Flow<PlaybackPrefs> =
            context.playbackStore.data
                .map { p ->
                    PlaybackPrefs(
                        voiceId = p[VOICE] ?: PlaybackPrefs().voiceId,
                        speed = (p[SPEED] ?: 1f).coerceIn(MIN_SPEED, MAX_SPEED),
                        pitch = (p[PITCH] ?: 1f).coerceIn(MIN_PITCH, MAX_PITCH),
                        autoLanguage = p[AUTO_LANGUAGE] ?: PlaybackPrefs().autoLanguage,
                        englishVoiceId = p[ENGLISH_VOICE] ?: PlaybackPrefs().englishVoiceId,
                        vietnamizeEnglish = p[VIETNAMIZE_ENGLISH] ?: PlaybackPrefs().vietnamizeEnglish,
                        expressiveness = (p[EXPRESSIVENESS] ?: PlaybackPrefs().expressiveness).coerceIn(0, 3),
                    )
                }.distinctUntilChanged()

        suspend fun setVoice(voiceId: String) {
            context.playbackStore.edit { it[VOICE] = voiceId }
        }

        suspend fun setSpeed(speed: Float) {
            context.playbackStore.edit { it[SPEED] = speed.coerceIn(MIN_SPEED, MAX_SPEED) }
        }

        suspend fun setAutoLanguage(enabled: Boolean) {
            context.playbackStore.edit { it[AUTO_LANGUAGE] = enabled }
        }

        suspend fun setVietnamizeEnglish(enabled: Boolean) {
            context.playbackStore.edit { it[VIETNAMIZE_ENGLISH] = enabled }
        }

        suspend fun setExpressiveness(level: Int) {
            context.playbackStore.edit { it[EXPRESSIVENESS] = level.coerceIn(0, 3) }
        }

        suspend fun setEnglishVoice(voiceId: String) {
            context.playbackStore.edit { it[ENGLISH_VOICE] = voiceId }
        }

        suspend fun setPitch(pitch: Float) {
            context.playbackStore.edit { it[PITCH] = pitch.coerceIn(MIN_PITCH, MAX_PITCH) }
        }

        companion object {
            /** Android TTS with the engine's best offline Vietnamese voice. */
            const val DEFAULT_VOICE = "default"
            const val MIN_SPEED = 0.5f
            const val MAX_SPEED = 3f
            const val MIN_PITCH = 0.5f
            const val MAX_PITCH = 2f
            private val VOICE = stringPreferencesKey("voice")
            private val SPEED = floatPreferencesKey("speed")
            private val PITCH = floatPreferencesKey("pitch")
            private val AUTO_LANGUAGE = booleanPreferencesKey("auto_language")
            private val ENGLISH_VOICE = stringPreferencesKey("english_voice")
            private val EXPRESSIVENESS = intPreferencesKey("expressiveness")
            private val VIETNAMIZE_ENGLISH = booleanPreferencesKey("vietnamize_english")
        }
    }
