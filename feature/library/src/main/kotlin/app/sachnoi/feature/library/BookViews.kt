package app.sachnoi.feature.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sachnoi.core.designsystem.BookCover
import app.sachnoi.core.designsystem.SachNoiColors
import app.sachnoi.core.model.LibraryBook
import app.sachnoi.core.model.ReadingStatus

/** Cover, title and reading status, as in the library grid. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BookTile(
    book: LibraryBook,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    preparing: Float? = null,
    showStatus: Boolean = true,
) {
    Column(
        modifier.clip(RoundedCornerShape(8.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BookCover(
            book.coverPath,
            book.title,
            Modifier.fillMaxWidth().aspectRatio(2f / 3f),
            author = book.authors.firstOrNull(),
        ) { CoverBadges(book) }
        Text(
            book.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        book.genres.takeIf { it.isNotEmpty() }?.let {
            Text(
                it.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            preparing != null ->
                Text(
                    "Đang chuẩn bị ${(preparing * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            showStatus -> StatusLine(book)
        }
    }
}

/** SCAN and favourite marks on a cover. */
@Composable
fun BoxScope.CoverBadges(book: LibraryBook) {
    if (book.scanned) ScanBadge(Modifier.align(Alignment.TopStart).padding(4.dp))
    if (book.favorite) {
        Icon(
            Icons.Filled.Favorite,
            "Yêu thích",
            tint = Color(0xFFE5484D),
            modifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.85f))
                    .padding(3.dp)
                    .size(12.dp),
        )
    }
}

/** "● Đang đọc 45%", "○ Chưa đọc", "✓ Hoàn thành". */
@Composable
fun StatusLine(
    book: LibraryBook,
    modifier: Modifier = Modifier,
) {
    val status = book.status
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        when (status) {
            ReadingStatus.FINISHED ->
                Icon(Icons.Filled.CheckCircle, null, tint = SachNoiColors.Done, modifier = Modifier.size(12.dp))
            ReadingStatus.READING ->
                Box(Modifier.size(8.dp).clip(CircleShape).background(SachNoiColors.Accent))
            ReadingStatus.UNREAD ->
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.outline),
                )
        }
        val text =
            if (status == ReadingStatus.READING) "${status.label} ${percent(book.progress ?: 0f)}" else status.label
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color =
                when (status) {
                    ReadingStatus.READING -> MaterialTheme.colorScheme.primary
                    ReadingStatus.FINISHED -> SachNoiColors.Done
                    ReadingStatus.UNREAD -> MaterialTheme.colorScheme.onSurfaceVariant
                },
        )
    }
}

/** Marks a scanned book (page images: its text comes from OCR, which may have mistakes). */
@Composable
fun ScanBadge(modifier: Modifier) {
    Text(
        "SCAN",
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = Color.White,
        modifier =
            modifier
                .clip(RoundedCornerShape(4.dp))
                .background(SachNoiColors.AccentDeep)
                .padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

/** "37%" ("<1%" just after starting). */
fun percent(progress: Float): String {
    val p = (progress * 100).toInt()
    return if (p == 0 && progress > 0f) "<1%" else "$p%"
}
