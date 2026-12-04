package app.sachnoi.core.data

/**
 * Finds where a chapter's images go among the paragraphs shown on screen.
 *
 * The parser anchors an image to a paragraph count and the text of the paragraph before it. The
 * text shown has been cleaned, split and maybe edited since, so the count can drift: the text is
 * matched first, the count only breaks ties or serves when the text is gone.
 */
object ImageAnchors {
    /** How many leading characters of a paragraph identify it. */
    private const val PREFIX = 40

    const val BEFORE_FIRST = -1

    /**
     * For each image, the index of the paragraph it follows (or [BEFORE_FIRST]), grouped by that
     * index. Images keep their reading order: none is placed before one that precedes it.
     */
    fun resolve(
        images: List<StoredImage>,
        paragraphs: List<String>,
    ): Map<Int, List<StoredImage>> {
        if (images.isEmpty()) return emptyMap()
        val heads = paragraphs.map { key(it) }
        val whole = paragraphs.map { squash(it) }
        val result = linkedMapOf<Int, MutableList<StoredImage>>()
        var floor = BEFORE_FIRST
        for (image in images) {
            val wanted = image.afterParagraph - 1
            val prefix = image.afterText?.let { key(it) }
            val at =
                when {
                    image.afterText == null -> BEFORE_FIRST
                    prefix.isNullOrEmpty() -> wanted
                    else -> {
                        // An EPUB anchors to a paragraph's start; a PDF to a line that may be inside one.
                        val starts = heads.indices.filter { heads[it].startsWith(prefix) }
                        val within = if (starts.isEmpty()) whole.indices.filter { prefix in whole[it] } else starts
                        within.minByOrNull { kotlin.math.abs(it - wanted) } ?: wanted
                    }
                }.coerceIn(BEFORE_FIRST, paragraphs.lastIndex)
            floor = maxOf(floor, at)
            result.getOrPut(floor) { mutableListOf() } += image
        }
        return result
    }

    private fun squash(text: String): String = text.trim().replace(Regex("\\s+"), " ")

    private fun key(text: String): String = squash(text).take(PREFIX)
}
