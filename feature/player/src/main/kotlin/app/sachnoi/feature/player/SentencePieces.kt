package app.sachnoi.feature.player

import app.sachnoi.text.normalizer.Clauses
import app.sachnoi.text.normalizer.PauseKind
import app.sachnoi.text.normalizer.PauseRules

/** A part of a sentence the voice speaks on its own, and the silence after it. */
data class SentencePiece(
    val text: String,
    val gapMs: Int,
)

/**
 * How a sentence is cut for the voice. VITS voices drift into mumbling, or swallow words, when given
 * a very long sentence in one go, so a sentence over [LONG_CHARS] is spoken in pieces even when the
 * reader did not ask for pauses inside sentences: at its commas and other inner marks first, then (a
 * piece still over [MAX_PIECE_CHARS]) at the space nearest its middle.
 */
object SentencePieces {
    const val LONG_CHARS = 180
    const val MAX_PIECE_CHARS = 220

    /** Silence at a cut that is not punctuation (the speaker takes a breath, no more). */
    const val SOFT_GAP_MS = 60

    /**
     * The pieces of [text], or one piece when it need not be cut. [innerPauses] is the reader's pause
     * after inner punctuation, or null when they did not ask for pauses inside sentences.
     */
    fun of(
        text: String,
        innerPauses: ((PauseKind) -> Int)?,
    ): List<SentencePiece> {
        val pauses = innerPauses ?: if (text.length > LONG_CHARS) PauseRules.DEFAULT_MS::getValue else null
        if (pauses == null) return listOf(SentencePiece(text, 0))
        val out = mutableListOf<SentencePiece>()
        for (clause in Clauses.split(text)) {
            val gap = clause.pause?.let(pauses) ?: 0
            val parts = cutLong(clause.text)
            parts.forEachIndexed { i, part ->
                out +=
                    SentencePiece(
                        part,
                        if (i <
                            parts.lastIndex
                        ) {
                            SOFT_GAP_MS
                        } else {
                            gap
                        },
                    )
            }
        }
        return out
    }

    /** [text] cut at the space nearest its middle until every piece fits [MAX_PIECE_CHARS]. */
    private fun cutLong(text: String): List<String> {
        if (text.length <= MAX_PIECE_CHARS) return listOf(text)
        val middle = text.length / 2
        val cut =
            (0..middle)
                .asSequence()
                .flatMap { sequenceOf(middle - it, middle + it) }
                .firstOrNull { it in 1 until text.length - 1 && text[it] == ' ' }
                ?: return listOf(text)
        return cutLong(text.substring(0, cut).trim()) + cutLong(text.substring(cut).trim())
    }
}
