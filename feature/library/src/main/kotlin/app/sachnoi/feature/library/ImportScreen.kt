package app.sachnoi.feature.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sachnoi.core.data.ImportResult
import app.sachnoi.core.designsystem.SachNoiColors

/** Nhập sách: a big "choose files" target, the supported formats, then what happened to each file. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreen(
    onBack: () -> Unit,
    onOpenBook: (bookId: String) -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val picker =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenMultipleDocuments(),
        ) { uris -> viewModel.import(uris) }
    val pick = { picker.launch(viewModel.pickerMimeTypes) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Nhập sách") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            DropTarget(enabled = !state.importing, onClick = pick)
            Text(
                "Google Drive, Dropbox, OneDrive… hiện ngay trong bộ chọn file nếu máy có cài ứng dụng của chúng.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            if (state.importing) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Đang xử lý ${state.importDone + 1}/${state.importTotal}…",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    LinearProgressIndicator(
                        progress = { state.importDone.toFloat() / state.importTotal.coerceAtLeast(1) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Đọc tên sách, tác giả, ảnh bìa và mục lục từ file.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            state.importResults.forEach { ResultRow(it, onOpenBook) }
            WifiTransferSection(onOpenBook)
            ScanSection(onOpenBook)
            InfoBox()
        }
    }
}

@Composable
private fun DropTarget(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val accent = SachNoiColors.Accent
    Column(
        Modifier
            .fillMaxWidth()
            .height(190.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .drawBehind {
                drawRoundRect(
                    color = accent,
                    style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f))),
                    cornerRadius = CornerRadius(16.dp.toPx()),
                )
            }.clickable(enabled = enabled, onClick = onClick)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Filled.Folder, null, tint = accent, modifier = Modifier.size(52.dp))
        Text("Chọn file sách", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        Text(
            "(EPUB, PDF, MOBI, AZW3, DOCX, TXT, HTML)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun ResultRow(
    result: ImportResult,
    onOpenBook: (String) -> Unit,
) {
    val (icon, tint, note, bookId) =
        when (result) {
            is ImportResult.Added ->
                Quad(
                    Icons.Filled.CheckCircle,
                    SachNoiColors.Done,
                    "Đã thêm vào thư viện",
                    result.bookId,
                )
            is ImportResult.AlreadyInLibrary ->
                Quad(
                    Icons.AutoMirrored.Outlined.LibraryBooks,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    "Đã có trong thư viện",
                    result.bookId,
                )
            is ImportResult.Failed -> Quad(Icons.Filled.Error, MaterialTheme.colorScheme.error, result.reason, null)
        }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, tint = tint)
        Column(Modifier.weight(1f)) {
            Text(result.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
            Text(note, style = MaterialTheme.typography.bodySmall, color = tint)
        }
        if (bookId != null) TextButton(onClick = { onOpenBook(bookId) }) { Text("Mở") }
    }
}

private data class Quad<A, B, C, D>(
    val a: A,
    val b: B,
    val c: C,
    val d: D,
)

@Composable
private fun InfoBox() {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Outlined.Info, null, tint = MaterialTheme.colorScheme.primary)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "Định dạng hỗ trợ: EPUB, PDF (cả sách scan, qua OCR), MOBI/AZW/AZW3, Word DOCX, TXT, HTML.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Tên sách, tác giả và ảnh bìa lấy từ thông tin trong file; sách không có bìa dùng bìa mặc định. " +
                    "Sách được chép vào app, đọc được cả khi không có mạng. Sách có DRM không mở được.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
