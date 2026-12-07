package app.sachnoi.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sachnoi.core.model.LibraryBook

/**
 * "Phân loại bằng AI": waiting for the AI, why it failed, or the collections it proposes, which the
 * reader can untick, rename and trim before accepting. Nothing exists until "Tạo".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiFolderSheet(
    panel: AiFolders,
    books: Map<String, LibraryBook>,
    onToggle: (Int) -> Unit,
    onRename: (Int, String) -> Unit,
    onDropBook: (Int, String) -> Unit,
    onApply: () -> Unit,
    onRetry: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Phân loại bằng AI", style = MaterialTheme.typography.titleLarge)
            when (panel) {
                is AiFolders.Asking -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        Text("AI đang xếp ${panel.books} cuốn chưa có thư mục…")
                    }
                    TextButton(onClick = onDismiss) { Text("Huỷ") }
                }
                is AiFolders.Failed -> {
                    Text(panel.message, color = MaterialTheme.colorScheme.error)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (panel.needsKey) {
                            Button(onClick = onOpenAiSettings) { Text("Mở cài đặt AI") }
                        } else {
                            Button(onClick = onRetry) { Text("Thử lại") }
                        }
                        TextButton(onClick = onDismiss) { Text("Đóng") }
                    }
                }
                is AiFolders.Proposal -> {
                    val chosen = panel.collections.count { it.checked && it.bookIds.isNotEmpty() }
                    Text(
                        "Bỏ tích nhóm không muốn, sửa tên hoặc bỏ từng sách. Sách vẫn ở nguyên trong thư viện; chỉ tạo thư mục, thêm sách vào và thêm thể loại cho các sách (sách có thể có nhiều thể loại).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        itemsIndexed(panel.collections) { index, c ->
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(c.checked, { onToggle(index) })
                                    OutlinedTextField(
                                        c.name,
                                        { onRename(index, it) },
                                        singleLine = true,
                                        label = { Text(if (c.existingId != null) "Thư mục có sẵn · ${c.bookIds.size} sách thêm vào" else "Thư mục mới · ${c.bookIds.size} sách") },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (c.checked) {
                                    c.bookIds.forEach { id ->
                                        Row(Modifier.fillMaxWidth().padding(start = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                books[id]?.title ?: id,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.bodyMedium,
                                                modifier = Modifier.weight(1f),
                                            )
                                            IconButton(onClick = { onDropBook(index, id) }, Modifier.size(32.dp)) {
                                                Icon(Icons.Filled.Close, "Bỏ sách này khỏi nhóm", Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (panel.remaining > 0) {
                        Text(
                            "Còn ${panel.remaining} cuốn chưa xếp; chạy lại sau khi tạo để AI xếp tiếp.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onApply, enabled = chosen > 0) { Text("Tạo $chosen thư mục") }
                        TextButton(onClick = onDismiss) { Text("Huỷ") }
                    }
                }
            }
        }
    }
}
