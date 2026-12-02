package app.sachnoi.feature.reader.quote

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.sachnoi.core.model.QuoteAlign
import app.sachnoi.core.model.QuoteFont

/** Vector decoration of a template, drawn on the card (no photographs, no emoji). */
enum class QuoteDecor { MARK_AND_DIVIDER, ORNAMENT, BOTANICAL, GEOMETRIC, SOFT_SHAPES, GOLD_LINES, ABSTRACT, NONE }

/** One of the eight looks a quote can start from; the reader may then change font, colour and more. */
data class QuoteTemplate(
    val id: String,
    val name: String,
    val background: Color,
    val text: Color,
    val accent: Color,
    val font: QuoteFont,
    val italic: Boolean,
    val align: QuoteAlign,
    val decor: QuoteDecor,
)

object QuoteTemplates {
    val all: List<QuoteTemplate> =
        listOf(
            QuoteTemplate(
                "elegant",
                "Tinh tế",
                Color(0xFFF5EFE3),
                Color(0xFF252525),
                Color(0xFF9A7B4F),
                QuoteFont.SERIF,
                false,
                QuoteAlign.CENTER,
                QuoteDecor.MARK_AND_DIVIDER,
            ),
            QuoteTemplate(
                "classic",
                "Cổ điển",
                Color(0xFFEAD9BC),
                Color(0xFF3B2A1A),
                Color(0xFF8B6B3E),
                QuoteFont.SERIF,
                false,
                QuoteAlign.CENTER,
                QuoteDecor.ORNAMENT,
            ),
            QuoteTemplate(
                "nature",
                "Thiên nhiên",
                Color(0xFFE4EBDF),
                Color(0xFF2F4A33),
                Color(0xFF6E9570),
                QuoteFont.SERIF,
                false,
                QuoteAlign.CENTER,
                QuoteDecor.BOTANICAL,
            ),
            QuoteTemplate(
                "modern",
                "Hiện đại",
                Color(0xFFFFFFFF),
                Color(0xFF1E3553),
                Color(0xFF2563EB),
                QuoteFont.BE_VIETNAM,
                false,
                QuoteAlign.LEFT,
                QuoteDecor.GEOMETRIC,
            ),
            QuoteTemplate(
                "romantic",
                "Lãng mạn",
                Color(0xFFF5E0E2),
                Color(0xFF5A2A3A),
                Color(0xFFC9788A),
                QuoteFont.SERIF,
                true,
                QuoteAlign.CENTER,
                QuoteDecor.SOFT_SHAPES,
            ),
            QuoteTemplate(
                "luxury",
                "Sang trọng",
                Color(0xFF252525),
                Color(0xFFF5EFE3),
                Color(0xFFC9A44C),
                QuoteFont.SERIF,
                false,
                QuoteAlign.CENTER,
                QuoteDecor.GOLD_LINES,
            ),
            QuoteTemplate(
                "deep_blue",
                "Deep Blue",
                Color(0xFF1E3553),
                Color(0xFFFFFFFF),
                Color(0xFF8FB1E8),
                QuoteFont.SERIF,
                false,
                QuoteAlign.CENTER,
                QuoteDecor.ABSTRACT,
            ),
            QuoteTemplate(
                "minimal",
                "Tối giản",
                Color(0xFFF7F7F7),
                Color(0xFF252525),
                Color(0xFF252525),
                QuoteFont.BE_VIETNAM,
                false,
                QuoteAlign.LEFT,
                QuoteDecor.NONE,
            ),
        )

    fun byId(id: String): QuoteTemplate = all.firstOrNull { it.id == id } ?: all.first()

    /** Background presets offered under "Màu nền". */
    val presetBackgrounds: List<Color> =
        listOf(
            Color(0xFFF5EFE3),
            Color(0xFF1E3553),
            Color(0xFFDCE8DC),
            Color(0xFFF4DDE1),
            Color(0xFFE6E0F5),
            Color(0xFF252525),
        )

    /** Readable text on a background the reader picked: dark on light, light on dark. */
    fun textOn(background: Color): Color = if (background.luminance() > 0.45f) Color(0xFF252525) else Color(0xFFF7F3EA)
}
