package app.sachnoi.feature.reader.export

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.sachnoi.core.data.LibraryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BookExportState(
    val title: String = "",
    /** Null until read. */
    val status: ProcessingStatus? = null,
    val ocrRunning: Boolean = false,
    val running: ExportFormat? = null,
    val done: Int = 0,
    val total: Int = 0,
    val saved: Saved? = null,
    val error: String? = null,
) {
    data class Saved(
        val uri: Uri,
        val format: ExportFormat,
        val result: ExportResult,
    )
}

/** The "Xuất sách" sheet of the reader (see [BookExporter]); lives as long as the reader screen. */
@HiltViewModel
class BookExportViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val exporter: BookExporter,
        library: LibraryRepository,
        savedState: SavedStateHandle,
    ) : ViewModel() {
        private val bookId: String = checkNotNull(savedState["bookId"]) { "bookId missing" }
        private val _state = MutableStateFlow(BookExportState())
        val state: StateFlow<BookExportState> = _state.asStateFlow()
        private var job: Job? = null

        init {
            viewModelScope.launch {
                val title = library.book(bookId)?.title.orEmpty()
                _state.update { it.copy(title = title) }
            }
        }

        /** Reads again how the text was produced (the sheet may open after an OCR or a spelling check). */
        fun refresh() {
            viewModelScope.launch {
                val status = runCatching { exporter.status(bookId) }.getOrNull()
                val ocr = runCatching { exporter.ocrRunning(bookId) }.getOrDefault(false)
                _state.update { it.copy(status = status, ocrRunning = ocr) }
            }
        }

        fun fileName(format: ExportFormat) = ExportFileName.of(_state.value.title, format)

        fun export(
            format: ExportFormat,
            target: Uri,
        ) {
            if (job?.isActive == true) return
            _state.update { it.copy(running = format, done = 0, total = 0, saved = null, error = null) }
            job =
                viewModelScope.launch {
                    try {
                        val result =
                            exporter.export(bookId, format, target) { done, total ->
                                _state.update { it.copy(done = done, total = total) }
                            }
                        _state.update { it.copy(saved = BookExportState.Saved(target, format, result)) }
                        toast("Đã xuất sách ra file ${format.label}")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        _state.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
                        toast("Xuất sách không thành công")
                    } finally {
                        _state.update { it.copy(running = null) }
                    }
                }
        }

        fun cancel() {
            job?.cancel()
            _state.update { it.copy(running = null, error = "Đã hủy xuất sách.") }
        }

        private fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }

@Composable
fun BookExportSheet(viewModel: BookExportViewModel = hiltViewModel()) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) { viewModel.refresh() }
    var format by remember { mutableStateOf(ExportFormat.EPUB) }
    val launchers =
        ExportFormat.entries.associateWith { f ->
            rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(f.mimeType)) { uri ->
                if (uri != null) viewModel.export(f, uri)
            }
        }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Xuất sách", style = MaterialTheme.typography.titleLarge)

        Column(Modifier.selectableGroup()) {
            for (f in ExportFormat.entries) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = format == f,
                            enabled = s.running == null,
                            role = Role.RadioButton,
                            onClick = { format = f },
                        ).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = format == f, onClick = null, enabled = s.running == null)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text("${f.label} (.${f.extension})", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            f.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        s.status?.note?.let {
            Text("✦ $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        if (s.ocrRunning) {
            Text(
                "Sách đang được nhận dạng chữ (OCR). Hãy đợi xong rồi xuất, để file không thiếu trang.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        val running = s.running
        if (running != null) {
            val progress = if (s.total > 0) s.done.toFloat() / s.total else 0f
            Text(
                if (s.total > 0) "Đang xuất ${running.label}… chương ${s.done}/${s.total}" else "Đang chuẩn bị…",
                style = MaterialTheme.typography.bodyMedium,
            )
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = viewModel::cancel) { Text("Hủy") }
        } else {
            Button(
                onClick = { launchers.getValue(format).launch(viewModel.fileName(format)) },
                enabled = !s.ocrRunning && s.title.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Xuất file ${format.label}") }
        }

        s.saved?.let { saved ->
            val r = saved.result
            Text(
                buildString {
                    append("Đã lưu ${viewModel.fileName(saved.format)} (${r.chapters} chương).")
                    if (r.skipped > 0) append(" ${r.skipped} chương chưa có chữ nên không được xuất.")
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { share(context, saved) }) { Text("Chia sẻ") }
                OutlinedButton(onClick = { open(context, saved) }) { Text("Mở") }
            }
        }
        s.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    }
}

private fun share(
    context: Context,
    saved: BookExportState.Saved,
) {
    val send =
        Intent(Intent.ACTION_SEND)
            .setType(saved.format.mimeType)
            .putExtra(Intent.EXTRA_STREAM, saved.uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Chia sẻ sách").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun open(
    context: Context,
    saved: BookExportState.Saved,
) {
    val view =
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(saved.uri, saved.format.mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(view)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "Không có ứng dụng mở được file ${saved.format.label}", Toast.LENGTH_SHORT).show()
    }
}
