package app.sachnoi.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sachnoi.core.data.ai.AiTask
import app.sachnoi.core.designsystem.SachNoiColors

/** "AI đang phiên âm… 40%" with a bar: shown while an AI task runs, also one started in the background. */
@Composable
fun AiProgressBar(
    task: AiTask,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            task.label + (task.progress?.let { " ${(it * 100).toInt()}%" } ?: ""),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        val progress = task.progress
        if (progress == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = SachNoiColors.Accent)
        } else {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth(),
                color = SachNoiColors.Accent,
            )
        }
    }
}
