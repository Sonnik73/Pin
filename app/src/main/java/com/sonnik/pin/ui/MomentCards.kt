package com.sonnik.pin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.engine.Moments
import com.sonnik.pin.engine.RuText
import java.time.LocalDate
import com.sonnik.pin.engine.tr

/** Цвета групп важных дат: середина яркости — читаются и в светлой, и в тёмной теме. */
internal val GROUP_PALETTE = listOf(
    Color(0xFF5B9BFF), Color(0xFF34B97C), Color(0xFFE5A22E), Color(0xFFEE6699), Color(0xFF9B7CFF), Color(0xFF26B3B3),
)

internal fun groupColor(name: String): Color = GROUP_PALETTE[Moments.groupColor(name)]

/** Цвет группы среди всех групп: первые шесть — разные (см. [Moments.groupColors]). */
internal fun groupColor(name: String, colors: Map<String, Int>): Color =
    Moments.groupName(name)?.lowercase()?.let(colors::get)?.let(GROUP_PALETTE::get) ?: groupColor(name)

@Composable
internal fun GroupDot(color: Color, size: Int = 8) {
    Box(Modifier.size(size.dp).background(color, CircleShape))
}

/** Метка группы на карточке: точка и название на светлой подложке её цвета. */
@Composable
private fun GroupChip(name: String, c: Color) {
    Surface(color = c.copy(alpha = 0.16f).compositeOver(MaterialTheme.colorScheme.surfaceContainer), shape = RoundedCornerShape(50)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GroupDot(c, 6)
            Text(name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Итог группы плитками: «11 записей», «1073 дня в периодах», «278 в 2026 году». */
@Composable
internal fun GroupSummaryCard(group: String, summary: Moments.Summary, modifier: Modifier = Modifier, c: Color = groupColor(group)) {
    val surface = MaterialTheme.colorScheme.surface
    Surface(color = c.copy(alpha = 0.14f).compositeOver(surface), shape = RoundedCornerShape(22.dp), modifier = modifier.softCard(22.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(PinIcons.Folder, null, tint = c, modifier = Modifier.size(18.dp))
                Text(group, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Moments.tiles(summary).forEach { (number, label) ->
                    Surface(color = c.copy(alpha = 0.12f).compositeOver(surface), shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) {
                        Column(Modifier.padding(horizontal = 8.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(number, fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, textAlign = TextAlign.Center)
                            Text(
                                label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Карточка важной даты: название, даты, группа; крупная цифра и полоска периода. */
@Composable
internal fun MomentCard(
    m: EntryEntity,
    today: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    groupColors: Map<String, Int> = emptyMap(),
) {
    val day = m.momentDay ?: return
    val big = Moments.big(day, m.momentEnd, m.momentOngoing, today)
    val colors = MaterialTheme.colorScheme
    val active = big.phase == Moments.Phase.NOW || big.phase == Moments.Phase.TODAY
    Surface(
        onClick = onClick,
        color = colors.surfaceContainer,
        shape = RoundedCornerShape(22.dp),
        // Как у карточек задач: тонкая обводка отделяет от фона в любой палитре.
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant),
        modifier = modifier.fillMaxWidth().softCard(22.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(m.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(PinIcons.Place, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(14.dp))
                        Text(
                            Moments.describe(day, m.momentEnd, m.momentOngoing).substringBefore(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (m.momentRemind != null) Icon(PinIcons.Bell, tr("С напоминанием"), tint = colors.onSurfaceVariant, modifier = Modifier.size(14.dp))
                    }
                }
                m.momentGroup?.let { GroupChip(it, groupColor(it, groupColors)) }
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val numeric = big.number.all(Char::isDigit)
                Text(
                    big.number,
                    fontSize = if (numeric) 42.sp else 28.sp,
                    lineHeight = if (numeric) 42.sp else 30.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-1).sp,
                    color = if (active) colors.primary else colors.onSurface,
                )
                Column(Modifier.weight(1f).padding(bottom = 2.dp)) {
                    if (big.unit.isNotEmpty()) Text(big.unit, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (big.caption.isNotEmpty()) Text(big.caption, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                if (big.phase == Moments.Phase.NOW) {
                    Surface(color = colors.primary, shape = RoundedCornerShape(50)) {
                        Text(tr("сейчас"), style = MaterialTheme.typography.labelMedium, color = colors.onPrimary, modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp))
                    }
                }
            }
            big.progress?.let { ProgressLine(it, if (active) colors.primary else colors.outline, big.open) }
            val note = m.body.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.takeCodePoints(100)
            val tags = m.tagList.takeIf { it.isNotEmpty() }?.joinToString(" ") { "#$it" }
            listOfNotNull(note, tags).takeIf { it.isNotEmpty() }?.let {
                Text(it.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Полоска периода; у «по настоящее время» уходит в точки — конца ещё нет. */
@Composable
private fun ProgressLine(fraction: Float, color: Color, open: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(color))
        }
        if (open) listOf(0.6f, 0.35f, 0.15f).forEach { a -> Box(Modifier.size(6.dp).background(color.copy(alpha = a), CircleShape)) }
    }
    Spacer(Modifier.height(0.dp))
}

/** Карточка в общем стиле Pin: мягкая подложка, скругление 18. [onClick] = null — без нажатия. */
@Composable
internal fun PinCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    part: TodayPart? = null,
    important: Boolean = false,
    content: @Composable () -> Unit,
) {
    val shape = part?.shape(18.dp) ?: RoundedCornerShape(18.dp)
    val card = when {
        part != null -> modifier.todayFrame(part, 18.dp, 68.dp, important = important)
        color.alpha == 0f -> modifier
        else -> modifier.priorityBorder(important, shape).softDepth(shape)
    }
    if (onClick != null) Surface(onClick = onClick, color = color, shape = shape, modifier = card.fillMaxWidth(), content = content)
    else Surface(color = color, shape = shape, modifier = card.fillMaxWidth(), content = content)
}

/** Круглая галочка задачи: пустой кружок (обводка [ring]) или залитый с отметкой. Зона нажатия — 48.
 *  Выполненное — зелёным (успех), красный акцент оставлен важному и просроченному. */
@Composable
internal fun RoundCheck(checked: Boolean, onCheckedChange: (Boolean) -> Unit, ring: Color, label: String) {
    val colors = MaterialTheme.colorScheme
    val hacker = LocalStyle.current == com.sonnik.pin.engine.PinStyle.HACKER
    val shape = if (hacker) RoundedCornerShape(4.dp) else CircleShape
    val (fill, mark) = doneColors(colors.background.luminance() < 0.5f)
    Box(
        Modifier.size(48.dp).semantics { contentDescription = label }.toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(if (hacker) 22.dp else 26.dp).then(if (checked) Modifier.softDepth(shape, 2.dp) else Modifier).clip(shape)
                .background(if (checked) fill else Color.Transparent)
                .border(if (hacker) 1.5.dp else 2.dp, if (checked) fill else ring, shape),
            contentAlignment = Alignment.Center,
        ) {
            CompletionTick(checked, mark)
        }
    }
}

/**
 * Первые [n] символов строки — по кодовым точкам, а не по UTF-16-единицам: символ вне BMP (эмодзи, «𝐀») состоит из двух
 * `Char`, и `take` резал его пополам — в аватаре выходил сломанный знак. Само правило — в [RuText.takeCodePoints].
 */
internal fun String.takeCodePoints(n: Int): String = RuText.takeCodePoints(this, n)

/**
 * Годы для выбора даты: обычный диапазон ([RuText.MIN_YEAR]..[RuText.MAX_YEAR]), расширенный, если какой-то из дней [days]
 * — обычно начальная дата выбора — выходит за него. Без этого выбор даты падает на начальной дате вне диапазона
 * (такой день приходит из файла или быстрого добавления: «через 999 месяцев» — уже 2110 год).
 */
internal fun pickerYears(vararg days: Long?): IntRange {
    val years = days.filterNotNull().map { LocalDate.ofEpochDay(it).year }
    return IntRange(minOf(RuText.MIN_YEAR, years.minOrNull() ?: RuText.MIN_YEAR), maxOf(RuText.MAX_YEAR, years.maxOrNull() ?: RuText.MAX_YEAR))
}
