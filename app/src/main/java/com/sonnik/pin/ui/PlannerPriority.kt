package com.sonnik.pin.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.TaskSnapshot
import com.sonnik.pin.engine.TaskStatus

/** План и будущий повтор тоже могут попасть в список в виде снимка задачи. */
internal fun TaskSnapshot.showPriority(canToggle: Boolean, undated: Boolean): Boolean =
    priority == Priority.HIGH && status == TaskStatus.OPEN &&
        (type == EntryType.ONE_TIME || type == EntryType.RECURRING) && (canToggle || undated)

// Один ритм на окно, включая карточки, которые появились во время прокрутки.
private class TaskPulse {
    var cards by mutableIntStateOf(0)
    var opacity by mutableStateOf<State<Float>?>(null)
}

private val LocalTaskPulse = staticCompositionLocalOf<TaskPulse?> { null }

@Composable
internal fun TaskPulseHost(content: @Composable () -> Unit) {
    val pulse = remember { TaskPulse() }
    RunPulse(pulse)
    CompositionLocalProvider(LocalTaskPulse provides pulse, content = content)
}

@Composable
private fun RunPulse(pulse: TaskPulse) {
    if (pulse.cards == 0 || !LocalPlanner.current.motion || !LocalWindowInfo.current.isWindowFocused) return
    val opacity = rememberInfiniteTransition(label = "priority").animateFloat(
        initialValue = .48f, targetValue = .98f,
        animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "priorityBorder",
    )
    DisposableEffect(pulse, opacity) {
        pulse.opacity = opacity
        onDispose { pulse.opacity = null }
    }
}

/** Рисуем внутри рамки. Изменение яркости не пересобирает содержимое карточки и не меняет её размер. */
@Composable
internal fun Modifier.priorityBorder(important: Boolean, shape: Shape): Modifier {
    if (!important) return this
    val pulse = LocalTaskPulse.current
    if (pulse != null) DisposableEffect(pulse) {
        pulse.cards++
        onDispose { pulse.cards-- }
    }
    val color = MaterialTheme.colorScheme.primary
    return drawWithCache {
        val width = 1.75.dp.toPx().coerceAtMost(size.minDimension)
        val stroke = Stroke(width)
        val outline = shape.createOutline(Size(size.width - width, size.height - width), layoutDirection, this)
        onDrawWithContent {
            drawContent()
            val alpha = pulse?.opacity?.value ?: .78f
            translate(width / 2, width / 2) {
                drawOutline(outline, color, alpha = alpha, style = stroke)
            }
        }
    }
}
