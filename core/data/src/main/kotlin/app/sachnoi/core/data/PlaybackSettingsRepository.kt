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
import app.sachnoi.core.model.BilingualMode
import app.sachnoi.core.model.PauseSettings
import app.sachnoi.core.model.PauseType
import app.sachnoi.core.model.PlaybackPrefs
import app.sachnoi.core.model.ReadingRhythm
import app.sachnoi.core.model.VoiceProfile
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
                        englishPhonemes = p[ENGLISH_PHONEMES] ?: false,
                        expressiveness = (p[EXPRESSIVENESS] ?: PlaybackPrefs().expressiveness).coerceIn(0, 3),
                        volume = (p[VOLUME] ?: 1f).coerceIn(MIN_VOLUME, MAX_VOLUME),
                        pauses =
                            PauseSettings(
                                ms = PauseType.entries.mapNotNull { t -> p[pauseKey(t)]?.let { t to it } }.toMap(),
                                innerPauses = p[INNER_PAUSES] ?: false,
                            ),
                        skipRepeatedHeadings = p[SKIP_REPEATED_HEADINGS] ?: true,
                        normalizeText = p[NORMALIZE_TEXT] ?: true,
                        bookSpeeds =
                            p
                                .asMap()
                                .filterKeys { it.name.startsWith(BOOK_SPEED_PREFIX) }
                                .mapNotNull { (k, v) ->
                                    (v as? Float)?.let {
                                        k.name.removePrefix(BOOK_SPEED_PREFIX) to
                                            it
                                    }
                                }.toMap(),
                        bilingual =
                            p
                                .asMap()
                                .filterKeys { it.name.startsWith(BILINGUAL_PREFIX) }
                                .mapNotNull { (k, v) ->
                                    BilingualMode.of(v as? String)?.let { k.name.removePrefix(BILINGUAL_PREFIX) to it }
                                }.toMap(),
                    )
                }.distinctUntilChanged()

        /** Saved voice setups, in the order they were saved. */
        val profiles: Flow<List<VoiceProfile>> =
            context.playbackStore.data
                .map { p -> VoiceProfiles.decode(p[PROFILES]) }
                .distinctUntilChanged()

        suspend fun setVolume(volume: Float) {
            context.playbackStore.edit { it[VOLUME] = volume.coerceIn(MIN_VOLUME, MAX_VOLUME) }
        }

        suspend fun setPause(
            type: PauseType,
            ms: Int,
        ) {
            context.playbackStore.edit { it[pauseKey(type)] = ms.coerceIn(0, type.maxMs) }
        }

        suspend fun setInnerPauses(enabled: Boolean) {
            context.playbackStore.edit { it[INNER_PAUSES] = enabled }
        }

        suspend fun resetPauses() {
            context.playbackStore.edit { p -> PauseType.entries.forEach { p.remove(pauseKey(it)) } }
        }

        suspend fun setNormalizeText(enabled: Boolean) {
            context.playbackStore.edit { it[NORMALIZE_TEXT] = enabled }
        }

        /** Back to the default voice settings (the voice itself stays). */
        suspend fun resetVoiceSettings() {
            context.playbackStore.edit { p ->
                p[SPEED] = 1f
                p[PITCH] = 1f
                p[VOLUME] = 1f
                p[EXPRESSIVENESS] = PlaybackPrefs().expressiveness
                p[NORMALIZE_TEXT] = true
                p[INNER_PAUSES] = false
                PauseType.entries.forEach { p.remove(pauseKey(it)) }
            }
        }

        suspend fun setSkipRepeatedHeadings(enabled: Boolean) {
            context.playbackStore.edit { it[SKIP_REPEATED_HEADINGS] = enabled }
        }

        /** Applies a rhythm preset: speed, pitch, loudness, every pause and expressiveness. */
        suspend fun applyRhythm(rhythm: ReadingRhythm) {
            context.playbackStore.edit { p ->
                p[SPEED] = rhythm.speed
                p[PITCH] = rhythm.pitch
                p[VOLUME] = rhythm.volume
                p[EXPRESSIVENESS] = rhythm.expressiveness
                PauseType.entries.forEach { t ->
                    p[pauseKey(t)] =
                        (t.defaultMs * rhythm.pauseScale).toInt().coerceIn(0, t.maxMs)
                }
            }
        }

        /** Gives [bookId] its own speed ([speed]), or back to the default speed (null). */
        suspend fun setBookSpeed(
            bookId: String,
            speed: Float?,
        ) {
            val key = floatPreferencesKey(BOOK_SPEED_PREFIX + bookId)
            context.playbackStore.edit {
                if (speed ==
                    null
                ) {
                    it.remove(key)
                } else {
                    it[key] = speed.coerceIn(MIN_SPEED, MAX_SPEED)
                }
            }
        }

        /** Changes the speed [bookId] is read at: its own speed if it has one, else the default speed. */
        suspend fun setSpeedFor(
            bookId: String?,
            speed: Float,
        ) {
            val key = bookId?.let { floatPreferencesKey(BOOK_SPEED_PREFIX + it) }
            context.playbackStore.edit { p ->
                if (key != null &&
                    p[key] != null
                ) {
                    p[key] = speed.coerceIn(MIN_SPEED, MAX_SPEED)
                } else {
                    p[SPEED] =
                        speed.coerceIn(MIN_SPEED, MAX_SPEED)
                }
            }
        }

        /** How [bookId] is read when it is bilingual. */
        suspend fun setBilingual(
            bookId: String,
            mode: BilingualMode,
        ) {
            context.playbackStore.edit { it[stringPreferencesKey(BILINGUAL_PREFIX + bookId)] = mode.name }
        }

        /** Saves the current setup as [name] (replacing a profile of the same name). */
        suspend fun saveProfile(
            name: String,
            prefs: PlaybackPrefs,
        ) {
            val profile =
                VoiceProfile(
                    name = name.trim(),
                    voiceId = prefs.voiceId,
                    speed = prefs.speed,
                    pitch = prefs.pitch,
                    volume = prefs.volume,
                    expressiveness = prefs.expressiveness,
                    autoLanguage = prefs.autoLanguage,
                    englishVoiceId = prefs.englishVoiceId,
                    vietnamizeEnglish = prefs.vietnamizeEnglish,
                    englishPhonemes = prefs.englishPhonemes,
                    pauses = prefs.pauses,
                )
            context.playbackStore.edit { p ->
                val list = VoiceProfiles.decode(p[PROFILES]).filter { it.name != profile.name } + profile
                p[PROFILES] = VoiceProfiles.encode(list)
            }
        }

        suspend fun deleteProfile(name: String) {
            context.playbackStore.edit { p ->
                p[PROFILES] = VoiceProfiles.encode(VoiceProfiles.decode(p[PROFILES]).filter { it.name != name })
            }
        }

        /** Makes [profile] the current setup. */
        suspend fun applyProfile(profile: VoiceProfile) {
            context.playbackStore.edit { p ->
                p[VOICE] = profile.voiceId
                p[SPEED] = profile.speed.coerceIn(MIN_SPEED, MAX_SPEED)
                p[PITCH] = profile.pitch.coerceIn(MIN_PITCH, MAX_PITCH)
                p[VOLUME] = profile.volume.coerceIn(MIN_VOLUME, MAX_VOLUME)
                p[EXPRESSIVENESS] = profile.expressiveness.coerceIn(0, 3)
                p[AUTO_LANGUAGE] = profile.autoLanguage
                p[ENGLISH_VOICE] = profile.englishVoiceId
                p[VIETNAMIZE_ENGLISH] = profile.vietnamizeEnglish
                p[ENGLISH_PHONEMES] = profile.englishPhonemes
                p[INNER_PAUSES] = profile.pauses.innerPauses
                PauseType.entries.forEach { t -> p[pauseKey(t)] = profile.pauses[t] }
            }
        }

        suspend fun setVoice(voiceId: String) {
            context.playbackStore.edit { it[VOICE] = voiceId }
        }

        suspend fun setSpeed(speed: Float) {
            context.playbackStore.edit { it[SPEED] = speed.coerceIn(MIN_SPEED, MAX_SPEED) }
        }

        suspend fun setAutoLanguage(enabled: Boolean) {
            context.playbackStore.edit { it[AUTO_LANGUAGE] = enabled }
        }

        /**

         * How a Piper voice reads English: respelled as Vietnamese ([vietnamize], not [phonemes]), with

         * English sounds ([vietnamize] and [phonemes]), or by Android's English voice (not [vietnamize]).

         */

        suspend fun setEnglishReading(
            vietnamize: Boolean,
            phonemes: Boolean,
        ) {
            context.playbackStore.edit {
                it[VIETNAMIZE_ENGLISH] = vietnamize

                it[ENGLISH_PHONEMES] = phonemes
            }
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
            const val MIN_VOLUME = 0.5f
            const val MAX_VOLUME = 1.5f
            private const val BOOK_SPEED_PREFIX = "book_speed:"
            private const val BILINGUAL_PREFIX = "book_bilingual:"
            private val VOLUME = floatPreferencesKey("volume")
            private val INNER_PAUSES = booleanPreferencesKey("inner_pauses")
            private val SKIP_REPEATED_HEADINGS = booleanPreferencesKey("skip_repeated_headings")
            private val NORMALIZE_TEXT = booleanPreferencesKey("normalize_text")
            private val PROFILES = stringPreferencesKey("voice_profiles")

            private fun pauseKey(type: PauseType) = intPreferencesKey("pause_" + type.name.lowercase())

            private val VOICE = stringPreferencesKey("voice")
            private val SPEED = floatPreferencesKey("speed")
            private val PITCH = floatPreferencesKey("pitch")
            private val AUTO_LANGUAGE = booleanPreferencesKey("auto_language")
            private val ENGLISH_VOICE = stringPreferencesKey("english_voice")
            private val EXPRESSIVENESS = intPreferencesKey("expressiveness")
            private val VIETNAMIZE_ENGLISH = booleanPreferencesKey("vietnamize_english")
            private val ENGLISH_PHONEMES = booleanPreferencesKey("english_phonemes")
        }
    }
