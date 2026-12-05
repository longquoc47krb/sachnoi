package app.sachnoi.feature.reader

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.sachnoi.core.data.PdfChapterPages
import app.sachnoi.ocr.PdfPageRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext
import java.io.File

/** Rendered pages kept for scrolling back; sized in bytes, not pages. */
private class PageBitmapCache : LruCache<Int, Bitmap>(CACHE_BYTES) {
    override fun sizeOf(
        key: Int,
        value: Bitmap,
    ) = value.byteCount

    private companion object {
        const val CACHE_BYTES = 48 * 1024 * 1024
    }
}

/**
 * Normal reading of a PDF: the pages as the book prints them (layout, pictures, tables, scans), one
 * under the other. The narration follows along: the page being read is outlined and kept in view, and
 * the text position moves with the page at the top. Long press a page to read from its start; double tap
 * to zoom into it.
 *
 * @param focusSentence the sentence to open at (the one being read, else the one last seen).
 */
@Composable
internal fun PdfPagesView(
    file: File,
    pages: PdfChapterPages,
    chapterIndex: Int,
    focusSentence: Int,
    currentSentence: Int,
    isPlaying: Boolean,
    accent: Color,
    pageTurn: Boolean,
    onViewedSentence: (Int) -> Unit,
    onPlayFrom: (Int) -> Unit,
) {
    val renderer = remember(file) { PdfPageRenderer(file) }
    DisposableEffect(renderer) { onDispose { renderer.close() } }
    val cache = remember(file) { PageBitmapCache() }
    val density = LocalDensity.current
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = pages.pageOf(focusSentence))
    var zoomed by remember { mutableStateOf<Int?>(null) }
    val turn = rememberPageTurn(chapterIndex, pageTurn)

    val currentPage = if (currentSentence < 0) -1 else pages.pageOf(currentSentence)
    // Follow the narration: bring its page into view unless most of it already is. A page that only
    // peeks in at the edge of the screen does not count as in view.
    LaunchedEffect(currentPage, chapterIndex) {
        if (currentPage < 0 || listState.isScrollInProgress) return@LaunchedEffect
        val info = listState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == currentPage }
        val shown =
            if (item == null || item.size <= 0) {
                0f
            } else {
                val top = maxOf(item.offset, info.viewportStartOffset)
                val bottom = minOf(item.offset + item.size, info.viewportEndOffset)
                (bottom - top).coerceAtLeast(0).toFloat() / item.size
            }
        if (shown < MIN_SHOWN) {
            if (isPlaying) listState.animateScrollToItem(currentPage) else listState.scrollToItem(currentPage)
        }
    }
    // The page the reader scrolled to becomes the reading position (not the page it opened on).
    LaunchedEffect(listState, pages) {
        snapshotFlow { listState.firstVisibleItemIndex }.drop(1).collect { page ->
            pages.startSentences.getOrNull(page)?.let(onViewedSentence)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().then(turn)) {
        val widthPx = with(density) { (maxWidth - PAGE_MARGIN * 2).roundToPx() }
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(horizontal = PAGE_MARGIN, vertical = 8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(pages.startSentences, key = { i, _ -> "$chapterIndex/pdf/$i" }) { i, start ->
                PdfPageItem(
                    renderer = renderer,
                    cache = cache,
                    pdfPage = pages.firstPage + i,
                    widthPx = widthPx,
                    outlined = isPlaying && i == currentPage,
                    accent = accent,
                    onLongPress = { onPlayFrom(start) },
                    onDoubleTap = { zoomed = pages.firstPage + i },
                )
            }
        }
        val visible by remember { derivedStateOf { pages.firstPage + listState.firstVisibleItemIndex + 1 } }
        Text(
            "Trang $visible / ${renderer.pageCount}",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
    zoomed?.let { page ->
        ImageViewer("Trang ${page + 1}", page, { zoomed = null }) { width ->
            withContext(Dispatchers.IO) { runCatching { renderer.renderToWidth(page, width) }.getOrNull() }
        }
    }
}

@Composable
private fun PdfPageItem(
    renderer: PdfPageRenderer,
    cache: PageBitmapCache,
    pdfPage: Int,
    widthPx: Int,
    outlined: Boolean,
    accent: Color,
    onLongPress: () -> Unit,
    onDoubleTap: () -> Unit,
) {
    // The page's shape first, so the list does not jump when the picture arrives.
    val size by produceState<Pair<Int, Int>?>(null, renderer, pdfPage) {
        value = withContext(Dispatchers.IO) { runCatching { renderer.pageSize(pdfPage) }.getOrNull() }
    }
    val bitmap by produceState(cache.get(pdfPage), renderer, pdfPage, widthPx) {
        if (value == null || value?.width != widthPx) {
            value =
                withContext(Dispatchers.IO) {
                    runCatching { renderer.renderToWidth(pdfPage, widthPx) }.getOrNull()?.also { cache.put(pdfPage, it) }
                }
        }
    }
    val shape = size?.let { it.first.toFloat() / it.second } ?: A4_RATIO
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(shape)
            .background(Color.White)
            .then(if (outlined) Modifier.border(3.dp, accent) else Modifier)
            .pointerInput(pdfPage) {
                detectTapGestures(onLongPress = { onLongPress() }, onDoubleTap = { onDoubleTap() })
            },
    ) {
        bitmap?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = "Trang ${pdfPage + 1}",
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private val PAGE_MARGIN = 6.dp
private const val A4_RATIO = 0.707f

/** Share of the page being read that must be on screen for the view to stay where it is. */
private const val MIN_SHOWN = 0.6f
