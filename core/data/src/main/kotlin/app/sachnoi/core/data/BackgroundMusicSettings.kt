package app.sachnoi.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Music played under the reading voice: a YouTube link, looped, while a book is being read. */
data class BackgroundMusicPrefs(
    val enabled: Boolean = false,
    /** The link as pasted. */
    val link: String = "",
    /** The video's title, once the link has been opened. */
    val title: String = "",
    /** 0..1 of the music's own loudness; low, so the voice stays clear. */
    val volume: Float = BackgroundMusicSettings.DEFAULT_VOLUME,
) {
    val active: Boolean get() = enabled && link.isNotBlank()
}

private val Context.musicStore: DataStore<Preferences> by preferencesDataStore(name = "background_music")

/** Its own store: changing the music must not restart the sentence being read (see PlaybackPrefs). */
@Singleton
class BackgroundMusicSettings
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        val prefs: Flow<BackgroundMusicPrefs> =
            context.musicStore.data
                .map { p ->
                    BackgroundMusicPrefs(
                        enabled = p[ENABLED] ?: false,
                        link = p[LINK].orEmpty(),
                        title = p[TITLE].orEmpty(),
                        volume = (p[VOLUME] ?: DEFAULT_VOLUME).coerceIn(0f, 1f),
                    )
                }.distinctUntilChanged()

        /** A new link (title unknown until it is opened); turns the music on. */
        suspend fun setLink(link: String) {
            context.musicStore.edit {
                it[LINK] = link.trim()
                it.remove(TITLE)
                it[ENABLED] = true
            }
        }

        /** The title found for [link] (ignored if the link changed meanwhile). */
        suspend fun setTitle(
            link: String,
            title: String,
        ) {
            context.musicStore.edit { if (it[LINK] == link) it[TITLE] = title }
        }

        suspend fun setEnabled(enabled: Boolean) {
            context.musicStore.edit { it[ENABLED] = enabled }
        }

        suspend fun setVolume(volume: Float) {
            context.musicStore.edit { it[VOLUME] = volume.coerceIn(0f, 1f) }
        }

        /** Forgets the link. */
        suspend fun clear() {
            context.musicStore.edit {
                it.remove(LINK)
                it.remove(TITLE)
                it[ENABLED] = false
            }
        }

        companion object {
            const val DEFAULT_VOLUME = 0.3f
            private val ENABLED = booleanPreferencesKey("enabled")
            private val LINK = stringPreferencesKey("link")
            private val TITLE = stringPreferencesKey("title")
            private val VOLUME = floatPreferencesKey("volume")
        }
    }
