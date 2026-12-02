package app.sachnoi.feature.library

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sachnoi.core.data.FoundBook
import java.util.Locale

/**
 * Quét thư viện: looks for EPUB/PDF/MOBI files in the Download folder (or a folder the reader
 * picks) and adds the ones not seen before; "tự quét" does it when the app opens.
 */
@Composable
fun ScanSection(
    onOpenBook: (String) -> Unit,
    viewModel: ScanViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val s by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) viewModel.refreshAccess() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val folderPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            uri?.let(viewModel::useFolder)
        }
    val storagePermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.refreshAccess() }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Quét thư viện", style = MaterialTheme.typography.titleMedium)
        Text(
            "Tìm file EPUB, PDF, MOBI trong thư mục: ${settings.folderLabel}",
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { folderPicker.launch(null) }) { Text("Chọn thư mục khác") }
            if (settings.treeUri != null) TextButton(onClick = viewModel::useDownloads) { Text("Về Download") }
        }
        if (!s.hasAccess) {
            Text(
                "Cần cho phép app đọc file trong thư mục Download.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            Button(onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:${context.packageName}"),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                } else {
                    storagePermission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                }
            }) { Text("Cho phép truy cập file") }
        } else if (s.scanning) {
            Text("Đang quét… thấy ${s.foundSoFar} file", style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedButton(onClick = viewModel::stop) { Text("Dừng") }
        } else {
            Button(onClick = viewModel::scan) { Text("Quét ngay") }
        }
        s.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        s.books?.let { books ->
            if (books.isEmpty()) {
                Text("Không thấy file sách nào trong thư mục này.", style = MaterialTheme.typography.bodyMedium)
            } else {
                FoundList(books, s, viewModel)
            }
        }
        s.results.forEach { ResultRow(it, onOpenBook) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Tự quét khi mở app", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Tự thêm sách mới thấy trong thư mục này. Sách đã xoá khỏi thư viện không bị thêm lại.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                settings.lastSummary?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            Switch(checked = settings.auto, onCheckedChange = viewModel::setAuto)
        }
    }
}

@Composable
private fun FoundList(
    books: List<FoundBook>,
    s: ScanUiState,
    viewModel: ScanViewModel,
) {
    val fresh = books.count { it.isNew }
    Text(
        "Thấy ${books.size} file, $fresh file mới. Đã chọn ${s.selected.size}.",
        style = MaterialTheme.typography.bodyMedium,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { viewModel.selectAll(true) }) { Text("Chọn tất cả") }
        TextButton(onClick = { viewModel.selectAll(false) }) { Text("Bỏ chọn") }
    }
    LazyColumn(Modifier.heightIn(max = 360.dp)) {
        items(books, key = { it.key }) { b ->
            Row(
                Modifier.fillMaxWidth().clickable { viewModel.toggle(b.key) }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = b.key in s.selected, onCheckedChange = { viewModel.toggle(b.key) })
                Column(Modifier.weight(1f)) {
                    Text(b.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                    Text(
                        listOf(
                            megabytes(b.sizeBytes),
                            b.folder.ifBlank { null },
                            if (b.isNew) "Mới" else "Đã quét trước",
                        ).filterNotNull()
                            .joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color =
                            if (b.isNew) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                    )
                }
            }
        }
    }
    if (s.adding) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    } else {
        Button(onClick = viewModel::addSelected, enabled = s.selected.isNotEmpty()) {
            Text("Thêm ${s.selected.size} sách vào thư viện")
        }
    }
}

private fun megabytes(bytes: Long) = String.format(Locale.US, "%.1f MB", bytes / BYTES_PER_MB)

private const val BYTES_PER_MB = 1024.0 * 1024.0
