package com.sonnik.pin.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sonnik.pin.engine.DayProgress
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.engine.tr

@Composable
internal fun HackerTitle(date: String) {
    val accent = MaterialTheme.colorScheme.primary
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.size(20.dp, 11.dp)) {
            repeat(3) { i ->
                val x = (2 + 6 * i).dp.toPx()
                drawLine(accent, Offset(x, size.height), Offset(x + 5.dp.toPx(), 0f), 3.5.dp.toPx())
            }
        }
        Text(tr("Сегодня").uppercase(), color = accent, style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
    }
    BoxWithConstraints {
        val style = MaterialTheme.typography.titleLarge
        val measurer = rememberTextMeasurer()
        val width = constraints.maxWidth
        val font = remember(measurer, style, width, date) {
            val needed = measurer.measure(date, style, maxLines = 1, softWrap = false).size.width
            style.fontSize * (width.toFloat() / needed.coerceAtLeast(1)).coerceIn(.80f, 1f)
        }
        Text(date, style = style, fontSize = font, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Рамка и метка списка не забирают место у содержимого и не перехватывают жесты. */
@Composable
internal fun Modifier.hackerFrame(stripe: Color?, important: Boolean): Modifier {
    val colors = MaterialTheme.colorScheme
    val accent = stripe ?: colors.primary
    val shape = RoundedCornerShape(7.dp)
    val border = if (important) Modifier.priorityBorder(true, shape)
        else Modifier.border(1.dp, lerp(colors.outlineVariant, accent, .08f), shape)
    return padding(vertical = if (LocalPlanner.current.compact) 1.dp else 3.dp)
        .drawWithCache {
            val width = 3.dp.toPx()
            val margin = (size.height * .25f).coerceAtLeast(width)
            onDrawWithContent {
                drawContent()
                drawLine(accent, Offset(width / 2, margin), Offset(width / 2, size.height - margin), width, StrokeCap.Round)
            }
        }
        .then(border)
}

/** На тёмной плашке светлой темы нужны яркие версии тех же двух акцентов. */
@Composable
internal fun hackerAccents(): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    val palette = LocalPalette.current
    if (scheme.background.luminance() < .5f) return scheme.primary to scheme.tertiary
    if (palette != ThemePalette.DYNAMIC) return palette.darkPrimary to palette.darkTertiary
    return lerp(scheme.primary, Color.White, .58f) to lerp(scheme.tertiary, Color.White, .58f)
}

@Composable
internal fun HackerProgress(progress: DayProgress, layout: ProgressLayout, modifier: Modifier) {
    val (primary, second) = hackerAccents()
    val base = Color(0xFF080E17)
    val ground = remember(primary, second) {
        Brush.linearGradient(listOf(lerp(base, primary, .14f), base, lerp(base, second, .17f)))
    }
    val motion = LocalPlanner.current.motion
    val sweep = remember { Animatable(1f) }
    var previous by remember { mutableStateOf(progress) }
    LaunchedEffect(progress.done, progress.total, motion) {
        val increased = progress.total == previous.total && progress.done > previous.done
        previous = progress
        if (motion && increased) {
            sweep.snapTo(0f)
            sweep.animateTo(1f, tween(420))
        } else sweep.snapTo(1f)
    }
    val compact = layout == ProgressLayout.INLINE || LocalPlanner.current.compact
    val done = progress.allDone
    val scale = LocalDensity.current.fontScale
    val details = progress.remainingDetails
    val city = LocalCity.current != null
    BoxWithConstraints(
        modifier.fillMaxWidth().clip(PinStyle.HACKER.actionShape()).background(ground)
            .cityBanner(details.isNotEmpty())
            .drawWithCache {
                val step = 6.dp.toPx()
                val stripe = primary.copy(alpha = .065f)
                onDrawWithContent {
                    var x = size.width * .42f
                    while (!city && x < size.width + size.height * .55f) {
                        drawLine(stripe, Offset(x, 0f), Offset(x - size.height * .55f, size.height), 1.dp.toPx())
                        x += step
                    }
                    drawContent()
                    if (sweep.value < 1f) {
                        val y = size.height * sweep.value
                        drawLine(primary.copy(alpha = .50f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                    }
                }
            },
    ) {
        // Не ужимаем счётчик ради иллюстрации при крупном шрифте или длинных числах.
        val digits = progress.total.toString().length
        val short = compact || digits >= 3 || scale > 1.25f
        val art = (maxWidth - 170.dp * scale).coerceIn(0.dp, if (compact) 150.dp else 188.dp)
            .coerceAtMost(maxWidth * .54f).takeIf { it >= 68.dp } ?: 0.dp
        if (art > 0.dp) {
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                Panther(Modifier.width(art).fillMaxHeight(), primary, second, done)
            }
        }
        Column(Modifier.fillMaxWidth().padding(end = art).padding(horizontal = 15.dp, vertical = if (compact) 10.dp else 14.dp)) {
            Text(if (done) progress.title.uppercase() else tr("Выполнено").uppercase(),
                color = lerp(primary, Color.White, .75f), style = MaterialTheme.typography.labelMedium,
                letterSpacing = 1.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            if (digits >= 3 || scale > 1.25f) {
                Text("${progress.done}/${progress.total}", style = MaterialTheme.typography.titleLarge, color = Color.White)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(progress.done.toString(), Modifier.alignByBaseline(), color = Color.White,
                        style = MaterialTheme.typography.headlineLarge, fontStyle = FontStyle.Italic,
                        fontWeight = FontWeight.ExtraBold, fontSize = if (short) 30.sp else 40.sp,
                        lineHeight = if (short) 36.sp else 49.sp)
                    Text(tr("из {0}", progress.total), Modifier.alignByBaseline(), color = Color(0xFFD4DCE9),
                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyLarge)
                }
            }
            Spacer(Modifier.height(if (compact) 4.dp else 9.dp))
            HackerMeter(progress, primary)
            if (!done && details.isNotEmpty()) {
                Text(details.joinToString(" · ") { it.replaceFirst(' ', '\u00A0') }, Modifier.padding(top = 7.dp),
                    color = Color(0xFFD4DCE9), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun HackerMeter(progress: DayProgress, primary: Color) {
    val value by androidx.compose.animation.core.animateFloatAsState(progress.fraction.coerceIn(0f, 1f),
        tween(if (LocalPlanner.current.motion) 350 else 0), label = "hackerProgress")
    Spacer(Modifier.fillMaxWidth().height(7.dp).drawWithCache {
        // Целый сегмент на задачу, пока позволяет ширина. У длинных списков заполняем часть сегмента.
        val count = progress.total.coerceIn(1, (size.width / 9.dp.toPx()).toInt().coerceIn(1, 16))
        val tilt = size.height / 2
        val gap = 4.dp.toPx()
        val step = (size.width - tilt + gap) / count
        val track = Path()
        repeat(count) { index ->
            val x = index * step
            val right = x + step - gap
            track.moveTo(x, size.height)
            track.lineTo(x + tilt, 0f)
            track.lineTo(right + tilt, 0f)
            track.lineTo(right, size.height)
            track.close()
        }
        onDrawBehind {
            drawPath(track, Color(0x32FFFFFF))
            val end = when (value) {
                0f -> 0f
                1f -> size.width
                else -> step * count * value
            }
            clipRect(right = end) { drawPath(track, primary) }
        }
    })
}
