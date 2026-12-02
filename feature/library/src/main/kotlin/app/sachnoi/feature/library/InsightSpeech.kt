package app.sachnoi.feature.library

import app.sachnoi.core.data.ai.BookOverview
import app.sachnoi.core.data.ai.ChapterInsight
import app.sachnoi.core.data.ai.InsightCharacter

/**
 * What the voice says for the parts of an AI analysis: the text on screen written for the ear
 * (a list becomes sentences, each item ends with a full stop so the voice pauses between them).
 */
object InsightSpeech {
    enum class Part { SUMMARY, ANALYSIS, REFLECTION }

    fun chapter(
        title: String,
        insight: ChapterInsight,
        part: Part,
    ): String =
        when (part) {
            Part.SUMMARY ->
                join(
                    title,
                    insight.summary,
                    list("Ý chính", insight.keyPoints),
                )
            Part.ANALYSIS ->
                join(
                    title,
                    list("Chủ đề", insight.themes),
                    people(insight.characters),
                    insight.analysis,
                )
            Part.REFLECTION -> join(title, insight.reflection)
        }

    fun overview(
        o: BookOverview,
        title: String,
    ): String =
        join(
            "Tổng quan cuốn $title",
            o.overview,
            list("Chủ đề", o.themes),
            people(o.characters),
            o.reflection,
        )

    private fun list(
        label: String,
        items: List<String>,
    ): String = if (items.isEmpty()) "" else "$label: " + items.joinToString(". ") { it.trim().trimEnd('.') } + "."

    private fun people(characters: List<InsightCharacter>): String =
        if (characters.isEmpty()) {
            ""
        } else {
            "Nhân vật: " +
                characters.joinToString(". ") { c ->
                    if (c.role.isBlank()) c.name.trim() else "${c.name.trim()}, ${c.role.trim().trimEnd('.')}"
                } + "."
        }

    /** Non-empty parts, each on its own line (a new paragraph: the voice pauses longer). */
    private fun join(vararg parts: String): String =
        parts
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n") { if (it.last() in ".!?…:") it else "$it." }
}
