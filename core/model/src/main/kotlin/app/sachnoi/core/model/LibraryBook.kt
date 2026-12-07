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
    /** Share of the book read, 0..1, or null if never opened. */
    val progress: Float? = null,
    /** A scanned PDF (page images; read through OCR). */
    val scanned: Boolean = false,
    val favorite: Boolean = false,
    /** Which cover is shown ([coverPath]) and the ones available, for "Sửa thông tin sách". */
    val coverChoice: CoverChoice = CoverChoice.BOOK,
    /** The cover found in the book file, if any. */
    val ownCoverPath: String? = null,
    /** The image the reader picked, if any. */
    val customCoverPath: String? = null,
    /** Genres ("Văn học", "Tài chính"…): a book can have several; empty when it is not classified. */
    val genres: List<String> = emptyList(),
) {
    /** Never opened, being read, or read to the end. */
    val status: ReadingStatus
        get() =
            when {
                progress == null -> ReadingStatus.UNREAD
                progress >= FINISHED -> ReadingStatus.FINISHED
                else -> ReadingStatus.READING
            }

    private companion object {
        /** The last sentence or so: the book counts as read. */
        const val FINISHED = 0.98f
    }
}

/** Which cover a book shows. */
enum class CoverChoice(
    val label: String,
) {
    /** The book's own cover (or the app's when it has none). */
    BOOK("Bìa của sách"),

    /** The app's default cover with the title and author written on it. */
    APP("Bìa mặc định của app"),

    /** An image the reader picked. */
    CUSTOM("Ảnh bạn chọn"),
}

enum class ReadingStatus(
    val label: String,
) {
    UNREAD("Chưa đọc"),
    READING("Đang đọc"),
    FINISHED("Hoàn thành"),
}

/** A history entry of any book (Cá nhân › Lịch sử đọc và nghe). */
data class HistoryEntry(
    val bookId: String,
    val bookTitle: String,
    val checkpoint: ReadingCheckpoint,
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
    /**
     * With [vietnamizeEnglish]: say English words with English sounds (the Piper voice is given English
     * phonemes) instead of respelling them as Vietnamese syllables.
     */
    val englishPhonemes: Boolean = false,
    /** Expressive reading: 0 off, 1 light, 2 medium, 3 strong. */
    val expressiveness: Int = 1,
    /** Loudness applied by the app (works with every engine), 0.5–1.5. */
    val volume: Float = 1f,
    /** Pauses the app puts between sentences, paragraphs and chapters. */
    val pauses: PauseSettings = PauseSettings(),
    /** Do not read a heading already heard in the chapter (running headers, the book title again). */
    val skipRepeatedHeadings: Boolean = true,
    /** Speed of books that have their own ("Tốc độ riêng cho sách này"), by book id. */
    val bookSpeeds: Map<String, Float> = emptyMap(),
    /** Read numbers, dates, units and abbreviations as words ("27/11" → "hai mươi bảy tháng mười một"). */
    val normalizeText: Boolean = true,
    /** How bilingual books are read, by book id (absent: the user has not chosen, read everything). */
    val bilingual: Map<String, BilingualMode> = emptyMap(),
) {
    /** The speed [bookId] is read at. */
    fun speedFor(bookId: String?): Float = bookId?.let { bookSpeeds[it] } ?: speed
}

/** How a bilingual book (each page or column in two languages) is read aloud. */
enum class BilingualMode(
    val label: String,
    val description: String,
) {
    ALL("Đọc cả hai thứ tiếng", "Theo thứ tự trên trang: hết phần tiếng này rồi tới phần tiếng kia."),
    VIETNAMESE("Chỉ đọc tiếng Việt", "Bỏ qua phần tiếng nước ngoài (vẫn hiện trên màn hình)."),
    FOREIGN("Chỉ đọc tiếng nước ngoài", "Bỏ qua phần tiếng Việt, ví dụ để luyện nghe."),
    INTERLEAVE("Đọc xen kẽ từng đoạn", "Mỗi đoạn đọc liền với đoạn dịch tương ứng."),
    ;

    companion object {
        fun of(name: String?): BilingualMode? = entries.firstOrNull { it.name == name }
    }
}

/** A pause the user can tune, with its default and limits (ms at normal speed). */
enum class PauseType(
    val label: String,
    val defaultMs: Int,
    val maxMs: Int,
) {
    COMMA("Dấu phẩy ,", 140, 600),
    SEMICOLON("Chấm phẩy ;", 220, 800),
    COLON("Hai chấm :", 220, 800),
    PERIOD("Dấu chấm .", 320, 1200),
    ELLIPSIS("Ba chấm …", 500, 1500),
    QUESTION("Dấu hỏi ?", 380, 1200),
    EXCLAMATION("Dấu than !", 380, 1200),

    /** After the chapter's title (its first line). */
    HEADING("Sau tên chương", 1500, 4000),

    /** After a topic heading inside a chapter ("LỜI KHUYÊN CỦA VAN BASTEN"). */
    TOPIC("Sau tiêu đề chủ đề", 900, 2500),
    PARAGRAPH("Chuyển đoạn", 600, 2000),
    CHAPTER("Chuyển chương", 1500, 4000),
}

/**
 * Pause lengths (ms at normal speed, divided by the reading speed when played). Values are kept
 * within [PauseType.maxMs] so a slip of the slider cannot make the reading drag.
 */
data class PauseSettings(
    val ms: Map<PauseType, Int> = emptyMap(),
    /**
     * Also pause inside sentences at `, ; : …` as set here. Off: the voice handles its own inner
     * pauses and only the pause after each sentence, paragraph and chapter is the app's.
     */
    val innerPauses: Boolean = false,
) {
    operator fun get(type: PauseType): Int = (ms[type] ?: type.defaultMs).coerceIn(0, type.maxMs)

    fun with(
        type: PauseType,
        value: Int,
    ) = copy(ms = ms + (type to value.coerceIn(0, type.maxMs)))

    /** Every pause times [factor] (a rhythm preset). */
    fun scaled(factor: Float) =
        PauseSettings(
            PauseType.entries.associateWith {
                (it.defaultMs * factor).toInt().coerceIn(0, it.maxMs)
            },
            innerPauses,
        )

    val isDefault: Boolean get() = PauseType.entries.all { get(it) == it.defaultMs }
}

/** Ready-made reading rhythms: speed, pitch, loudness, pauses and expressiveness in one tap. */
enum class ReadingRhythm(
    val label: String,
    val speed: Float,
    val pitch: Float,
    val volume: Float,
    val pauseScale: Float,
    val expressiveness: Int,
) {
    NATURAL("Đọc tự nhiên", 1f, 1f, 1f, 1f, 2),
    SLOW("Đọc chậm", 0.85f, 1f, 1f, 1.3f, 1),
    NORMAL("Đọc bình thường", 1f, 1f, 1f, 1f, 1),
    FAST("Đọc nhanh", 1.4f, 1f, 1f, 0.7f, 1),
    BEDTIME("Truyện trước khi ngủ", 0.8f, 0.96f, 0.8f, 1.5f, 1),
    ;

    /** True when [prefs] are exactly this preset (so the screen can show it selected). */
    fun matches(prefs: PlaybackPrefs): Boolean =
        near(prefs.speed, speed) &&
            near(prefs.pitch, pitch) &&
            near(prefs.volume, volume) &&
            prefs.expressiveness == expressiveness &&
            PauseType.entries.all { prefs.pauses[it] == (it.defaultMs * pauseScale).toInt().coerceIn(0, it.maxMs) }

    private fun near(
        a: Float,
        b: Float,
    ) = kotlin.math.abs(a - b) < 0.01f
}

/** A foreign word or phrase found in a book (Từ điển của sách), most frequent first. */
data class ForeignTerm(
    val term: String,
    val count: Int,
    /** A sentence where it appears, to judge how it should be said. */
    val example: String,
)

/** What a pronunciation entry is, to sort and filter the dictionary. */
enum class PronunciationCategory(
    val label: String,
) {
    CHARACTER("Tên nhân vật"),
    PLACE("Địa danh"),
    TERM("Thuật ngữ"),
    FIX("Sửa lỗi phát âm"),
    OTHER("Khác"),
    ;

    companion object {
        fun of(name: String?): PronunciationCategory = entries.firstOrNull { it.name == name } ?: OTHER
    }
}

/** A saved voice setup ("Cấu hình giọng"): only what the engines really support. */
data class VoiceProfile(
    val name: String,
    val voiceId: String,
    val speed: Float,
    val pitch: Float,
    val volume: Float,
    val expressiveness: Int,
    val autoLanguage: Boolean,
    val englishVoiceId: String,
    val vietnamizeEnglish: Boolean,
    val englishPhonemes: Boolean = false,
    val pauses: PauseSettings,
)

enum class ReaderTheme { SYSTEM, LIGHT, DARK, SEPIA }

/**
 * How a book is shown on the reading screen. Only the display changes: the text, the sentences,
 * the reading position and playback are the same in both modes.
 */
enum class ReadingMode(
    val label: String,
) {
    /** Text only, laid out for listening; images are hidden (not removed). */
    AUDIO("Sách nói"),

    /** Text and images where the book has them. */
    STANDARD("Đọc bình thường"),
    ;

    companion object {
        /** The app is an audiobook player first: a book opens as one until the reader picks otherwise. */
        val DEFAULT = AUDIO

        fun of(name: String?): ReadingMode? = entries.firstOrNull { it.name == name }
    }
}

/** How chapter text is displayed on the reading screen. */
data class ReaderPrefs(
    val fontSizeSp: Int = 18,
    val serif: Boolean = true,
    /** Line height as a multiple of the font size. */
    val lineSpacing: Float = 1.5f,
    val theme: ReaderTheme = ReaderTheme.SYSTEM,
    /** Space after each paragraph, as a multiple of the font size. */
    val paragraphSpacing: Float = 0.75f,
    /** Justified text (both edges straight) or left-aligned (ragged right). */
    val justify: Boolean = true,
    /** Page-turn animation and sound when the chapter changes (normal reading mode only). */
    val pageTurn: Boolean = true,
)

/** A folder of the reader's library; [bookIds] newest-added first. */
data class BookFolder(
    val id: Long,
    val name: String,
    val createdAtMillis: Long,
    val bookIds: List<String>,
) {
    val size: Int get() = bookIds.size
}

/** How the folder list is ordered. */
enum class FolderSort(
    val label: String,
) {
    NAME("Tên A–Z"),
    CREATED("Ngày tạo"),
    COUNT("Số sách"),
}
