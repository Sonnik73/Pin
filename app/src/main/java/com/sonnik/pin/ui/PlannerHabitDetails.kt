package com.sonnik.pin.ui

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sonnik.pin.engine.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle as DateTextStyle
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Просмотр привычки с быстрым управлением паузой и отметками последней недели. */
@Composable
internal fun HabitDetails(
    title: String, habit: HabitInfo, today: Long, reminder: Int?, onToggle: (Long) -> Unit,
    onPause: (Int) -> Unit, fieldTextStyle: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    val stats = remember(habit, today) { Habits.stats(habit, today) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        HabitHeading(title, habit, today, reminder, onPause, fieldTextStyle)
        HabitMetrics(stats)
        HabitCalendar(habit, today)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Последние 7 дней"), style = MaterialTheme.typography.titleSmall)
            LastWeek(habit, today, onToggle)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HabitHeading(
    title: String, habit: HabitInfo, today: Long, reminder: Int?, onPause: (Int) -> Unit, fieldTextStyle: TextStyle,
) {
    var choosing by rememberSaveable(habit.id) { mutableStateOf(false) }
    val remaining = Habits.remainingPauseDays(habit.breaks, today)
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(listOf(habit.icon, title).filter { it.isNotBlank() }.joinToString(" "),
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text(listOfNotNull(habit.rule?.let(RepeatRule::describe) ?: tr("Каждый день"),
                    reminder?.let { tr("🔔 в {0}", RuText.time(it)) }).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            if (remaining == 0L) {
                PinOutlinedButton({ choosing = true }, contentPadding = PaddingValues(horizontal = 12.dp)) {
                    Text(tr("Пауза"))
                }
            }
        }
        habit.pauseLabel(today)?.let { label ->
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(label, color = colors.primaryInk, style = MaterialTheme.typography.bodyMedium)
                Text(resumeLabel(today + remaining), color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PinOutlinedButton({ onPause(0) }) { Text(tr("Снять паузу")) }
                PinTextButton({ choosing = true }) { Text(tr("Изменить срок")) }
            }
        }
    }
    if (choosing) HabitPauseDialog(remaining, today, fieldTextStyle, dismiss = { choosing = false }, select = onPause)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HabitMetrics(stats: HabitStats) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = maxWidth / LocalDensity.current.fontScale
            val columns = when {
                width >= 600.dp -> 4
                width >= 240.dp -> 2
                else -> 1
            }
            FlowRow(maxItemsInEachRow = columns, horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val cell = Modifier.weight(1f).fillMaxRowHeight()
                HabitMetric(tr("Текущая серия"), stats.current.toString(), cell)
                HabitMetric(tr("Лучшая серия"), stats.best.toString(), cell)
                HabitMetric(tr("Всего выполнений"), stats.total.toString(), cell)
                HabitMetric(tr("Выполнение плана"), stats.rate?.let { "${(it * 100).roundToInt()}%" } ?: "—", cell)
            }
        }
        Text(if (stats.planned == 0) tr("Пока нет дней для расчёта процента")
            else tr("По плану за всё время: {0} из {1}", stats.completedPlanned, stats.planned),
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun HabitMetric(label: String, value: String, modifier: Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium,
        modifier = modifier.softCard(12.dp)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primaryInk)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HabitCalendar(habit: HabitInfo, today: Long) {
    val weeks = remember(habit, today) { Habits.heatmap(habit, today) }
    val colors = MaterialTheme.colorScheme
    val done = if (colors.background.luminance() < 0.5f) PinColors.DoneMark else PinColors.Done
    val missed = colors.outline
    val off = colors.surfaceContainerHighest
    var selected by rememberSaveable(habit.id, today) { mutableLongStateOf(today) }
    val day = selected.takeIf { it in weeks.first().first().day..today } ?: today
    val status = when {
        day < habit.startDay -> tr("До начала привычки")
        day in habit.doneDays -> listOfNotNull(tr("Выполнено"), habit.markMinutes[day]?.let(RuText::time)).joinToString(" · ")
        habit.breaks.any { day in it } -> tr("Пауза")
        !Habits.isScheduled(habit, day) -> tr("Вне плана")
        day == today -> tr("По плану")
        else -> tr("Пропуск")
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("Календарь отметок"), style = MaterialTheme.typography.titleSmall)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // На телефоне делим год на ряды полугодий, чтобы отметки не сливались.
            val fontScale = LocalDensity.current.fontScale
            val capacity = ((maxWidth.value / fontScale - 28f) / 8.5f).toInt().coerceAtLeast(8)
            val rows = ceil(weeks.size.toDouble() / capacity).toInt()
            val columns = ceil(weeks.size.toDouble() / rows).toInt()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                weeks.chunked(columns).forEach { band ->
                    HabitWeeks(band, columns, day, today, done, missed, off) { selected = it }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LegendMark(done, tr("Выполнено"))
            LegendMark(missed, tr("Пропуск"))
            LegendMark(off, tr("Вне плана"))
        }
        Text(RuText.dateWithYear(day) + " · " + status, style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant)
    }
}

@Composable
private fun LegendMark(color: Color, label: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, RoundedCornerShape(2.dp)))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Столбец — неделя с понедельника. Нажатие показывает дату и время и не меняет отметку. */
@Composable
private fun HabitWeeks(
    weeks: List<List<HeatCell>>, columns: Int, selected: Long, today: Long,
    done: Color, missed: Color, off: Color, select: (Long) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp, color = colors.onSurfaceVariant)
    val weekdays = listOf(0, 2, 4, 6).associateWith { measurer.measure(RuText.weekdayShort(DayOfWeek.of(it + 1)), style) }
    val left = weekdays.values.maxOf { it.size.width } + with(LocalDensity.current) { 6.dp.toPx() }
    val top = weekdays.values.maxOf { it.size.height } + with(LocalDensity.current) { 4.dp.toPx() }
    val first = weeks.first().first().day
    val last = minOf(today, weeks.last().last().day)
    val range = RuText.dateWithYear(first) + " – " + RuText.dateWithYear(last)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val step = ((constraints.maxWidth - left) / columns).coerceIn(1f, with(LocalDensity.current) { 17.dp.toPx() })
        val height = with(LocalDensity.current) { (top + 7 * step + 3.dp.toPx()).toDp() }
        Canvas(Modifier.fillMaxWidth().height(height).semantics { contentDescription = range }
            .pointerInput(first, last, step, left, top) {
                detectTapGestures { point ->
                    if (point.x < left || point.y < top) return@detectTapGestures
                    val week = ((point.x - left) / step).toInt()
                    val row = ((point.y - top) / step).toInt()
                    val date = first + week * 7 + row
                    if (row < 7 && date <= last) select(date)
                }
            }) {
            val gap = minOf(step / 4f, 2.dp.toPx())
            val side = step - gap
            val radius = CornerRadius(side * .22f)
            weekdays.forEach { (row, label) ->
                drawText(label, topLeft = Offset(0f, top + row * step + (side - label.size.height) / 2))
            }
            var labelEnd = 0f
            weeks.forEachIndexed { index, week ->
                val x = left + index * step
                val date = LocalDate.ofEpochDay(week.first().day)
                if (index == 0 || date.dayOfMonth <= 7) {
                    val month = date.month.getDisplayName(DateTextStyle.SHORT_STANDALONE, Strings.locale()).take(3)
                    val label = measurer.measure(month, style)
                    // Неполный месяц в начале полосы не должен вытеснить подпись следующего.
                    val nextMonth = x + ((date.lengthOfMonth() - date.dayOfMonth) / 7 + 1) * step
                    if (x >= labelEnd && x + label.size.width <= minOf(size.width, nextMonth - gap)) {
                        drawText(label, topLeft = Offset(x, 0f))
                        labelEnd = x + label.size.width + 4.dp.toPx()
                    }
                }
                week.forEachIndexed { row, cell ->
                    if (!cell.future) {
                        val point = Offset(x, top + row * step)
                        val color = when {
                            cell.done -> done
                            cell.scheduled && cell.day < today -> missed
                            else -> off
                        }
                        drawRoundRect(color, point, Size(side, side), radius)
                        if (cell.day == selected || (cell.day == today && cell.scheduled && !cell.done)) {
                            val border = if (cell.day == selected) colors.onSurface else colors.primaryInk
                            drawRoundRect(border, point, Size(side, side), radius, style = Stroke(1.3.dp.toPx()))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Кружок привычки не отправляет одно и то же дважды. Быстрое двойное нажатие приходило, пока база ещё не ответила: «отметить»
 * и следом «снять» отменяли друг друга — визуально ничего не происходило. Теперь, пока ответ не пришёл (не изменились
 * [key] — отметки привычки), то же желаемое состояние повторно не уходит; ответ так и не пришёл — кружок снова нажимается.
 */
@Composable
internal fun guardHabitToggle(vararg key: Any?, onToggle: () -> Unit): (Boolean) -> Unit {
    var pending by remember(*key) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(pending) {
        if (pending != null) {
            kotlinx.coroutines.delay(REJECT_RESET_MS)
            pending = null
        }
    }
    return { want: Boolean ->
        if (pending != want) {
            pending = want
            onToggle()
        }
    }
}

/** Последние 7 дней: отметить или снять отметку за прошедший день. */
@Composable
internal fun LastWeek(habit: HabitInfo, today: Long, onToggle: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale
        val cell = maxOf(48.dp, 38.dp * scale)
        val columns = if (maxWidth >= cell * 7) 7 else (maxWidth / cell).toInt().coerceIn(1, 4)
        val diameter = maxOf(36.dp, 22.dp * scale)
        val (doneFill, doneMark) = doneColors(colors.background.luminance() < 0.5f)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (week in (today - 6..today).toList().chunked(columns)) {
                Row(Modifier.fillMaxWidth()) {
                    for (d in week) {
                        // Дни до того, как привычку начали вести, не нажимаются и не красятся: правило такую отметку не ставит, серия
                        // и кольцо её не считают — а раньше здесь светились зелёные кружки, которых в счёте не было.
                        val tracked = d >= habit.startDay
                        val done = tracked && d in habit.doneDays
                        val scheduled = Habits.isScheduled(habit, d)
                        val toggle = guardHabitToggle(habit.doneDays, d) { onToggle(d) }
                        val action = if (tracked) Modifier.toggleable(done, role = Role.Checkbox, onValueChange = toggle) else Modifier
                        Column(Modifier.weight(1f).then(action).semantics { contentDescription = RuText.dateWithYear(d) },
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            val dow = LocalDate.ofEpochDay(d).dayOfWeek
                            Text(
                                RuText.weekdayShort(dow),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (d == today) colors.primary else colors.onSurfaceVariant,
                            )
                            Box(
                                Modifier
                                    .padding(top = 4.dp)
                                    .size(diameter)
                                    .background(if (done) doneFill else colors.surface, CircleShape)
                                    .border(1.5.dp, if (scheduled) colors.primary else colors.outlineVariant, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    LocalDate.ofEpochDay(d).dayOfMonth.toString(),
                                    color = if (done) doneMark else if (tracked) colors.onSurface else colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                            habit.markMinutes[d]?.let { Text(RuText.time(it), style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                    if (week.size < columns) Spacer(Modifier.weight((columns - week.size).toFloat()))
                }
            }
        }
    }
}
