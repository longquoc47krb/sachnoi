package app.sachnoi.feature.reader.quote

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.FormatAlignRight
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import app.sachnoi.core.model.QuoteAlign
import app.sachnoi.core.model.QuoteAspect
import app.sachnoi.core.model.QuoteFont
import app.sachnoi.core.model.QuoteStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * A quote being made or edited. [sentences] (with [first]..[last]) lets the editor widen the passage
 * by neighbouring sentences; it is null when an old quote is edited away from its book.
 */
data class QuoteDraft(
    val id: String?,
    val bookId: String,
    val source: QuoteSource,
    val chapterIndex: Int,
    val sentenceIndex: Int,
    val text: String,
    val templateId: String,
    val style: QuoteStyle,
    val collection: String = "",
    val favorite: Boolean = false,
    val createdAtMillis: Long = 0L,
    val sentences: List<String>? = null,
    val first: Int = sentenceIndex,
    val last: Int = sentenceIndex,
)

private val TABS = listOf("Nội dung", "Chữ", "Nền", "Thông tin", "Khung")

/** The quote editor: live card on top, controls below, then save / share / copy. */
@Composable
fun QuoteEditor(
    initial: QuoteDraft,
    onSave: (QuoteDraft) -> Unit,
    onClose: () -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val template = QuoteTemplates.byId(draft.templateId)
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Đóng") }
                    Text(
                        if (initial.id == null) "Tạo trích dẫn" else "Sửa trích dẫn",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Preview(draft, template, layer)
                    TemplateRow(draft.templateId) { draft = draft.copy(templateId = it) }
                    ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
                        TABS.forEachIndexed { i, name ->
                            Tab(selected = tab == i, onClick = { tab = i }, text = { Text(name) })
                        }
                    }
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (tab) {
                            0 -> ContentTab(draft, initial) { draft = it }
                            1 -> TextTab(draft, template) { draft = draft.copy(style = it) }
                            2 -> BackgroundTab(draft, template) { draft = draft.copy(style = it) }
                            3 -> InfoTab(draft) { draft = draft.copy(style = it) }
                            else -> LayoutTab(draft) { draft = draft.copy(style = it) }
                        }
                    }
                }
                Actions(
                    onSave = {
                        onSave(draft)
                        Toast.makeText(context, "Đã lưu vào thư viện trích dẫn", Toast.LENGTH_SHORT).show()
                    },
                    onShare = {
                        scope.launch {
                            runCatching { shareImage(context, layer, draft) }.onFailure {
                                Toast.makeText(context, "Không tạo được ảnh: ${it.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onCopy = {
                        val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clip.setPrimaryClip(ClipData.newPlainText("Trích dẫn", draft.text))
                        Toast.makeText(context, "Đã sao chép nội dung", Toast.LENGTH_SHORT).show()
                    },
                    canSave = draft.text.isNotBlank(),
                )
            }
        }
    }
}

/** The live card, at most as tall as 440 dp so even 9:16 fits above the controls. */
@Composable
private fun Preview(
    draft: QuoteDraft,
    template: QuoteTemplate,
    layer: GraphicsLayer,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        val width = minOf(maxWidth - 32.dp, 440.dp * draft.style.aspect.ratio, 420.dp)
        QuoteCard(
            text = draft.text,
            template = template,
            style = draft.style,
            source = draft.source,
            modifier =
                Modifier
                    .width(width)
                    .clip(RoundedCornerShape(14.dp))
                    .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), RoundedCornerShape(14.dp))
                    .semantics { contentDescription = "Xem trước thẻ trích dẫn" }
                    .drawWithContent {
                        layer.record { this@drawWithContent.drawContent() }
                        drawLayer(layer)
                    },
        )
    }
}

@Composable
private fun TemplateRow(
    selected: String,
    onSelect: (String) -> Unit,
) {
    LazyRow(
        contentPadding =
            androidx.compose.foundation.layout
                .PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(QuoteTemplates.all, key = { it.id }) { t ->
            val on = t.id == selected
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.width(68.dp).clickable { onSelect(t.id) },
            ) {
                Box(
                    Modifier
                        .size(width = 64.dp, height = 78.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(t.background)
                        .border(
                            BorderStroke(
                                if (on) 2.5.dp else 1.dp,
                                if (on) MaterialTheme.colorScheme.primary else Color(0x33000000),
                            ),
                            RoundedCornerShape(10.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Aa", style = TextStyle(color = t.text, fontFamily = t.font.family(), fontSize = 22.sp))
                }
                Text(
                    t.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ContentTab(
    draft: QuoteDraft,
    initial: QuoteDraft,
    onChange: (QuoteDraft) -> Unit,
) {
    OutlinedTextField(
        value = draft.text,
        onValueChange = { onChange(draft.copy(text = it)) },
        label = { Text("Nội dung trích dẫn") },
        minLines = 3,
        maxLines = 8,
        modifier = Modifier.fillMaxWidth(),
    )
    val s = draft.sentences
    if (s != null) {
        fun widen(
            first: Int,
            last: Int,
        ) = onChange(
            draft.copy(
                first = first,
                last = last,
                sentenceIndex = first,
                text = s.subList(first, last + 1).joinToString(" "),
            ),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { widen(draft.first - 1, draft.last) },
                enabled = draft.first > 0,
            ) { Text("+ câu trước") }
            OutlinedButton(
                onClick = { widen(draft.first, draft.last + 1) },
                enabled = draft.last < s.lastIndex,
            ) { Text("+ câu sau") }
            TextButton(onClick = { widen(initial.first, initial.last) }) { Text("Đoạn gốc") }
        }
        Text(
            "Sửa chữ chỉ đổi thẻ trích dẫn; chữ trong sách không bị thay đổi.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TextTab(
    draft: QuoteDraft,
    template: QuoteTemplate,
    onChange: (QuoteStyle) -> Unit,
) {
    val style = draft.style
    val font = style.fontFamily ?: template.font
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    ) {
        QuoteFont.entries.forEach { f ->
            FilterChip(
                selected = font == f,
                onClick = { onChange(style.copy(fontFamily = f)) },
                label = { Text(f.label, fontFamily = f.family()) },
            )
        }
    }
    LabeledSlider("Cỡ chữ tối đa ${style.fontSizeSp.toInt()} sp", style.fontSizeSp, 14f..48f) {
        onChange(style.copy(fontSizeSp = it))
    }
    LabeledSlider("Giãn dòng ${"%.2f".format(style.lineSpacing)}", style.lineSpacing, 1.0f..2.2f) {
        onChange(style.copy(lineSpacing = it))
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        IconToggleButton(checked = style.bold, onCheckedChange = { onChange(style.copy(bold = it)) }) {
            Icon(Icons.Filled.FormatBold, "Đậm", tint = toggleTint(style.bold))
        }
        val italic = style.italic ?: template.italic
        IconToggleButton(checked = italic, onCheckedChange = { onChange(style.copy(italic = it)) }) {
            Icon(Icons.Filled.FormatItalic, "Nghiêng", tint = toggleTint(italic))
        }
        Spacer(Modifier.width(12.dp))
        listOf(
            QuoteAlign.LEFT to (Icons.AutoMirrored.Filled.FormatAlignLeft to "Căn trái"),
            QuoteAlign.CENTER to (Icons.Filled.FormatAlignCenter to "Căn giữa"),
            QuoteAlign.RIGHT to (Icons.Filled.FormatAlignRight to "Căn phải"),
        ).forEach { (a, iconAndLabel) ->
            IconToggleButton(checked = style.align == a, onCheckedChange = { onChange(style.copy(align = a)) }) {
                Icon(iconAndLabel.first, iconAndLabel.second, tint = toggleTint(style.align == a))
            }
        }
    }
}

@Composable
private fun toggleTint(on: Boolean) =
    if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant

@Composable
private fun BackgroundTab(
    draft: QuoteDraft,
    template: QuoteTemplate,
    onChange: (QuoteStyle) -> Unit,
) {
    val style = draft.style
    val current = style.backgroundArgb?.let { Color(it.toInt()) } ?: template.background
    Text("Màu có sẵn", style = MaterialTheme.typography.labelLarge)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Swatch(
                template.background,
                style.backgroundArgb == null,
                "Màu của mẫu",
            ) { onChange(style.copy(backgroundArgb = null)) }
        }
        items(QuoteTemplates.presetBackgrounds) { c ->
            Swatch(
                c,
                style.backgroundArgb == c.toArgbLong(),
                "Màu nền",
            ) { onChange(style.copy(backgroundArgb = c.toArgbLong())) }
        }
    }
    Text("Màu tuỳ chọn", style = MaterialTheme.typography.labelLarge)
    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(current.toArgbInt(), it) }

    fun pick(
        h: Float = hsv[0],
        s: Float = hsv[1],
        v: Float = hsv[2],
    ) = onChange(
        style.copy(backgroundArgb = Color(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v))).toArgbLong()),
    )
    LabeledSlider("Sắc độ", hsv[0], 0f..359f) { pick(h = it) }
    LabeledSlider("Độ đậm màu", hsv[1], 0f..1f) { pick(s = it) }
    LabeledSlider("Độ sáng", hsv[2], 0f..1f) { pick(v = it) }
}

@Composable
private fun Swatch(
    color: Color,
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(color)
            .border(
                BorderStroke(
                    if (selected) 3.dp else 1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else Color(0x44000000),
                ),
                CircleShape,
            ).semantics { contentDescription = label }
            .clickable(onClick = onClick),
    )
}

@Composable
private fun InfoTab(
    draft: QuoteDraft,
    onChange: (QuoteStyle) -> Unit,
) {
    val s = draft.style
    SwitchRow("Tên sách", s.showTitle) { onChange(s.copy(showTitle = it)) }
    SwitchRow("Tác giả", s.showAuthor) { onChange(s.copy(showAuthor = it)) }
    SwitchRow("Tên chương", s.showChapter) { onChange(s.copy(showChapter = it)) }
    SwitchRow("Dấu “Sách Nói by LongQ”", s.showBranding) { onChange(s.copy(showBranding = it)) }
}

@Composable
private fun LayoutTab(
    draft: QuoteDraft,
    onChange: (QuoteStyle) -> Unit,
) {
    Text("Tỉ lệ khung", style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QuoteAspect.entries.forEach { a ->
            FilterChip(
                selected = draft.style.aspect == a,
                onClick = { onChange(draft.style.copy(aspect = a)) },
                label = { Text(a.label) },
            )
        }
    }
    Text(
        "1:1 cho bài đăng vuông, 4:5 cho ảnh dọc, 9:16 cho story.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Slider(value = value.coerceIn(range), onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun Actions(
    onSave: () -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    canSave: Boolean,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(onClick = onSave, enabled = canSave, modifier = Modifier.weight(1f)) { Text("Lưu vào thư viện") }
        OutlinedButton(onClick = onShare, enabled = canSave) { Text("Chia sẻ") }
        IconButton(onClick = onCopy, enabled = canSave) { Icon(Icons.Filled.ContentCopy, "Sao chép nội dung") }
    }
}

private fun Color.toArgbInt(): Int =
    android.graphics.Color.argb(
        (alpha * 255).toInt(),
        (red * 255).toInt(),
        (
            green *
                255
        ).toInt(),
        (blue * 255).toInt(),
    )

private fun Color.toArgbLong(): Long = toArgbInt().toLong()

/** Draws the card to a PNG in the cache and opens the system share sheet for it. */
private suspend fun shareImage(
    context: Context,
    layer: GraphicsLayer,
    draft: QuoteDraft,
) {
    val bitmap = layer.toImageBitmap().asAndroidBitmap()
    val uri =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "quotes").apply { mkdirs() }
            // Older cards are not kept: the share sheet has copied what it needs by the next share.
            dir.listFiles()?.forEach { it.delete() }
            val file = File(dir, "trich-dan-${System.currentTimeMillis()}.png")
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            FileProvider.getUriForFile(context, "${context.packageName}.quotes", file)
        }
    val send =
        Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, "“${draft.text}”")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Chia sẻ trích dẫn").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
