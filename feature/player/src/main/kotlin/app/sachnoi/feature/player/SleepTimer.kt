package app.sachnoi.feature.player

import android.os.Bundle
import androidx.media3.session.SessionCommand

/**
 * Sleep timer protocol between the UI ([androidx.media3.session.MediaController]) and
 * [PlaybackService]: a custom session command to set it, session extras to show it.
 * The timer runs in the service, so it works with the screen off.
 */
object SleepTimer {
    const val COMMAND = "app.sachnoi.SLEEP_TIMER"
    const val ARG_MINUTES = "minutes"

    /** [ARG_MINUTES] value: stop at the end of the current chapter. */
    const val END_OF_CHAPTER = -1

    /** [ARG_MINUTES] value: cancel the timer. */
    const val OFF = 0

    private const val EXTRA_ENDS_AT = "sleep_ends_at"
    private const val EXTRA_CHAPTER_END = "sleep_chapter_end"

    val sessionCommand = SessionCommand(COMMAND, Bundle.EMPTY)

    fun args(minutes: Int) = Bundle().apply { putInt(ARG_MINUTES, minutes) }

    /** What the UI shows: wall-clock end time, or "end of chapter", or nothing. */
    data class State(
        val endsAtMillis: Long? = null,
        val atChapterEnd: Boolean = false,
    ) {
        val active: Boolean get() = endsAtMillis != null || atChapterEnd

        fun toExtras(): Bundle =
            Bundle().apply {
                endsAtMillis?.let { putLong(EXTRA_ENDS_AT, it) }
                putBoolean(EXTRA_CHAPTER_END, atChapterEnd)
            }

        companion object {
            fun fromExtras(extras: Bundle?): State =
                State(
                    endsAtMillis = extras?.getLong(EXTRA_ENDS_AT, 0L)?.takeIf { it > 0L },
                    atChapterEnd = extras?.getBoolean(EXTRA_CHAPTER_END, false) == true,
                )
        }
    }
}
