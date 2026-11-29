package app.sachnoi.core.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** Seconds listened on one day. */
data class DayListening(
    val date: LocalDate,
    val seconds: Long,
)

/**
 * Time spent listening (the player adds it while it plays), per day and in total, for
 * Cá nhân › Thống kê. Days older than [KEEP_DAYS] are dropped.
 */
@Singleton
class ListeningStats
    @Inject
    constructor(
        @param:ApplicationContext context: Context,
    ) {
        private val prefs = context.getSharedPreferences("listening_stats", Context.MODE_PRIVATE)
        private val _totalSeconds = MutableStateFlow(prefs.getLong(TOTAL, 0L))

        /** All time, in seconds. */
        val totalSeconds: StateFlow<Long> = _totalSeconds.asStateFlow()

        private val _days = MutableStateFlow(readDays())
        val days: StateFlow<List<DayListening>> = _days.asStateFlow()

        @Synchronized
        fun add(seconds: Long) {
            if (seconds <= 0 || seconds > MAX_STEP_SECONDS) return
            val key = DAY_PREFIX + LocalDate.now()
            val edit =
                prefs
                    .edit()
                    .putLong(TOTAL, _totalSeconds.value + seconds)
                    .putLong(key, prefs.getLong(key, 0L) + seconds)
            val oldest = LocalDate.now().minusDays(KEEP_DAYS)
            prefs.all.keys
                .filter { it.startsWith(DAY_PREFIX) }
                .filter { runCatching { LocalDate.parse(it.removePrefix(DAY_PREFIX)) < oldest }.getOrDefault(true) }
                .forEach { edit.remove(it) }
            edit.apply()
            _totalSeconds.value += seconds
            _days.value = readDays()
        }

        /** The last [count] days, oldest first, zero for days without listening. */
        fun lastDays(count: Int): List<DayListening> {
            val byDate = _days.value.associate { it.date to it.seconds }
            val today = LocalDate.now()
            return (count - 1 downTo 0).map { back ->
                today.minusDays(back.toLong()).let {
                    DayListening(
                        it,
                        byDate[it] ?: 0L,
                    )
                }
            }
        }

        private fun readDays(): List<DayListening> =
            prefs.all
                .filterKeys { it.startsWith(DAY_PREFIX) }
                .mapNotNull { (k, v) ->
                    val date =
                        runCatching { LocalDate.parse(k.removePrefix(DAY_PREFIX)) }.getOrNull()
                            ?: return@mapNotNull null
                    DayListening(date, v as? Long ?: return@mapNotNull null)
                }.sortedBy { it.date }

        private companion object {
            const val TOTAL = "total"
            const val DAY_PREFIX = "day:"
            const val KEEP_DAYS = 366L

            /** One report never adds more than this (a clock jump, a stuck mark). */
            const val MAX_STEP_SECONDS = 3_600L
        }
    }

/** Appearance of the app and the reader's name (Cá nhân). */
@Singleton
class UiSettings
    @Inject
    constructor(
        @param:ApplicationContext context: Context,
    ) {
        private val prefs = context.getSharedPreferences("ui_settings", Context.MODE_PRIVATE)

        private val _themeMode = MutableStateFlow(prefs.getString(THEME, null) ?: "SYSTEM")

        /** "SYSTEM", "LIGHT" or "DARK". */
        val themeMode: StateFlow<String> = _themeMode.asStateFlow()

        private val _name = MutableStateFlow(prefs.getString(NAME, null).orEmpty())

        /** What the app calls the reader; empty until they set it. */
        val name: StateFlow<String> = _name.asStateFlow()

        private val _appCovers = MutableStateFlow(prefs.getBoolean(APP_COVERS, false))

        /** Show the app's default cover for every book (a picked image still wins). */
        val appCovers: StateFlow<Boolean> = _appCovers.asStateFlow()

        fun setAppCovers(enabled: Boolean) {
            prefs.edit().putBoolean(APP_COVERS, enabled).apply()
            _appCovers.value = enabled
        }

        fun setThemeMode(mode: String) {
            prefs.edit().putString(THEME, mode).apply()
            _themeMode.value = mode
        }

        fun setName(name: String) {
            prefs.edit().putString(NAME, name.trim()).apply()
            _name.value = name.trim()
        }

        private companion object {
            const val THEME = "theme"
            const val NAME = "name"
            const val APP_COVERS = "app_covers"
        }
    }
