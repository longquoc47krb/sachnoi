package app.sachnoi.core.model

/** A book in the user's library (imported into app storage). */
data class LibraryBook(
    val id: String,
    val title: String,
    val authors: List<String>,
    val language: String?,
    val format: BookFormat,
    /** Absolute path of the copy inside app storage. */
    val filePath: String,
    val fileSizeBytes: Long,
    /** Absolute path of a JPEG cover, if one could be extracted. */
    val coverPath: String?,
    val chapterCount: Int,
    val addedAtMillis: Long,
    val lastOpenedAtMillis: Long?,
    val position: ReadingPosition?,
)

data class Bookmark(
    val id: Long,
    val bookId: String,
    val position: ReadingPosition,
    val excerpt: String,
    val createdAtMillis: Long,
)

/** A point in a book's reading history, saved automatically so a lost place can be found again. */
data class ReadingCheckpoint(
    val id: Long,
    val position: ReadingPosition,
    val excerpt: String,
    val reason: CheckpointReason,
    val createdAtMillis: Long,
)

enum class CheckpointReason {
    /** Listening paused (button, headphones, call). */
    PAUSE,

    /** Listening moved on to a new chapter. */
    CHAPTER,

    /** Every few minutes while listening. */
    PERIODIC,

    /** The sleep timer stopped listening. */
    SLEEP,

    /** Listening stopped (service closed). */
    STOP,

    /** The reader screen was left. */
    LEAVE,

    /** Where the reader was just before jumping elsewhere (TOC, bookmark, chapter button). */
    BEFORE_JUMP,
}

enum class LibrarySort { RECENT, TITLE, AUTHOR, ADDED }

/** Reading voice and prosody chosen by the user. */
data class PlaybackPrefs(
    /** Engine voice id; "default" lets the engine choose its best offline Vietnamese voice. */
    val voiceId: String = "default",
    /** 0.5–3.0. */
    val speed: Float = 1f,
    /** 0.5–2.0. */
    val pitch: Float = 1f,
    /** Read English sentences with [englishVoiceId] instead of the Vietnamese voice. */
    val autoLanguage: Boolean = true,
    /** Android TTS English voice ("en:<name>", or "en:default" for the engine's best). */
    val englishVoiceId: String = "en:default",
    /** With a Piper voice: say English the Vietnamese way in the same voice instead of switching to [englishVoiceId]. */
    val vietnamizeEnglish: Boolean = true,
    /** Expressive reading: 0 off, 1 light, 2 medium, 3 strong. */
    val expressiveness: Int = 1,
)

enum class ReaderTheme { SYSTEM, LIGHT, DARK, SEPIA }

/** How chapter text is displayed on the reading screen. */
data class ReaderPrefs(
    val fontSizeSp: Int = 18,
    val serif: Boolean = true,
    /** Line height as a multiple of the font size. */
    val lineSpacing: Float = 1.5f,
    val theme: ReaderTheme = ReaderTheme.SYSTEM,
)
