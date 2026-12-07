package app.sachnoi.feature.library

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.sachnoi.core.data.BookGenres
import app.sachnoi.core.data.ai.FolderSuggestions
import app.sachnoi.core.designsystem.BookCover
import app.sachnoi.core.designsystem.SachNoiColors
import app.sachnoi.core.model.CoverChoice
import app.sachnoi.core.model.LibraryBook

/**
 * "Sửa thông tin sách": title, authors, and which cover to show (the book's own, the app's default
 * with the title written on it, or a picture from the phone).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditBookSheet(
    book: LibraryBook,
    onSave: (title: String, authors: List<String>, genres: List<String>) -> Unit,
    onCover: (CoverChoice) -> Unit,
    onPickCover: (Uri) -> Unit,
    onClose: () -> Unit,
) {
    var title by rememberSaveable(book.id) { mutableStateOf(book.title) }
    var authors by rememberSaveable(book.id) { mutableStateOf(book.authors.joinToString(", ")) }
    var genreText by rememberSaveable(book.id) { mutableStateOf(book.genres.joinToString(", ")) }
    val genres = BookGenres.parse(genreText)
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            uri?.let(onPickCover)
        }
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 16.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Sửa thông tin sách", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(title, { title = it }, label = { Text("Tên sách") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            authors,
            { authors = it },
            label = { Text("Tác giả (cách nhau bằng dấu phẩy)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            genreText,
            { genreText = it },
            label = { Text("Thể loại (có thể nhiều, cách nhau bằng dấu phẩy)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FolderSuggestions.GENRES.forEach { g ->
                val on = genres.any { it.equals(g, ignoreCase = true) }
                FilterChip(
                    selected = on,
                    onClick = {
                        // Tapping a genre adds it to the list; tapping it again takes it out.
                        genreText = (if (on) genres.filterNot { it.equals(g, ignoreCase = true) } else genres + g).joinToString(", ")
                    },
                    label = { Text(g) },
                )
            }
        }
        Text("Ảnh bìa", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CoverOption(
                label = if (book.ownCoverPath != null) "Bìa của sách" else "Không có bìa riêng",
                selected = book.coverChoice == CoverChoice.BOOK,
                enabled = book.ownCoverPath != null,
                modifier = Modifier.weight(1f),
                onClick = { onCover(CoverChoice.BOOK) },
            ) {
                BookCover(
                    book.ownCoverPath,
                    title,
                    Modifier.fillMaxWidth().aspectRatio(2f / 3f),
                    author = authors,
                    maxPx = 300,
                )
            }
            CoverOption(
                label = "Bìa của app",
                selected = book.coverChoice == CoverChoice.APP,
                modifier = Modifier.weight(1f),
                onClick = { onCover(CoverChoice.APP) },
            ) { BookCover(null, title, Modifier.fillMaxWidth().aspectRatio(2f / 3f), author = authors, maxPx = 300) }
            CoverOption(
                label = if (book.customCoverPath != null) "Ảnh bạn chọn" else "Chọn ảnh…",
                selected = book.coverChoice == CoverChoice.CUSTOM,
                modifier = Modifier.weight(1f),
                onClick = {
                    if (book.customCoverPath != null && book.coverChoice != CoverChoice.CUSTOM) {
                        onCover(CoverChoice.CUSTOM)
                    } else {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                },
            ) {
                if (book.customCoverPath != null) {
                    BookCover(book.customCoverPath, title, Modifier.fillMaxWidth().aspectRatio(2f / 3f), maxPx = 300)
                } else {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.AddPhotoAlternate,
                            null,
                            tint = SachNoiColors.Accent,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
            }
        }
        if (book.customCoverPath != null) {
            TextButton(
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            ) {
                Text("Chọn ảnh khác…")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
            TextButton(onClick = onClose) { Text("Huỷ") }
            Button(
                onClick = { onSave(title, authors.split(',', ';', '\n'), genres) },
                enabled = title.isNotBlank(),
            ) { Text("Lưu") }
        }
    }
}

@Composable
private fun CoverOption(
    label: String,
    selected: Boolean,
    modifier: Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
    preview: @Composable () -> Unit,
) {
    Column(
        modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box {
            Box(
                Modifier.border(
                    if (selected) 2.5.dp else 0.dp,
                    if (selected) SachNoiColors.Accent else Color.Transparent,
                    RoundedCornerShape(8.dp),
                ),
            ) { preview() }
            if (selected) {
                Icon(
                    Icons.Filled.CheckCircle,
                    null,
                    tint = SachNoiColors.Accent,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp),
                )
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(96.dp).height(32.dp),
        )
    }
}
