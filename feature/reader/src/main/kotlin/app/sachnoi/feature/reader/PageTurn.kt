package app.sachnoi.feature.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext

/**
 * A page turn when the chapter changes: the new page swings in around its binding and a paper sound
 * plays. Going forward the page is hinged on the left, going back on the right. The first chapter shown
 * does not turn. Apply the result to the page's container.
 */
@Composable
internal fun rememberPageTurn(
    chapterIndex: Int,
    enabled: Boolean,
): Modifier {
    val flip = remember { Animatable(0f) }
    var shownChapter by remember { mutableIntStateOf(chapterIndex) }
    var forward by remember { mutableStateOf(true) }
    val context = LocalContext.current
    val sound = remember { PageTurnSound(context) }
    DisposableEffect(Unit) { onDispose { sound.release() } }
    LaunchedEffect(chapterIndex) {
        if (chapterIndex == shownChapter) return@LaunchedEffect
        forward = chapterIndex > shownChapter
        shownChapter = chapterIndex
        if (!enabled) return@LaunchedEffect
        sound.play()
        flip.snapTo(1f)
        flip.animateTo(0f, tween(PAGE_TURN_MS, easing = FastOutSlowInEasing))
    }
    return Modifier.graphicsLayer {
        cameraDistance = PAGE_TURN_CAMERA * density
        transformOrigin = TransformOrigin(if (forward) 0f else 1f, 0.5f)
        rotationY = (if (forward) 1f else -1f) * PAGE_TURN_DEGREES * flip.value
        alpha = 1f - PAGE_TURN_FADE * flip.value
    }
}

private const val PAGE_TURN_MS = 420
private const val PAGE_TURN_DEGREES = 70f
private const val PAGE_TURN_CAMERA = 14f
private const val PAGE_TURN_FADE = 0.55f
