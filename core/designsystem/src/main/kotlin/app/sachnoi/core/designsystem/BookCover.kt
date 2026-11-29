package app.sachnoi.core.designsystem

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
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
 * The default cover (a reader under a tree by a lake) with the title in the open sky and
 * the author in the lower one. Long titles wrap and shrink to stay inside the frame; on a tiny
 * thumbnail the text is left out, the picture says enough.
 */
@Composable
private fun DefaultCover(
    title: String,
    author: String?,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier) {
        Image(
            painterResource(R.drawable.default_cover),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.matchParentSize(),
        )
        if (maxWidth < MIN_TEXT_WIDTH) return@BoxWithConstraints
        val w = maxWidth
        val h = maxHeight
        // Frames measured on the 1024×1536 artwork, as fractions of its size.
        FitText(
            // Capitals in Be Vietnam Pro ExtraBold: a title that reads at a glance, even on a thumbnail.
            title.uppercase(VIETNAMESE),
            Modifier
                .offset(x = w * TITLE_LEFT, y = h * TITLE_TOP)
                .size(w * (TITLE_RIGHT - TITLE_LEFT), h * (TITLE_BOTTOM - TITLE_TOP)),
            style =
                TextStyle(
                    fontFamily = BeVietnamPro,
                    fontWeight = FontWeight.ExtraBold,
                    color = TITLE_COLOR,
                    // A soft light halo keeps the title readable on the textured sky.
                    shadow = Shadow(Color.White, blurRadius = TITLE_HALO),
                    textAlign = TextAlign.Center,
                ),
            maxSize = (w.value * TITLE_MAX_SP_PER_DP).sp,
            maxLines = TITLE_MAX_LINES,
            // A thin outline of the same colour makes the strokes heavier still.
            thicken = with(LocalDensity.current) { (w * TITLE_THICKEN).toPx() },
        )
        if (!author.isNullOrBlank()) {
            FitText(
                author,
                Modifier
                    .offset(x = w * AUTHOR_LEFT, y = h * AUTHOR_TOP)
                    .size(w * (AUTHOR_RIGHT - AUTHOR_LEFT), h * (AUTHOR_BOTTOM - AUTHOR_TOP)),
                style =
                    TextStyle(
                        fontFamily = BeVietnamPro,
                        fontWeight = FontWeight.Medium,
                        color = AUTHOR_COLOR,
                        textAlign = TextAlign.Center,
                    ),
                maxSize = (w.value * AUTHOR_MAX_SP_PER_DP).sp,
                maxLines = 1,
            )
        }
    }
}

/** Text centred in a fixed box, shrunk step by step until it fits. */
@Composable
private fun FitText(
    text: String,
    modifier: Modifier,
    style: TextStyle,
    maxSize: TextUnit,
    maxLines: Int,
    /** Outline width in px drawn under the text to make it heavier; 0 for none. */
    thicken: Float = 0f,
) {
    // Both layers get the same size from the same auto-size settings, so the outline sits exactly under the text.
    val autoSize = TextAutoSize.StepBased(minFontSize = MIN_SP.sp, maxFontSize = maxSize, stepSize = 0.5.sp)
    Box(modifier, contentAlignment = Alignment.Center) {
        if (thicken > 0f) {
            BasicText(
                text,
                style = style.copy(shadow = null, drawStyle = Stroke(width = thicken, join = StrokeJoin.Round)),
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
                autoSize = autoSize,
            )
        }
        BasicText(
            text,
            style = style,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            autoSize = autoSize,
        )
    }
}

private val TITLE_COLOR = Color(0xFF0F3A78)
private val AUTHOR_COLOR = Color(0xFF1F3F6E)
private val MIN_TEXT_WIDTH = 56.dp
private const val MIN_SP = 4f
private const val TITLE_LEFT = 0.13f
private const val TITLE_RIGHT = 0.87f
private const val TITLE_TOP = 0.085f
private const val TITLE_BOTTOM = 0.27f
private const val TITLE_MAX_LINES = 4
private const val TITLE_MAX_SP_PER_DP = 0.12f
private const val AUTHOR_LEFT = 0.235f
private const val AUTHOR_RIGHT = 0.765f
private const val AUTHOR_TOP = 0.866f
private const val AUTHOR_BOTTOM = 0.916f
private const val AUTHOR_MAX_SP_PER_DP = 0.055f
private const val TITLE_HALO = 8f

/** Outline width as a share of the cover width (about 1 px on a 100 dp thumbnail). */
private const val TITLE_THICKEN = 0.004f
private val VIETNAMESE = java.util.Locale.forLanguageTag("vi")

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
