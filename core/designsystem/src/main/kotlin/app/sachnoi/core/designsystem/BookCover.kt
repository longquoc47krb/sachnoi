package app.sachnoi.core.designsystem

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A book's cover: the stored image (decoded off the main thread, scaled down to about [maxPx]),
 * or, for a book without one, the app's default cover with [title] and [author] written into its
 * two frames. [overlay] draws badges on top.
 */
@Composable
fun BookCover(
    coverPath: String?,
    title: String,
    modifier: Modifier = Modifier,
    author: String? = null,
    corner: Dp = 8.dp,
    elevation: Dp = 2.dp,
    maxPx: Int = 600,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val bitmap by produceState<ImageBitmap?>(null, coverPath, maxPx) {
        value =
            coverPath?.let { path ->
                withContext(Dispatchers.IO) { runCatching { decodeScaled(path, maxPx) }.getOrNull() }
            }
    }
    val shape = RoundedCornerShape(corner)
    Box(modifier.shadow(elevation, shape).clip(shape)) {
        val image = bitmap
        if (image != null) {
            Image(
                image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        } else {
            DefaultCover(title, author, Modifier.matchParentSize())
        }
        overlay()
    }
}

/**
 * The default cover, drawn rather than pictured: a deep gradient (one of a few palettes, picked from
 * the title so every book keeps its own colour), two soft circles for depth, a short accent bar, the
 * title large and left-aligned and the author under a thin rule. Long titles wrap and shrink to stay in
 * their frame; on a small thumbnail (a folder's collage) the title shrinks and the author is left out; below about 32 dp
 * only the colour is left.
 */
@Composable
private fun DefaultCover(
    title: String,
    author: String?,
    modifier: Modifier,
) {
    val palette = COVER_PALETTES[Math.floorMod(title.trim().lowercase().hashCode(), COVER_PALETTES.size)]
    BoxWithConstraints(
        modifier.drawBehind {
            drawRect(Brush.linearGradient(listOf(palette.top, palette.bottom), start = Offset(0f, 0f), end = Offset(size.width * 0.6f, size.height)))
            // Two circles bleeding off the corners: depth without a picture.
            drawCircle(Color.White.copy(alpha = 0.09f), radius = size.width * 0.62f, center = Offset(size.width * 1.0f, size.height * 0.02f))
            drawCircle(Color.White.copy(alpha = 0.06f), radius = size.width * 0.42f, center = Offset(size.width * 0.02f, size.height * 0.98f))
            drawCircle(
                palette.accent.copy(alpha = 0.55f),
                radius = size.width * 0.30f,
                center = Offset(size.width * 1.0f, size.height * 0.02f),
                style = Stroke(width = size.width * 0.006f),
            )
        },
    ) {
        if (maxWidth < MIN_TEXT_WIDTH) return@BoxWithConstraints
        val w = maxWidth
        val h = maxHeight
        val left = w * COVER_MARGIN
        val inner = w * (1f - 2 * COVER_MARGIN)
        Box(
            Modifier
                .offset(x = left, y = h * ACCENT_TOP)
                .size(w * ACCENT_WIDTH, h * ACCENT_HEIGHT)
                .clip(RoundedCornerShape(50))
                .background(palette.accent),
        )
        FitText(
            title,
            Modifier.offset(x = left, y = h * TITLE_TOP).size(inner, h * (TITLE_BOTTOM - TITLE_TOP)),
            style =
                TextStyle(
                    fontFamily = BeVietnamPro,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                    textAlign = TextAlign.Start,
                    lineHeight = 1.12.em,
                ),
            maxSize = (w.value * TITLE_MAX_SP_PER_DP).sp,
            maxLines = TITLE_MAX_LINES,
            boxAlignment = Alignment.TopStart,
        )
        if (!author.isNullOrBlank() && maxWidth >= MIN_AUTHOR_WIDTH) {
            Box(
                Modifier
                    .offset(x = left, y = h * RULE_TOP)
                    .size(w * RULE_WIDTH, 1.dp)
                    .background(Color.White.copy(alpha = 0.45f)),
            )
            FitText(
                author,
                Modifier.offset(x = left, y = h * AUTHOR_TOP).size(inner, h * (AUTHOR_BOTTOM - AUTHOR_TOP)),
                style =
                    TextStyle(
                        fontFamily = BeVietnamPro,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.88f),
                        textAlign = TextAlign.Start,
                    ),
                maxSize = (w.value * AUTHOR_MAX_SP_PER_DP).sp,
                maxLines = 2,
                boxAlignment = Alignment.TopStart,
            )
        }
    }
}

/** Text in a fixed box, shrunk step by step until it fits. */
@Composable
private fun FitText(
    text: String,
    modifier: Modifier,
    style: TextStyle,
    maxSize: TextUnit,
    maxLines: Int,
    boxAlignment: Alignment = Alignment.Center,
) {
    val autoSize = TextAutoSize.StepBased(minFontSize = MIN_SP.sp, maxFontSize = maxSize, stepSize = 0.5.sp)
    Box(modifier, contentAlignment = boxAlignment) {
        BasicText(
            text,
            style = style,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            autoSize = autoSize,
        )
    }
}

private class CoverPalette(
    val top: Color,
    val bottom: Color,
    val accent: Color,
)

/** Deep, saturated gradients with one light accent each; white text reads on all of them. */
private val COVER_PALETTES =
    listOf(
        CoverPalette(Color(0xFF1E1B4B), Color(0xFF4F46E5), Color(0xFFFBBF24)), // indigo
        CoverPalette(Color(0xFF042F2E), Color(0xFF0F9488), Color(0xFFFDE68A)), // teal
        CoverPalette(Color(0xFF3B0764), Color(0xFFDB2777), Color(0xFFFDA4AF)), // plum
        CoverPalette(Color(0xFF0B1B3A), Color(0xFF0284C7), Color(0xFF67E8F9)), // ocean
        CoverPalette(Color(0xFF1C1917), Color(0xFFEA580C), Color(0xFFFED7AA)), // ember
        CoverPalette(Color(0xFF052E16), Color(0xFF16A34A), Color(0xFFBEF264)), // forest
        CoverPalette(Color(0xFF1E293B), Color(0xFF64748B), Color(0xFFF1F5F9)), // slate
    )

/** Narrower than this (a cell of a folder's collage is about 45 dp) the title still shows, small. */
private val MIN_TEXT_WIDTH = 32.dp

/** The author line is too small to read on anything narrower. */
private val MIN_AUTHOR_WIDTH = 56.dp
private const val MIN_SP = 4f
private const val COVER_MARGIN = 0.09f
private const val ACCENT_TOP = 0.285f
private const val ACCENT_WIDTH = 0.14f
private const val ACCENT_HEIGHT = 0.008f
private const val TITLE_TOP = 0.32f
private const val TITLE_BOTTOM = 0.74f
private const val TITLE_MAX_LINES = 6
private const val TITLE_MAX_SP_PER_DP = 0.15f
private const val RULE_TOP = 0.835f
private const val RULE_WIDTH = 0.16f
private const val AUTHOR_TOP = 0.855f
private const val AUTHOR_BOTTOM = 0.94f
private const val AUTHOR_MAX_SP_PER_DP = 0.058f

/** Decodes at a size near [maxPx] on the long side: a cover thumbnail never needs the full image. */
private fun decodeScaled(
    path: String,
    maxPx: Int,
): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
    return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}
