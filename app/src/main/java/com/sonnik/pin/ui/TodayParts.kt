package com.sonnik.pin.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.DayProgress
import androidx.compose.ui.graphics.drawscope.rotate as rotateDraw
import com.sonnik.pin.engine.tr

/** Кольцо прогресса: дорожка и дуга по доле [fraction]; дуга плавно доезжает при изменении. */
@Composable
fun ProgressRing(fraction: Float, size: Dp, stroke: Dp, color: Color, track: Color, modifier: Modifier = Modifier, content: @Composable () -> Unit = {}) {
    val animated by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(if (LocalPlanner.current.motion) 600 else 0), label = "ring")
    Box(modifier.size(size).softDepth(androidx.compose.foundation.shape.CircleShape, 2.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val w = stroke.toPx()
            val style = Stroke(width = w, cap = StrokeCap.Round)
            val inset = w / 2
            val arcSize = androidx.compose.ui.geometry.Size(this.size.width - w, this.size.height - w)
            val topLeft = androidx.compose.ui.geometry.Offset(inset, inset)
            drawArc(track, 0f, 360f, false, topLeft, arcSize, style = style)
            if (animated > 0f) drawArc(color, -90f, 360f * animated, false, topLeft, arcSize, style = style)
        }
        content()
    }
}

/**
 * Шапка «Сегодня»: кольцо «сделано из», что осталось. На четверть ниже прежней (кольцо 44 вместо 56): задачи дня
 * начинаются на первом экране, а не под ним — шапка держит день за взгляд, не занимая его.
 */
@Composable
fun ProgressHeader(progress: DayProgress, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val done = progress.allDone
    Surface(
        color = if (done) colors.primaryContainer else colors.surfaceContainer,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier.softCard(20.dp),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            ProgressRing(
                fraction = progress.fraction,
                size = 44.dp,
                stroke = 6.dp,
                color = colors.primary,
                track = colors.primary.copy(alpha = 0.15f),
            ) {
                Text(
                    if (done) "✓" else "${(progress.fraction * 100).toInt()}%",
                    style = if (done) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary,
                )
            }
            Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    progress.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (done) colors.onPrimaryContainer else colors.onSurface,
                )
                val sub = if (done) tr("Свободный вечер — заслужили 📌") else progress.subtitle
                if (sub.isNotEmpty()) {
                    Text(sub, style = MaterialTheme.typography.bodySmall, color = if (done) colors.onPrimaryContainer else colors.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * Заголовок раздела «Сегодня». Прилипает к верху при прокрутке (фон — как у экрана),
 * у сворачиваемых — стрелка и нажатие. [action] — действие в конце строки (название и что делает):
 * у «Перенесённых» это разбор. Кнопка невысокая, чтобы заголовок не вырастал на треть.
 */
@Composable
fun SectionHeader(
    title: String,
    count: Int,
    accent: Boolean,
    collapsible: Boolean,
    collapsed: Boolean,
    onToggle: () -> Unit,
    action: Pair<String, () -> Unit>? = null,
) {
    val colors = MaterialTheme.colorScheme
    val rotation by animateFloatAsState(if (collapsed) -90f else 0f, animationSpec = tween(if (LocalPlanner.current.motion) 180 else 0), label = "arrow")
    Row(
        Modifier
            .fillMaxWidth()
            .then(Modifier.clickable(enabled = collapsible, onClick = onToggle))
            .padding(start = 22.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (accent) colors.tertiary else colors.onSurface,
        )
        Text(
            "$count",
            style = MaterialTheme.typography.titleSmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(start = 8.dp),
        )
        action?.let { (label, run) ->
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (accent) colors.tertiary else colors.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = run)
                    .padding(horizontal = 6.dp, vertical = 8.dp),
            )
        }
        if (collapsible) {
            Text("▾", style = MaterialTheme.typography.titleMedium, color = colors.onSurfaceVariant, modifier = Modifier.rotate(rotation))
        }
    }
}

/**
 * Свайп по задаче: вправо — выполнено (или вернуть, если уже сделана), влево — на завтра.
 * [onDone] = null — свайп вправо выключен (Настройки → «Функции»).
 * Карточка возвращается на место, а задача уезжает в свой раздел уже как обычное изменение данных.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SwipeTask(
    done: Boolean,
    onDone: ((Boolean) -> Unit)?,
    onTomorrow: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    // Обработчики и [done] — через rememberUpdatedState, а состояние свайпа запоминается с одной и той же лямбой на все время
    // строки: иначе после каждого изменения данных (новый снимок задачи) лямба другая, состояние пересоздаётся, и свайп,
    // который тянули, встаёт на место посреди жеста.
    val currentOnDone by androidx.compose.runtime.rememberUpdatedState(onDone)
    val currentOnTomorrow by androidx.compose.runtime.rememberUpdatedState(onTomorrow)
    val currentDone by androidx.compose.runtime.rememberUpdatedState(done)
    val confirm = androidx.compose.runtime.remember {
        { value: androidx.compose.material3.SwipeToDismissBoxValue ->
            when (value) {
                androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd -> currentOnDone?.invoke(!currentDone)
                androidx.compose.material3.SwipeToDismissBoxValue.EndToStart -> currentOnTomorrow?.invoke()
                else -> {}
            }
            false // карточка не исчезает — её переложит обновление списка
        }
    }
    val threshold = androidx.compose.runtime.remember { { it: Float -> it * 0.35f } }
    val state = androidx.compose.material3.rememberSwipeToDismissBoxState(
        confirmValueChange = confirm,
        positionalThreshold = threshold,
    )
    androidx.compose.material3.SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = onDone != null,
        enableDismissFromEndToStart = onTomorrow != null,
        backgroundContent = {
            val toRight = state.dismissDirection == androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd
            val colors = MaterialTheme.colorScheme
            val bg = when {
                state.dismissDirection == androidx.compose.material3.SwipeToDismissBoxValue.Settled -> Color.Transparent
                toRight -> colors.primaryContainer
                else -> colors.tertiaryContainer
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 3.dp)
                    .background(bg, RoundedCornerShape(14.dp)),
                contentAlignment = if (toRight) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                if (bg != Color.Transparent) {
                    Text(
                        if (toRight) (if (done) tr("↺ Вернуть") else tr("✓ Готово")) else tr("Завтра →"),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (toRight) colors.onPrimaryContainer else colors.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
            }
        },
    ) { content() }
}

/**
 * Конфетти на весь экран, когда сделано всё: ~70 бумажек падают и крутятся 1,8 с.
 * [key] меняется — салют запускается заново.
 */
@Composable
fun Confetti(key: Int, modifier: Modifier = Modifier) {
    if (!LocalPlanner.current.motion) return
    if (key == 0) return
    val colors = MaterialTheme.colorScheme
    val palette = listOf(colors.primary, colors.tertiary, colors.secondary, Color(0xFFF2B33D), Color(0xFF4CAF50), Color(0xFF42A5F5))
    val pieces = androidx.compose.runtime.remember(key) {
        val r = kotlin.random.Random(key)
        List(70) {
            ConfettiPiece(
                x = r.nextFloat(),
                speed = 0.55f + r.nextFloat() * 0.6f,
                drift = (r.nextFloat() - 0.5f) * 0.35f,
                spin = (r.nextFloat() - 0.5f) * 1080f,
                delay = r.nextFloat() * 0.25f,
                color = palette[r.nextInt(palette.size)],
                w = 6f + r.nextFloat() * 6f,
            )
        }
    }
    val progress = androidx.compose.runtime.remember(key) { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(key) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(1800))
    }
    if (progress.value >= 1f) return
    Canvas(modifier) {
        val t = progress.value
        for (p in pieces) {
            val local = ((t - p.delay) / (1f - p.delay)).coerceIn(0f, 1f)
            if (local <= 0f) continue
            val y = -20f + (size.height + 40f) * local * p.speed * 1.4f
            val x = size.width * (p.x + p.drift * local)
            val alpha = if (local > 0.8f) (1f - local) / 0.2f else 1f
            rotateDraw(p.spin * local, pivot = androidx.compose.ui.geometry.Offset(x, y)) {
                drawRect(
                    p.color.copy(alpha = alpha),
                    topLeft = androidx.compose.ui.geometry.Offset(x - p.w / 2, y - p.w),
                    size = androidx.compose.ui.geometry.Size(p.w * density / 2, p.w * density),
                )
            }
        }
    }
}

private data class ConfettiPiece(val x: Float, val speed: Float, val drift: Float, val spin: Float, val delay: Float, val color: Color, val w: Float)
