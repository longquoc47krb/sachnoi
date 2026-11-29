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
import app.sachnoi.core.model.ReaderPrefs
import app.sachnoi.core.model.ReaderTheme
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.readerStore: DataStore<Preferences> by preferencesDataStore(name = "reader")

@Singleton
class ReaderSettingsRepository
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        val prefs: Flow<ReaderPrefs> =
            context.readerStore.data
                .map { p ->
                    val defaults = ReaderPrefs()
                    ReaderPrefs(
                        fontSizeSp = (p[FONT_SIZE] ?: defaults.fontSizeSp).coerceIn(MIN_FONT_SP, MAX_FONT_SP),
                        serif = p[SERIF] ?: defaults.serif,
                        lineSpacing = (p[LINE_SPACING] ?: defaults.lineSpacing).coerceIn(MIN_SPACING, MAX_SPACING),
                        theme =
                            p[THEME]?.let { name -> ReaderTheme.entries.firstOrNull { it.name == name } }
                                ?: defaults.theme,
                        paragraphSpacing =
                            (p[PARAGRAPH_SPACING] ?: defaults.paragraphSpacing).coerceIn(
                                0f,
                                MAX_PARAGRAPH,
                            ),
                        justify = p[JUSTIFY] ?: defaults.justify,
                    )
                }.distinctUntilChanged()

        suspend fun update(transform: (ReaderPrefs) -> ReaderPrefs) {
            context.readerStore.edit { p ->
                val current =
                    ReaderPrefs(
                        fontSizeSp = p[FONT_SIZE] ?: ReaderPrefs().fontSizeSp,
                        serif = p[SERIF] ?: ReaderPrefs().serif,
                        lineSpacing = p[LINE_SPACING] ?: ReaderPrefs().lineSpacing,
                        theme =
                            p[THEME]?.let { name -> ReaderTheme.entries.firstOrNull { it.name == name } }
                                ?: ReaderPrefs().theme,
                        paragraphSpacing = p[PARAGRAPH_SPACING] ?: ReaderPrefs().paragraphSpacing,
                        justify = p[JUSTIFY] ?: ReaderPrefs().justify,
                    )
                val next = transform(current)
                p[FONT_SIZE] = next.fontSizeSp.coerceIn(MIN_FONT_SP, MAX_FONT_SP)
                p[SERIF] = next.serif
                p[LINE_SPACING] = next.lineSpacing.coerceIn(MIN_SPACING, MAX_SPACING)
                p[THEME] = next.theme.name
                p[PARAGRAPH_SPACING] = next.paragraphSpacing.coerceIn(0f, MAX_PARAGRAPH)
                p[JUSTIFY] = next.justify
            }
        }

        companion object {
            const val MIN_FONT_SP = 12
            const val MAX_FONT_SP = 32
            const val MIN_SPACING = 1.1f
            const val MAX_SPACING = 2.2f
            private val FONT_SIZE = intPreferencesKey("font_size_sp")
            private val SERIF = booleanPreferencesKey("serif")
            private val LINE_SPACING = floatPreferencesKey("line_spacing")
            private val THEME = stringPreferencesKey("theme")
            private val PARAGRAPH_SPACING = floatPreferencesKey("paragraph_spacing")
            private val JUSTIFY = booleanPreferencesKey("justify")
            const val MAX_PARAGRAPH = 2f
        }
    }
