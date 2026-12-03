package app.sachnoi.core.data.voices

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** When each voice was last used to read a book, so "Dọn dung lượng" can offer the ones left alone. */
@Singleton
class VoiceUsage
    @Inject
    constructor(
        @param:ApplicationContext context: Context,
    ) {
        private val prefs = context.getSharedPreferences("voice_usage", Context.MODE_PRIVATE)

        /** Notes that the voice in folder [dirName] is being used now (at most once an hour: it is read often). */
        fun touch(dirName: String) {
            val now = System.currentTimeMillis()
            if (now - prefs.getLong(dirName, 0L) < ONE_HOUR_MS) return
            prefs.edit().putLong(dirName, now).apply()
        }

        /** Epoch millis of the last use, or null if the app never saw it used. */
        fun lastUsed(dirName: String): Long? = prefs.getLong(dirName, 0L).takeIf { it > 0 }

        fun forget(dirName: String) = prefs.edit().remove(dirName).apply()

        private companion object {
            const val ONE_HOUR_MS = 60 * 60 * 1000L
        }
    }
