package com.sonnik.pin.ui

import com.sonnik.pin.engine.PinStyle
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sonnik.pin.engine.DayProgress
import com.sonnik.pin.engine.tr

/** Каждая строка остаётся отдельным элементом LazyColumn со своим ключом и жестами. */
internal data class TodayPart(val first: Boolean, val last: Boolean) {
    @Composable
    fun shape(radius: Dp) = if (LocalStyle.current == PinStyle.HACKER) RoundedCornerShape(7.dp) else RoundedCornerShape(
        topStart = if (first) radius else 0.dp, topEnd = if (first) radius else 0.dp,
        bottomStart = if (last) radius else 0.dp, bottomEnd = if (last) radius else 0.dp,
    )

    companion object {
        fun at(index: Int, count: Int) = TodayPart(index == 0, index == count - 1)
    }
}

/** На стыке соседних строк тень, блик и рамку заменяет разделитель от начала текста. */
@Composable
internal fun Modifier.todayFrame(
    part: TodayPart, radius: Dp, inset: Dp, stripe: Color? = null, important: Boolean = false,
): Modifier {
    if (LocalStyle.current == PinStyle.HACKER) return hackerFrame(stripe, important)
    val style = LocalStyle.current
    val shape = part.shape(if (style == PinStyle.NOTEBOOK) 4.dp else radius)
    val color = MaterialTheme.colorScheme.outlineVariant
    val rule = MaterialTheme.colorScheme.error.copy(alpha = .33f)
    // Обводка поверх разделителя и блика, иначе часть её толщины теряется.
    return priorityBorder(important, shape).drawWithCache {
        val margin = 24.dp.toPx()
        val hairline = 1.dp.toPx()
        val outline = shape.createOutline(size, layoutDirection, this)
        onDrawWithContent {
            clipRect(-margin, if (part.first) -margin else 0f, size.width + margin, size.height + if (part.last) margin else 0f) {
                this@onDrawWithContent.drawContent()
            }
            if (style == PinStyle.NOTEBOOK) {
                val x = inset.toPx() - 7.dp.toPx()
                drawLine(rule, Offset(x, 0f), Offset(x, size.height), hairline)
                if (part.first) drawLine(color, Offset.Zero, Offset(size.width, 0f), hairline * 2)
                drawLine(color, Offset(0f, size.height - hairline / 2), Offset(size.width, size.height - hairline / 2), hairline)
            }
            if (style == PinStyle.CLASSIC) {
                clipRect(top = if (part.first) 0f else hairline, bottom = if (part.last) size.height else size.height - hairline) {
                    drawOutline(outline, color, style = Stroke(hairline * 2))
                }
            }
            if (!part.last && style != PinStyle.NOTEBOOK) {
                val y = size.height - hairline / 2
                drawLine(color, Offset(inset.toPx(), y), Offset(size.width - 16.dp.toPx(), y), hairline)
            }
        }
    }.softDepth(shape, first = part.first, last = part.last)
}

/** Знак — часть подсказки. В набранную строку и в распознавание даты не попадает. */
@Composable
internal fun TodayQuickHint(phone: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        if (LocalPalette.current == ThemePalette.TEMINAL || LocalStyle.current == PinStyle.HACKER) {
            Text(">_", Modifier.clearAndSetSemantics { }, color = MaterialTheme.colorScheme.primaryInk,
                fontWeight = FontWeight.Bold)
        } else {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp),
                tint = if (LocalStyle.current.illustrated) MaterialTheme.colorScheme.primary else androidx.compose.material3.LocalContentColor.current)
        }
        Text(tr("Завтра в 18 позвонить маме"),
            style = if (phone) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

internal enum class ProgressLayout { PHONE, SIDE, INLINE }

/** Общая сводка для телефона, правой колонки и узкого окна Windows. */
@Composable
internal fun TodayProgress(progress: DayProgress, layout: ProgressLayout, modifier: Modifier = Modifier) {
    if (LocalStyle.current == PinStyle.HACKER) {
        HackerProgress(progress, layout, modifier)
        return
    }
    val colors = MaterialTheme.colorScheme
    val side = layout == ProgressLayout.SIDE
    val style = LocalStyle.current
    val done = progress.allDone
    val decorate = !done && layout != ProgressLayout.INLINE && style.illustrated
    val sideArt = side && decorate
    val ring = when {
        sideArt -> 54.dp
        side -> 64.dp
        else -> 52.dp
    }
    val value by animateFloatAsState(progress.fraction.coerceIn(0f, 1f),
        tween(if (LocalPlanner.current.motion) 400 else 0), label = "todayProgress")
    val count = "${progress.done}/${progress.total}"
    val fits = with(androidx.compose.ui.platform.LocalDensity.current) {
        count.length * 8.sp.toPx() <= ring.toPx() - 13.dp.toPx()
    }
    val ink = if (done) colors.onPrimaryContainer else colors.onSurface
    val muted = if (done) ink else colors.onSurfaceVariant
    val details = if (done) listOf(tr("Свободный вечер — заслужили 📌")) else progress.remainingDetails
    val accent = if (done) ink else colors.primary
    Surface(
        modifier = modifier.fillMaxWidth().softCard(LocalStyle.current.cardRadius(18)),
        shape = RoundedCornerShape(LocalStyle.current.cardRadius(18)),
        color = when {
            done -> colors.primaryContainer
            style == PinStyle.ENAMEL -> lerp(colors.surfaceContainer, colors.primary, .09f)
            else -> lerp(colors.surfaceContainer, colors.tertiary, .05f)
        },
    ) {
        ProgressArt(decorate) {
            Row(
                Modifier.padding(horizontal = if (side && !decorate) 18.dp else 14.dp, vertical = if (side) 20.dp else 11.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (sideArt) 10.dp else 14.dp),
            ) {
                Box(Modifier.size(ring), contentAlignment = Alignment.Center) {
                    if (style == PinStyle.ENAMEL && !done) {
                        Box(Modifier.fillMaxSize(.74f).background(colors.surfaceContainer, CircleShape))
                    }
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = (if (side) 6.dp else 5.dp).toPx()
                        val strokeStyle = Stroke(stroke, cap = StrokeCap.Round)
                        val top = Offset(stroke / 2, stroke / 2)
                        val bounds = Size(size.width - stroke, size.height - stroke)
                        drawArc(accent.copy(alpha = .17f), 0f, 360f, false, top, bounds, style = strokeStyle)
                        if (value > 0) drawArc(accent, -90f, value * 360f, false, top, bounds, style = strokeStyle)
                    }
                    if (fits || done) Text(if (done) "✓" else count, Modifier.counterMotion(progress.done), style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold, color = ink, maxLines = 1)
                }
                Column(Modifier.weight(1f, fill = !decorate), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(progress.remainingTitle, Modifier.counterMotion(progress.done), style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (style.illustrated) FontWeight.Bold else FontWeight.SemiBold, color = ink)
                    if (!fits && !done) Text(count, Modifier.counterMotion(progress.done), style = MaterialTheme.typography.bodySmall, color = muted)
                    if (side && !done) {
                        for ((i, detail) in details.withIndex()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val color = if (i == 0 && progress.rolled > 0) colors.tertiary else colors.primary
                                Box(Modifier.size(7.dp).background(color, CircleShape))
                                Text(detail, style = MaterialTheme.typography.bodyMedium, color = muted)
                            }
                        }
                    } else if (layout != ProgressLayout.INLINE && details.isNotEmpty()) {
                        Text(details.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }
                if (layout == ProgressLayout.INLINE && details.isNotEmpty()) {
                    Text(details.joinToString("  ·  "), Modifier.weight(1f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        style = MaterialTheme.typography.bodyMedium, color = muted)
                }
            }
        }
    }
}

/** Заголовок раздела. Разбор перенесённых — отдельная кнопка, а не часть переключателя. */
@Composable
internal fun TodayHeading(
    title: String, count: String, folded: Boolean, onFold: () -> Unit,
    modifier: Modifier = Modifier, action: Pair<String, () -> Unit>? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clickable(onClick = onFold).heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, Modifier.weight(1f, fill = false).wallpaperShadow(heading = true), style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface, fontWeight = if (LocalStyle.current.illustrated) FontWeight.Bold else FontWeight.SemiBold)
            if (count.isNotEmpty()) {
                val badge = LocalStyle.current == PinStyle.ENAMEL
                Text(count,
                    modifier = if (badge) Modifier.background(colors.surfaceVariant, RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp) else Modifier,
                    style = if (badge) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleSmall,
                    color = when (LocalStyle.current) {
                        PinStyle.NORTH, PinStyle.HACKER -> colors.primary
                        else -> colors.onSurfaceVariant
                    })
            }
            Text(if (folded) "▸" else "▾", color = colors.onSurfaceVariant)
        }
        action?.let { (label, run) ->
            Text(label, Modifier.wallpaperShadow().clickable(role = Role.Button, onClick = run).padding(start = 4.dp, top = 10.dp, bottom = 10.dp),
                color = colors.tertiaryInk, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}
