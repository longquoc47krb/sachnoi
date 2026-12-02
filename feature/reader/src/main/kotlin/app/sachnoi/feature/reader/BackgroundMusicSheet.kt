package app.sachnoi.feature.reader

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeDown
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import app.sachnoi.core.data.BackgroundMusicPrefs
import app.sachnoi.core.data.BackgroundMusicSettings
import app.sachnoi.feature.player.music.BackgroundMusic
import app.sachnoi.feature.player.music.MusicStatus
import app.sachnoi.feature.player.music.SuggestedMusic
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Checking a pasted link: null when idle. */
data class LinkCheck(
    val busy: Boolean = false,
    val error: String? = null,
)

@androidx.annotation.OptIn(UnstableApi::class)
@HiltViewModel
class BackgroundMusicViewModel
    @Inject
    constructor(
        private val settings: BackgroundMusicSettings,
        private val music: BackgroundMusic,
    ) : ViewModel() {
        val prefs: StateFlow<BackgroundMusicPrefs> =
            settings.prefs.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), BackgroundMusicPrefs())
        val status: StateFlow<MusicStatus> = music.status

        private val _check = MutableStateFlow(LinkCheck())
        val check: StateFlow<LinkCheck> = _check.asStateFlow()

        /** Saves [link] (turning the music on) and opens it to show its title or what is wrong. */
        fun submit(link: String) {
            val trimmed = link.trim()
            if (!BackgroundMusic.isYoutubeLink(trimmed)) {
                _check.value = LinkCheck(error = "Đây không phải link video YouTube.")
                return
            }
            _check.value = LinkCheck(busy = true)
            viewModelScope.launch {
                settings.setLink(trimmed)
                _check.value =
                    try {
                        settings.setTitle(trimmed, music.lookUp(trimmed))
                        LinkCheck()
                    } catch (e: Exception) {
                        LinkCheck(error = e.message ?: "Không mở được link này.")
                    }
            }
        }

        fun setEnabled(enabled: Boolean) = viewModelScope.launch { settings.setEnabled(enabled) }

        fun setVolume(volume: Float) = viewModelScope.launch { settings.setVolume(volume) }

        fun clear() {
            _check.value = LinkCheck()
            viewModelScope.launch { settings.clear() }
        }

        private companion object {
            const val STOP_MS = 5_000L
        }
    }

/** "Nhạc nền": paste a YouTube link, turn it on or off, set how loud it is under the voice. */
@Composable
fun BackgroundMusicSheet(viewModel: BackgroundMusicViewModel = hiltViewModel()) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val check by viewModel.check.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var link by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(prefs.link) { if (link.isBlank()) link = prefs.link }
    val changed = link.isNotBlank() && link.trim() != prefs.link

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.MusicNote, null, tint = colors.primary)
            Spacer(Modifier.width(8.dp))
            Text("Nhạc nền", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Switch(
                checked = prefs.enabled,
                enabled = prefs.link.isNotBlank(),
                onCheckedChange = { viewModel.setEnabled(it) },
            )
        }
        Text(
            "Chọn nhạc gợi ý hoặc dán link YouTube; nhạc phát lặp lại, nhỏ dưới giọng đọc, chỉ khi đang nghe sách.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        Text("Nhạc gợi ý (không bản quyền)", style = MaterialTheme.typography.labelLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SuggestedMusic.tracks.forEach { track ->
                FilterChip(
                    selected = prefs.link == track.url,
                    onClick = {
                        link = track.url
                        viewModel.submit(track.url)
                    },
                    label = { Text(track.name) },
                )
            }
        }
        SuggestedMusic.of(prefs.link)?.let {
            Text(it.description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Text(SuggestedMusic.CREDIT, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
        OutlinedTextField(
            value = link,
            onValueChange = { link = it },
            label = { Text("Link YouTube") },
            placeholder = { Text("https://youtu.be/…") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (changed) viewModel.submit(link) }),
            trailingIcon = {
                IconButton(onClick = {
                    clipboardText(context)?.let {
                        link = it
                        viewModel.submit(it)
                    }
                }) { Icon(Icons.Outlined.ContentPaste, "Dán") }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            val busy = check.busy || status.loading
            if (busy) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            val error = check.error ?: status.error
            Text(
                when {
                    error != null -> error
                    check.busy -> "Đang mở link…"
                    status.loading -> "Đang tải nhạc…"
                    prefs.title.isNotBlank() -> (if (status.playing) "♪ Đang phát: " else "♪ ") + prefs.title
                    else -> ""
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (error != null) colors.error else colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (changed) {
                TextButton(onClick = { viewModel.submit(link) }, enabled = !check.busy) { Text("Lưu") }
            } else if (prefs.link.isNotBlank()) {
                TextButton(onClick = {
                    link = ""
                    viewModel.clear()
                }) { Text("Bỏ link") }
            }
        }
        Text("Âm lượng nhạc", style = MaterialTheme.typography.labelLarge)
        var volume by remember(prefs.volume) { mutableStateOf(prefs.volume) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Outlined.VolumeDown, null, tint = colors.onSurfaceVariant)
            Slider(
                value = volume,
                onValueChange = { volume = it },
                onValueChangeFinished = { viewModel.setVolume(volume) },
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            Text("${(volume * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun clipboardText(context: Context): String? =
    context
        .getSystemService(ClipboardManager::class.java)
        ?.primaryClip
        ?.takeIf { it.itemCount > 0 }
        ?.getItemAt(0)
        ?.coerceToText(context)
        ?.toString()
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
