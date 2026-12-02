package app.sachnoi.feature.reader.quote

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sachnoi.core.designsystem.BeVietnamPro
import app.sachnoi.core.designsystem.DancingScript
import app.sachnoi.core.designsystem.LoraSerif
import app.sachnoi.core.designsystem.Pacifico
import app.sachnoi.core.designsystem.PlayfairDisplay
import app.sachnoi.core.model.QuoteAlign
import app.sachnoi.core.model.QuoteFont
import app.sachnoi.core.model.QuoteStyle

/** What the card says about where the passage comes from. */
data class QuoteSource(
    val title: String,
    val author: String,
    val chapter: String,
)

/** Same look as [QuoteCard] is shown live and saved to PNG, so the picture is what the reader saw. */
fun QuoteFont.family(): FontFamily =
    when (this) {
        QuoteFont.SERIF -> FontFamily.Serif
        QuoteFont.PLAYFAIR -> PlayfairDisplay
        QuoteFont.LORA -> LoraSerif
        QuoteFont.DANCING -> DancingScript
        QuoteFont.PACIFICO -> Pacifico
        QuoteFont.SANS -> FontFamily.SansSerif
        QuoteFont.BE_VIETNAM -> BeVietnamPro
        QuoteFont.MONO -> FontFamily.Monospace
    }

private const val MIN_TEXT_SP = 11

/**
 * A quote card: the passage (shrunk to fit when long), then the book details the reader chose to
 * show, over the template's decoration. The shape follows [QuoteStyle.aspect].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QuoteCard(
    text: String,
    template: QuoteTemplate,
    style: QuoteStyle,
    source: QuoteSource,
    modifier: Modifier = Modifier,
) {
    val background = style.backgroundArgb?.let { Color(it.toInt()) } ?: template.background
    val custom = style.backgroundArgb != null
    val ink = if (custom) QuoteTemplates.textOn(background) else template.text
    val accent = if (custom) ink.copy(alpha = 0.55f) else template.accent
    val decor = template.decor
    val align = style.align
    val textAlign =
        when (align) {
            QuoteAlign.LEFT -> TextAlign.Start
            QuoteAlign.CENTER -> TextAlign.Center
            QuoteAlign.RIGHT -> TextAlign.End
        }
    val horizontal =
        when (align) {
            QuoteAlign.LEFT -> Alignment.Start
            QuoteAlign.CENTER -> Alignment.CenterHorizontally
            QuoteAlign.RIGHT -> Alignment.End
        }
    val family = (style.fontFamily ?: template.font).family()
    val italic = style.italic ?: template.italic
    val size = style.fontSizeSp.coerceIn(MIN_TEXT_SP.toFloat(), 60f)
    val body =
        TextStyle(
            color = ink,
            fontFamily = family,
            fontSize = size.sp,
            lineHeight = (size * style.lineSpacing).sp,
            fontWeight = if (style.bold) FontWeight.Bold else FontWeight.Normal,
            fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
            textAlign = textAlign,
        )
    Box(
        modifier
            .aspectRatio(style.aspect.ratio)
            .background(background)
            .drawBehind { drawDecoration(decor, accent) },
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 30.dp, vertical = 34.dp),
            horizontalAlignment = horizontal,
        ) {
            val mark =
                decor == QuoteDecor.MARK_AND_DIVIDER ||
                    decor == QuoteDecor.GOLD_LINES ||
                    decor == QuoteDecor.SOFT_SHAPES
            if (mark) {
                BasicText(
                    "“",
                    style =
                        TextStyle(
                            color = accent,
                            fontFamily = FontFamily.Serif,
                            fontSize = 64.sp,
                            lineHeight = 52.sp,
                        ),
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                BasicText(
                    text.ifBlank { " " },
                    style = body,
                    autoSize =
                        TextAutoSize.StepBased(
                            minFontSize = MIN_TEXT_SP.sp,
                            maxFontSize = size.sp,
                            stepSize = 1.sp,
                        ),
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(14.dp))
            val details = details(style, source)
            if (details.isNotEmpty() || style.showBranding) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(accent.copy(alpha = 0.5f)))
                Spacer(Modifier.height(10.dp))
            }
            Column(horizontalAlignment = horizontal, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                details.forEachIndexed { i, line ->
                    BasicText(
                        line,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style =
                            TextStyle(
                                color = ink.copy(alpha = if (i == 0) 0.92f else 0.68f),
                                fontFamily = BeVietnamPro,
                                fontSize = 12.sp,
                                fontWeight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal,
                                textAlign = textAlign,
                            ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (style.showBranding) {
                    BasicText(
                        "Sách Nói by LongQ",
                        style =
                            TextStyle(
                                color = accent,
                                fontFamily = BeVietnamPro,
                                fontSize = 10.sp,
                                textAlign = textAlign,
                            ),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

/** The lines under the passage, in order: book title, author, chapter. */
internal fun details(
    style: QuoteStyle,
    source: QuoteSource,
): List<String> =
    buildList {
        if (style.showTitle && source.title.isNotBlank()) add(source.title)
        if (style.showAuthor && source.author.isNotBlank()) add(source.author)
        if (style.showChapter && source.chapter.isNotBlank()) add(source.chapter)
    }

private fun DrawScope.drawDecoration(
    decor: QuoteDecor,
    accent: Color,
) {
    val w = size.width
    val h = size.height
    val hair = Stroke(width = 1.2f * density)
    when (decor) {
        QuoteDecor.MARK_AND_DIVIDER, QuoteDecor.NONE -> Unit
        QuoteDecor.ORNAMENT -> {
            val inset = 14.dp.toPx()
            drawRect(accent.copy(alpha = 0.55f), Offset(inset, inset), Size(w - 2 * inset, h - 2 * inset), style = hair)
            val inner = inset + 5.dp.toPx()
            drawRect(accent.copy(alpha = 0.3f), Offset(inner, inner), Size(w - 2 * inner, h - 2 * inner), style = hair)
            diamond(Offset(w / 2, inset), 5.dp.toPx(), accent)
            diamond(Offset(w / 2, h - inset), 5.dp.toPx(), accent)
        }
        QuoteDecor.BOTANICAL -> {
            sprig(Offset(0f, h), 24f, accent.copy(alpha = 0.55f), w * 0.42f)
            sprig(Offset(w, 0f), 204f, accent.copy(alpha = 0.4f), w * 0.34f)
        }
        QuoteDecor.GEOMETRIC -> {
            drawRect(accent, Offset(0f, 0f), Size(8.dp.toPx(), h * 0.28f))
            drawCircle(accent.copy(alpha = 0.16f), radius = w * 0.26f, center = Offset(w * 0.98f, h * 0.04f))
            drawCircle(
                accent.copy(alpha = 0.55f),
                radius = w * 0.26f,
                center = Offset(w * 0.98f, h * 0.04f),
                style = hair,
            )
            drawRect(accent.copy(alpha = 0.2f), Offset(w * 0.76f, h * 0.9f), Size(w * 0.14f, w * 0.14f))
        }
        QuoteDecor.SOFT_SHAPES -> {
            drawCircle(accent.copy(alpha = 0.14f), radius = w * 0.36f, center = Offset(w * 0.02f, h * 0.02f))
            drawCircle(accent.copy(alpha = 0.12f), radius = w * 0.3f, center = Offset(w * 0.98f, h * 0.98f))
            val curve =
                Path().apply {
                    moveTo(w * 0.1f, h * 0.93f)
                    quadraticTo(w * 0.5f, h * 0.86f, w * 0.9f, h * 0.93f)
                }
            drawPath(curve, accent.copy(alpha = 0.6f), style = hair)
        }
        QuoteDecor.GOLD_LINES -> {
            val m = 22.dp.toPx()
            drawLine(accent, Offset(m, m), Offset(w - m, m), strokeWidth = 1.2f * density)
            drawLine(accent, Offset(m, m + 5.dp.toPx()), Offset(w - m, m + 5.dp.toPx()), strokeWidth = 0.6f * density)
            drawLine(accent, Offset(m, h - m), Offset(w - m, h - m), strokeWidth = 1.2f * density)
            drawLine(
                accent,
                Offset(m, h - m - 5.dp.toPx()),
                Offset(w - m, h - m - 5.dp.toPx()),
                strokeWidth =
                    0.6f * density,
            )
            diamond(Offset(w / 2, m), 4.dp.toPx(), accent)
            diamond(Offset(w / 2, h - m), 4.dp.toPx(), accent)
        }
        QuoteDecor.ABSTRACT -> {
            val c = Offset(w * 1.0f, h * 0.0f)
            for (i in 1..4) {
                drawCircle(
                    accent.copy(alpha = 0.32f - i * 0.05f),
                    radius = w * 0.15f * i,
                    center = c,
                    style = hair,
                )
            }
            drawLine(
                accent.copy(alpha = 0.35f),
                Offset(0f, h * 0.9f),
                Offset(w * 0.45f, h),
                strokeWidth =
                    1.2f * density,
            )
            drawLine(
                accent.copy(alpha = 0.2f),
                Offset(0f, h * 0.84f),
                Offset(w * 0.6f, h),
                strokeWidth = 1.2f * density,
            )
            val tri =
                Path().apply {
                    moveTo(w * 0.06f, h * 0.06f)
                    lineTo(w * 0.16f, h * 0.06f)
                    lineTo(w * 0.06f, h * 0.15f)
                    close()
                }
            drawPath(tri, accent.copy(alpha = 0.5f))
        }
    }
}

private fun DrawScope.diamond(
    center: Offset,
    r: Float,
    color: Color,
) {
    val p =
        Path().apply {
            moveTo(center.x, center.y - r)
            lineTo(center.x + r, center.y)
            lineTo(center.x, center.y + r)
            lineTo(center.x - r, center.y)
            close()
        }
    drawPath(p, color)
}

/** A curved stem from [origin] pointing at [angle] degrees, with a pair of leaves at every step. */
private fun DrawScope.sprig(
    origin: Offset,
    angle: Float,
    color: Color,
    length: Float,
) {
    rotate(degrees = angle, pivot = origin) {
        val stem =
            Path().apply {
                moveTo(origin.x, origin.y)
                quadraticTo(origin.x + length * 0.5f, origin.y - length * 0.18f, origin.x + length, origin.y)
            }
        drawPath(stem, color, style = Stroke(width = 1.4f * density))
        val leaves = 6
        for (i in 1..leaves) {
            val t = i / (leaves + 1f)
            val x = origin.x + length * t
            val y = origin.y - length * 0.18f * 2f * t * (1f - t)
            val len = length * 0.11f * (1.1f - t * 0.5f)
            drawLeaf(Offset(x, y), len, -38f, color)
            drawLeaf(Offset(x, y), len, 38f, color)
        }
    }
}

private fun DrawScope.drawLeaf(
    at: Offset,
    length: Float,
    degrees: Float,
    color: Color,
) {
    rotate(degrees = degrees, pivot = at) {
        val p =
            Path().apply {
                moveTo(at.x, at.y)
                quadraticTo(at.x + length * 0.5f, at.y - length * 0.45f, at.x + length, at.y)
                quadraticTo(at.x + length * 0.5f, at.y + length * 0.45f, at.x, at.y)
                close()
            }
        drawPath(p, color.copy(alpha = color.alpha * 0.7f))
    }
}
