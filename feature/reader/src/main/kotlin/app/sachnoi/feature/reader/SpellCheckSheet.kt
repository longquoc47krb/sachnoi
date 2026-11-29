package app.sachnoi.feature.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.sachnoi.core.data.ai.OpenRouterClient
import app.sachnoi.core.data.spellcheck.SpellFix
import app.sachnoi.core.data.spellcheck.SpellFixes

/**
 * AI spelling check (OpenRouter) of the current chapter: set the API key, run the check, then review each
 * suggestion (letters or numbers) and apply only the accepted ones.
 */
@Composable
internal fun SpellCheckSheet(
    spell: SpellCheckState,
    viewModel: ReaderViewModel,
    onClose: () -> Unit,
) {
    var editingKey by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Soát chính tả (AI)", style = MaterialTheme.typography.titleMedium)
        Text(
            "Gửi chữ của chương này tới model AI qua OpenRouter để tìm lỗi chính tả, lỗi dấu và lỗi số " +
                "(thường gặp ở sách scan). Đây là chức năng duy nhất cần mạng và gửi nội dung sách ra ngoài. " +
                "Không có gì bị sửa cho tới khi bạn chấp nhận.",
            style = MaterialTheme.typography.bodySmall,
        )
        when {
            !spell.configured || editingKey ->
                AiKeyForm(spell.configured, spell.model, spell.freeModels, onSave = { key, model ->
                    viewModel.saveAiSettings(key, model)
                    editingKey = false
                }, onCancel = if (spell.configured) ({ editingKey = false }) else null)
            spell.running -> {
                LinearProgressIndicator(progress = { spell.progress }, modifier = Modifier.fillMaxWidth())
                Text(
                    "Đang kiểm tra… ${(spell.progress * 100).toInt()}% (model bận thì app tự chờ, thử lại hoặc đổi model miễn phí khác)",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = viewModel::cancelSpellCheck) { Text("Dừng") }
            }
            spell.fixes != null -> FixList(spell, viewModel)
            else -> {
                spell.applied?.let {
                    Text(
                        "Đã sửa $it lỗi. Muốn bỏ thì vào ⋮ › Sửa chữ chương này › Khôi phục chữ gốc.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = viewModel::startSpellCheck) {
                        Text(
                            if (spell.applied !=
                                null
                            ) {
                                "Kiểm tra lại"
                            } else {
                                "Kiểm tra chương này"
                            },
                        )
                    }
                    TextButton(onClick = { editingKey = true }) { Text("Khoá API / model") }
                }
            }
        }
        spell.note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        spell.error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) { Text("Đóng") }
    }
}

/** OpenRouter key and a free model, shared by the spelling check and the book dictionary. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiKeyForm(
    configured: Boolean,
    currentModel: String,
    freeModels: List<String>,
    onSave: (String, String) -> Unit,
    onCancel: (() -> Unit)?,
) {
    var key by rememberSaveable { mutableStateOf("") }
    var model by rememberSaveable { mutableStateOf(currentModel) }
    Text(
        "Tạo khoá API tại openrouter.ai/keys (đăng ký miễn phí) rồi dán vào đây. Khoá chỉ lưu trên máy này. " +
            "App chỉ dùng các model miễn phí của OpenRouter (đuôi “:free”).",
        style = MaterialTheme.typography.bodySmall,
    )
    OutlinedTextField(
        value = key,
        onValueChange = { key = it },
        label = { Text(if (configured) "Khoá API mới (để trống: giữ khoá cũ)" else "Khoá API OpenRouter") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
    )
    Text("Model miễn phí", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        freeModels.forEach { m ->
            FilterChip(
                selected = m == model,
                onClick = { model = m },
                label = {
                    Text(
                        m.removeSuffix(OpenRouterClient.FREE_SUFFIX),
                        style = MaterialTheme.typography.labelSmall,
                    )
                },
            )
        }
    }
    OutlinedTextField(
        value = model,
        onValueChange = { model = it.trim() },
        label = { Text("Hoặc nhập tên model “…:free”") },
        singleLine = true,
        isError = !OpenRouterClient.isFree(model),
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { onSave(key, model) },
            enabled = (key.isNotBlank() || configured) && OpenRouterClient.isFree(model),
        ) { Text("Lưu") }
        onCancel?.let { TextButton(onClick = it) { Text("Huỷ") } }
    }
}

@Composable
private fun FixList(
    spell: SpellCheckState,
    viewModel: ReaderViewModel,
) {
    val fixes = spell.fixes.orEmpty()
    if (fixes.isEmpty()) {
        Text("Không thấy lỗi nào trong chương này.", style = MaterialTheme.typography.bodyMedium)
        Button(onClick = viewModel::startSpellCheck) { Text("Kiểm tra lại") }
        return
    }
    val letters = fixes.count { it.kind == app.sachnoi.core.data.spellcheck.SpellFixKind.TEXT }
    Text(
        "Tìm thấy ${fixes.size} lỗi ($letters lỗi chữ, ${fixes.size - letters} lỗi số). Bỏ chọn những gợi ý bạn không muốn sửa.",
        style = MaterialTheme.typography.bodyMedium,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { viewModel.selectAllFixes(true) }) { Text("Chọn hết") }
        TextButton(onClick = { viewModel.selectAllFixes(false) }) { Text("Bỏ chọn hết") }
    }
    LazyColumn(Modifier.heightIn(max = 420.dp)) {
        itemsIndexed(fixes) { i, fix ->
            FixRow(
                fix,
                spell.paragraphs.getOrNull(fix.paragraph).orEmpty(),
                i in spell.selected,
            ) { viewModel.toggleFix(i) }
            HorizontalDivider()
        }
    }
    Button(onClick = viewModel::applyFixes, enabled = spell.selected.isNotEmpty()) {
        Text("Áp dụng ${spell.selected.size} sửa đổi")
    }
}

@Composable
private fun FixRow(
    fix: SpellFix,
    paragraph: String,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    val (before, original, after) = SpellFixes.context(paragraph, fix.original)
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        Column(Modifier.weight(1f)) {
            Text(
                buildAnnotatedString {
                    append(before)
                    withStyle(
                        SpanStyle(color = MaterialTheme.colorScheme.error, textDecoration = TextDecoration.LineThrough),
                    ) {
                        append(original)
                    }
                    append(" ")
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)) {
                        append(fix.corrected)
                    }
                    append(after)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "${fix.kind.label} · đoạn ${fix.paragraph + 1}" +
                    if (fix.reason.isNotBlank()) " · ${fix.reason}" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
