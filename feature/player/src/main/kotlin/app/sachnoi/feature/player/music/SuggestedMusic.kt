package app.sachnoi.feature.player.music

/** A suggested background track: a YouTube video the reader can pick instead of pasting a link. */
data class SuggestedTrack(
    val name: String,
    val description: String,
    val url: String,
)

/**
 * Calm instrumental music suited to listening to a book, from Kevin MacLeod (incompetech.com), whose
 * music is free to use under Creative Commons Attribution 4.0 (credit him). Hour-long versions, so
 * the music does not repeat often. Choosing one is the same as pasting its link.
 */
object SuggestedMusic {
    const val CREDIT = "Nhạc của Kevin MacLeod (incompetech.com), giấy phép Creative Commons BY 4.0."

    val tracks: List<SuggestedTrack> =
        listOf(
            SuggestedTrack(
                "Piano êm",
                "Relaxing Piano Music: piano chậm, hợp đọc truyện và sách nhẹ nhàng",
                "https://www.youtube.com/watch?v=tmb5Mywx8Wc",
            ),
            SuggestedTrack(
                "Khu vườn",
                "Garden Music: nhạc nền nhẹ, thanh và thoáng",
                "https://www.youtube.com/watch?v=6TKj95opKLk",
            ),
            SuggestedTrack(
                "Chữa lành",
                "Healing: âm nền ambient ấm, ít giai điệu, hợp sách tư duy và kỹ năng",
                "https://www.youtube.com/watch?v=P52HZwhsPnQ",
            ),
        )

    /** The suggested track that [link] is, or null. */
    fun of(link: String): SuggestedTrack? = tracks.firstOrNull { it.url == link.trim() }
}
