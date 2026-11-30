package app.sachnoi.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sachnoi.core.designsystem.BookCover
import app.sachnoi.core.designsystem.NightTheme
import app.sachnoi.core.designsystem.ProgressLine
import app.sachnoi.core.designsystem.SachNoiColors
import app.sachnoi.feature.player.SleepTimer

/** The listening screen: big cover, chapter progress, ±15/30 s, speed, sleep timer. Always dark. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    viewModel: NowPlayingViewModel,
    onClose: () -> Unit,
    onOpenText: (bookId: String) -> Unit,
    onOpenVoiceSettings: () -> Unit,
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    val musicViewModel: BackgroundMusicViewModel = hiltViewModel()
    val music by musicViewModel.prefs.collectAsStateWithLifecycle()
    var sheet by rememberSaveable { mutableStateOf(PlayerSheet.NONE) }
    NightTheme {
        val colors = MaterialTheme.colorScheme
        Column(
            Modifier
                .fillMaxSize()
                .background(colors.background)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onClose,
                ) { Icon(Icons.Filled.KeyboardArrowDown, "Thu nhỏ", modifier = Modifier.size(30.dp)) }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { sheet = PlayerSheet.CHAPTERS }, enabled = s.active) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, "Danh sách chương")
                }
            }
            if (!s.active) {
                Spacer(Modifier.weight(1f))
                Text("Chưa có sách nào đang nghe.", color = colors.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                return@Column
            }
            Spacer(Modifier.height(8.dp))
            BookCover(
                s.coverPath,
                s.title,
                Modifier.fillMaxWidth(COVER_WIDTH).aspectRatio(2f / 3f),
                author = s.author,
                corner = 14.dp,
                elevation = 12.dp,
                maxPx = 900,
            )
            Spacer(Modifier.height(24.dp))
            Text(
                s.title,
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (s.author.isNotBlank()) {
                Text(
                    s.author,
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Chương ${s.chapterIndex + 1} / ${s.chapterCount}" +
                    if (s.chapterTitle.isNotBlank()) " · ${s.chapterTitle}" else "",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            SeekBar(s, viewModel)
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SkipButton(Icons.Filled.Replay, "15", "Lùi 15 giây") { viewModel.skipSeconds(-SKIP_BACK_SECONDS) }
                Box(
                    Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable(onClick = viewModel::togglePlay),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (s.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        if (s.isPlaying) "Tạm dừng" else "Nghe",
                        tint = SachNoiColors.Night,
                        modifier = Modifier.size(40.dp),
                    )
                }
                SkipButton(Icons.Filled.Forward30, null, "Tới 30 giây") { viewModel.skipSeconds(SKIP_FORWARD_SECONDS) }
            }
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth()) {
                val item = Modifier.weight(1f)
                ActionItem(Icons.Outlined.Speed, "Tốc độ", "%.2gx".format(s.speed), item) { sheet = PlayerSheet.SPEED }
                ActionItem(Icons.Outlined.Timer, "Hẹn giờ", sleepLabel(s.sleep), item) { sheet = PlayerSheet.SLEEP }
                ActionItem(Icons.Outlined.MusicNote, "Nhạc nền", if (music.active) "bật" else "tắt", item) {
                    sheet = PlayerSheet.MUSIC
                }
                ActionItem(Icons.AutoMirrored.Filled.MenuBook, "Đọc chữ", "theo dõi", item) {
                    s.bookId?.let(onOpenText)
                }
                ActionItem(Icons.Outlined.Tune, "Giọng đọc", "cài đặt", item, onOpenVoiceSettings)
            }
            Spacer(Modifier.height(20.dp))
        }

        when (sheet) {
            PlayerSheet.SPEED ->
                ModalBottomSheet(
                    onDismissRequest = { sheet = PlayerSheet.NONE },
                    containerColor = SachNoiColors.NightCard,
                ) {
                    SpeedOptions(s.speed) {
                        viewModel.setSpeed(it)
                        sheet = PlayerSheet.NONE
                    }
                }
            PlayerSheet.SLEEP ->
                ModalBottomSheet(
                    onDismissRequest = { sheet = PlayerSheet.NONE },
                    containerColor = SachNoiColors.NightCard,
                ) {
                    SleepTimerOptions(s.sleep, onDismiss = { sheet = PlayerSheet.NONE }) {
                        viewModel.setSleepTimer(it)
                        sheet = PlayerSheet.NONE
                    }
                }
            PlayerSheet.CHAPTERS ->
                ModalBottomSheet(
                    onDismissRequest = { sheet = PlayerSheet.NONE },
                    containerColor = SachNoiColors.NightCard,
                ) {
                    ChapterList(s) {
                        viewModel.playChapter(it)
                        sheet = PlayerSheet.NONE
                    }
                }
            PlayerSheet.MUSIC ->
                ModalBottomSheet(
                    onDismissRequest = { sheet = PlayerSheet.NONE },
                    containerColor = SachNoiColors.NightCard,
                ) { BackgroundMusicSheet(musicViewModel) }
            PlayerSheet.NONE -> Unit
        }
    }
}

private enum class PlayerSheet { NONE, SPEED, SLEEP, CHAPTERS, MUSIC }

private const val COVER_WIDTH = 0.62f
private const val SKIP_BACK_SECONDS = 15
private const val SKIP_FORWARD_SECONDS = 30

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeekBar(
    s: NowPlayingState,
    viewModel: NowPlayingViewModel,
) {
    val fraction = if (s.totalSeconds > 0) s.elapsedSeconds.toFloat() / s.totalSeconds else 0f
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging ?: fraction
    Slider(
        value = shown,
        onValueChange = { dragging = it },
        onValueChangeFinished = {
            dragging?.let(viewModel::seekTo)
            dragging = null
        },
        colors =
            SliderDefaults.colors(
                thumbColor = SachNoiColors.Accent,
                activeTrackColor = SachNoiColors.Accent,
                inactiveTrackColor = SachNoiColors.NightLine,
            ),
        modifier = Modifier.fillMaxWidth(),
    )
    Row(Modifier.fillMaxWidth()) {
        Text(
            formatDuration((shown * s.totalSeconds).toInt()),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        Text(
            "~" + formatDuration(s.totalSeconds),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A round outlined skip button; [number] is drawn inside the arrow ("15"), Forward30 has its own. */
@Composable
private fun SkipButton(
    icon: ImageVector,
    number: String?,
    description: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(60.dp)
            .clip(CircleShape)
            .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, modifier = Modifier.size(34.dp))
        if (number !=
            null
        ) {
            Text(
                number,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

@Composable
private fun ActionItem(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        Text(
            value,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun sleepLabel(sleep: SleepTimer.State): String {
    val endsAt = sleep.endsAtMillis
    return when {
        sleep.atChapterEnd -> "hết chương"
        endsAt != null -> "còn ${((endsAt - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1)} phút"
        else -> "tắt"
    }
}

@Composable
private fun SpeedOptions(
    current: Float,
    onSelect: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Tốc độ đọc", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NowPlayingViewModel.SPEEDS.forEach { speed ->
                Pill("%.2gx".format(speed), selected = kotlin.math.abs(speed - current) < 0.01f, Modifier.weight(1f)) {
                    onSelect(speed)
                }
            }
        }
        Text(
            "Tốc độ này áp dụng cho sách đang nghe (sách có tốc độ riêng thì đổi tốc độ riêng).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Sleep timer as in the concept: a list of pills, Huỷ / Bắt đầu. */
@Composable
internal fun SleepTimerOptions(
    current: SleepTimer.State,
    onDismiss: () -> Unit,
    onStart: (minutes: Int) -> Unit,
) {
    var choice by rememberSaveable { mutableStateOf(DEFAULT_SLEEP_MINUTES) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Outlined.Timer, null, tint = SachNoiColors.Accent, modifier = Modifier.size(36.dp))
        Text("Hẹn giờ ngủ", style = MaterialTheme.typography.titleLarge)
        Text(
            if (current.active) "Đang hẹn: ${sleepLabel(current)}" else "Tự động dừng sau",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SLEEP_CHOICES.forEach { (minutes, label) ->
            Pill(label, selected = choice == minutes, Modifier.fillMaxWidth()) { choice = minutes }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Pill(if (current.active) "Tắt hẹn giờ" else "Huỷ", selected = false, Modifier.weight(1f)) {
                if (current.active) onStart(SleepTimer.OFF) else onDismiss()
            }
            Pill("Bắt đầu", selected = true, Modifier.weight(1f)) { onStart(choice) }
        }
    }
}

private const val DEFAULT_SLEEP_MINUTES = 30
private val SLEEP_CHOICES =
    listOf(
        15 to "15 phút",
        30 to "30 phút",
        45 to "45 phút",
        60 to "1 giờ",
        SleepTimer.END_OF_CHAPTER to "Hết chương này",
    )

@Composable
private fun Pill(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .clip(shape)
            .background(if (selected) SachNoiColors.AccentDeep else SachNoiColors.Night)
            .border(1.dp, if (selected) SachNoiColors.Accent else SachNoiColors.NightLine, shape)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun ChapterList(
    s: NowPlayingState,
    onSelect: (Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text("Danh sách chương", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(8.dp))
        LazyColumn(Modifier.height(460.dp)) {
            itemsIndexed(s.chapterTitles) { i, title ->
                val current = i == s.chapterIndex
                Row(
                    Modifier.fillMaxWidth().clickable { onSelect(i) }.padding(horizontal = 8.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${i + 1}",
                        modifier = Modifier.width(36.dp),
                        color = if (current) SachNoiColors.Accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        title,
                        color = if (current) SachNoiColors.Accent else MaterialTheme.colorScheme.onSurface,
                        fontWeight = if (current) FontWeight.SemiBold else null,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                HorizontalDivider(color = SachNoiColors.NightLine)
            }
        }
    }
}

/** The mini player above the bottom navigation while a book is loaded. */
@Composable
fun MiniPlayer(
    viewModel: NowPlayingViewModel,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    if (!s.active) return
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(SachNoiColors.Night)
            .clickable(onClick = onOpen),
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BookCover(
                s.coverPath,
                s.title,
                Modifier.width(36.dp).aspectRatio(2f / 3f),
                author = s.author,
                corner = 4.dp,
                elevation = 0.dp,
                maxPx = 160,
            )
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(
                    "Đang phát: ${s.title}",
                    color = SachNoiColors.NightInk,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "Chương ${s.chapterIndex + 1} · ${formatDuration(
                        s.elapsedSeconds,
                    )} / ${formatDuration(s.totalSeconds)}",
                    color = SachNoiColors.NightInkSoft,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            IconButton(onClick = viewModel::togglePlay) {
                Icon(
                    if (s.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    if (s.isPlaying) "Tạm dừng" else "Nghe",
                    tint = SachNoiColors.Accent,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
        val fraction = if (s.totalSeconds > 0) s.elapsedSeconds.toFloat() / s.totalSeconds else 0f
        ProgressLine(fraction, Modifier.fillMaxWidth(), track = colors.outline.copy(alpha = 0.3f))
    }
}
