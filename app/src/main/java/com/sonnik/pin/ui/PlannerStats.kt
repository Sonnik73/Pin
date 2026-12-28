package com.sonnik.pin.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.engine.*
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.UUID

internal fun comparison(events: List<StatEvent>, today: Long): Pair<Int, Int> {
    val monday = today - LocalDate.ofEpochDay(today).dayOfWeek.value + 1
    val days = Stats.days(events, monday - 7, today)
    return days.filter { it.day >= monday }.sumOf { it.done } to days.filter { it.day <= today - 7 }.sumOf { it.done }
}

@Composable
internal fun Trends(events: List<StatEvent>, today: Long, days: List<DayStat>, habits: List<HabitInfo>, entries: Map<String, EntryEntity>) {
    val (current, previous) = remember(events, today) { comparison(events, today) }
    val best = remember(days) {
        days.groupBy { LocalDate.ofEpochDay(it.day).dayOfWeek }.mapValues { it.value.sumOf { d -> d.done } }
            .maxByOrNull { it.value }?.takeIf { it.value > 0 }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("С понедельника: {0} · за те же дни прошлой недели: {1}", current, previous))
        best?.let { Text(tr("Больше всего выполнено: {0} · {1}", it.key.getDisplayName(TextStyle.FULL, Strings.locale()), it.value)) }
        if (habits.isNotEmpty()) {
            Text(tr("Привычки · последние 7 дней"), style = MaterialTheme.typography.titleSmall)
            val counts = remember(habits, today) {
                (today - 6..today).map { day ->
                    val planned = habits.filter { Habits.isScheduled(it,day) }
                    planned.count { day in it.doneDays } to planned.size
                }
            }
            Row(Modifier.fillMaxWidth()) {
                counts.forEachIndexed { index, (done, total) ->
                    Column(Modifier.weight(1f).padding(horizontal = 2.dp)) {
                        Text(LocalDate.ofEpochDay(today - 6 + index).dayOfMonth.toString(), style = MaterialTheme.typography.labelSmall)
                        LinearProgressIndicator(progress = { if (total == 0) 0f else done.toFloat()/total }, modifier = Modifier.fillMaxWidth())
                        Text(if (total == 0) "—" else "$done/$total", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        val failures = remember(events, days) {
            events.filter { days.isNotEmpty() && it.event == "FAILED" && it.kind !in Stats.NOT_TASKS && it.day in days.first().day..today }
                .sortedByDescending { it.day }.associateBy {
                    "reason." + UUID.nameUUIDFromBytes("${it.entryId}:${it.day}:${it.occurrenceDay}:${it.timestamp}".toByteArray())
                }
        }
        if (failures.isNotEmpty()) {
            val p = LocalPlanner.current
            var expanded by remember { mutableStateOf(false) }
            val reasons = listOf(tr("Не указано"), tr("Не хватило времени"), tr("Самочувствие"), tr("Смена планов"), tr("Жду ответа"), tr("Другое"))
            fun reason(k: String) = reasons.getOrNull(p[k].toIntOrNull() ?: 0) ?: reasons.first()
            PinTextButton(onClick = { expanded = !expanded }) { Text(tr("Причины невыполнения") + if (expanded) " ▴" else " ▾") }
            Text(failures.keys.groupingBy { reason(it) }.eachCount().entries.joinToString(" · ") { it.key + " " + it.value })
            if (expanded) {
                Text(tr("Причины сохраняются на этом устройстве"), style = MaterialTheme.typography.bodySmall)
                for ((key, event) in failures) {
                    var menu by remember(key) { mutableStateOf(false) }
                    Box {
                        PinTextButton(onClick = { menu = true }) {
                            Text("${LocalDate.ofEpochDay(event.day)} · ${entries[event.entryId]?.title ?: "—"} · ${reason(key)}")
                        }
                        DropdownMenu(menu, { menu = false }) {
                            reasons.forEachIndexed { index, text ->
                                DropdownMenuItem(text = { Text(text) }, onClick = { p[key] = index.toString(); menu = false })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ChartDetails(buckets: List<StatBucket>, events: List<StatEvent>, entries: Map<String, EntryEntity>,
    board: TodayBoard, open: (String) -> Unit, draw: @Composable (Modifier) -> Unit) {
    var selected by remember(buckets) { mutableStateOf<StatBucket?>(null) }
    draw(Modifier.pointerInput(buckets) {
        detectTapGestures { point ->
            val bucket = buckets.getOrNull((point.x / size.width * buckets.size).toInt())
            selected = if (bucket == selected) null else bucket
        }
    })
    val bucket = selected
    if (bucket == null) {
        Text(tr("Нажмите на столбец, чтобы увидеть задачи"), style = MaterialTheme.typography.bodySmall)
    } else {
        Text("${LocalDate.ofEpochDay(bucket.from)} — ${LocalDate.ofEpochDay(bucket.to)} · ${bucket.done}/${bucket.planned}")
        val records = remember(events, bucket) {
            events.filter { it.day in bucket.from..bucket.to && Stats.inPlan(it) }
        }
        val pending = if (bucket == buckets.lastOrNull()) board.rolledOver + board.today else emptyList()
        if (records.isEmpty() && pending.isEmpty()) Text(tr("Нет записей"))
        for (task in pending) {
            Text("○ " + task.title, Modifier.fillMaxWidth().clickable { open(task.id) }.padding(vertical = 8.dp))
        }
        for (event in records) {
            val entry = entries[event.entryId]?.takeUnless { it.deleted }
            Text((if (event.event == "DONE") "✓ " else "○ ") + (entry?.title ?: "—"),
                Modifier.fillMaxWidth().clickable(enabled = entry != null) { open(event.entryId) }.padding(vertical = 8.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StatsTiles(
    summary: StatsSummary,
    tile: @Composable (String, String, String, Modifier) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth / LocalDensity.current.fontScale
        val columns = when {
            width >= 600.dp -> 4
            width >= 265.dp -> 2
            else -> 1
        }
        FlowRow(
            maxItemsInEachRow = columns,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val cell = Modifier.weight(1f)
            tile(tr("Выполнено"), summary.done.toString(), tr("по плану: {0}", summary.planned), cell)
            val share = summary.onTimeShare?.let { "${(it * 100).roundToInt()}%" } ?: "—"
            tile(tr("Вовремя"), share, tr("не позже исходного дня"), cell)
            tile(tr("Переносы"), summary.rolledOver.toString(), tr("пропуски: {0}", summary.missed), cell)
            val days = RuText.plural(summary.currentStreak, "день", "дня", "дней")
            tile(tr("Серия"), summary.currentStreak.toString(),
                tr("{0} без долгов\nлучшая серия: {1}", days, summary.bestStreak), cell)
        }
    }
}

/** Крайние даты важнее промежуточных. Подписи помещаются в холст с учётом ширины шрифта. */
internal fun chartLabels(width: Float, widths: List<Int>, gap: Float): Map<Int, Float> {
    if (widths.isEmpty()) return emptyMap()
    val step = width / widths.size
    val last = widths.lastIndex
    val positions = mutableMapOf<Int, Float>()
    val right = width - widths.last()
    if (right < 0) return emptyMap()
    val end = minOf(right, width - (step + widths.last()) / 2)
    var left = 0f
    for (i in 0 until last) {
        val x = maxOf(0f, step * (i + .5f) - widths[i] / 2f)
        if (x >= left && x + widths[i] + gap <= end) {
            positions[i] = x
            left = x + widths[i] + gap
        }
    }
    positions[last] = end
    return positions
}

@Composable
internal fun StatsBarChart(buckets: List<StatBucket>, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val style = androidx.compose.ui.text.TextStyle(fontSize = 10.sp, color = colors.onSurfaceVariant)
    val measurer = rememberTextMeasurer()
    Canvas(modifier) {
        if (buckets.isEmpty()) return@Canvas
        val max = maxOf(1, buckets.maxOf { it.done + it.debts })
        val scale = measurer.measure(max.toString(), style)
        val labels = buckets.map { measurer.measure(it.label, style) }
        val gap = 3.dp.toPx()
        val top = scale.size.height + gap
        val bottom = size.height - labels.maxOf { it.size.height } - gap
        if (bottom <= top) return@Canvas
        val unit = (bottom - top) / max
        val step = size.width / buckets.size
        val bar = (step * .62f).coerceAtMost(32.dp.toPx())
        val radius = CornerRadius(4.dp.toPx())
        drawText(scale, topLeft = Offset.Zero)
        for (y in listOf(top, (top + bottom) / 2, bottom)) {
            drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }
        buckets.forEachIndexed { index, bucket ->
            val x = step * index + (step - bar) / 2
            val done = unit * bucket.done
            val debt = unit * bucket.debts
            if (done > 0) drawRoundRect(colors.primary, Offset(x, bottom - done), Size(bar, done), radius)
            if (debt > 0) drawRoundRect(colors.tertiary, Offset(x, bottom - done - debt), Size(bar, debt), radius)
        }
        chartLabels(size.width, labels.map { it.size.width }, gap).forEach { (index, x) ->
            drawText(labels[index], topLeft = Offset(x, bottom + gap))
        }
    }
}

/** Подпись и число сохраняют место даже при крупном шрифте и длинном названии тега. */
@Composable
internal fun StatsBars(items: List<Pair<String, Int>>) {
    val max = maxOf(1, items.maxOfOrNull { it.second } ?: 1)
    val color = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (label, n) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Canvas(Modifier.weight(1f).height(12.dp)) {
                    val radius = CornerRadius(size.height / 2)
                    drawRoundRect(track, cornerRadius = radius)
                    drawRoundRect(color, size = Size(size.width * n / max, size.height), cornerRadius = radius)
                }
                Text("$n", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** Подписи к важным датам в «Итогах». */
private object MomentStatsText {
    fun ago(e: Moments.Entry, today: Long): String =
        if (e.start == today) tr("сегодня") else tr("{0} назад", Moments.span(e.start, today))

    fun ahead(e: Moments.Entry, today: Long): String = tr("через {0}", Moments.span(today, e.start))

    // Приставку «идёт: » и хвост « · по настоящее время» снимает само ядро (Moments.Counter.detailShort): строка больше не сверяется с его текстом.
    fun activeDetail(e: Moments.Entry, today: Long): String =
        Moments.counter(e.start, e.end, today, e.ongoing).detailShort.orEmpty()

    fun year(y: Moments.YearRow): String =
        listOfNotNull(
            y.count.takeIf { it > 0 }?.let { "$it " + RuText.plural(it, "запись", "записи", "записей") },
            y.periodDays.takeIf { it > 0 }?.let { tr("{0} в периодах", Moments.days(it)) },
        ).joinToString(" · ")
}

@Composable
internal fun MomentStatsBlock(moments: List<Moments.Entry>, today: Long, onOpen: (String) -> Unit) {
    val stats = remember(moments, today) { Moments.stats(moments, today) }
    @Composable
    fun Line(left: String, right: String, id: String? = null) {
        val modifier = Modifier.fillMaxWidth().then(if (id != null) Modifier.clickable { onOpen(id) } else Modifier)
        BoxWithConstraints(modifier.padding(vertical = 4.dp)) {
            val label = MaterialTheme.typography.labelLarge
            val ink = MaterialTheme.colorScheme.onSurfaceVariant
            if (maxWidth < 350.dp * LocalDensity.current.fontScale) {
                Column {
                    Text(left)
                    Text(right, style = label, color = ink)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(left, Modifier.weight(1f))
                    Text(right, Modifier.widthIn(max = this@BoxWithConstraints.maxWidth * .6f), style = label, color = ink)
                }
            }
        }
    }
    @Composable
    fun Section(title: String) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primaryInk, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
    }
    @Composable
    fun Timeline(modifier: Modifier) {
        Column(modifier) {
            if (stats.active.isNotEmpty()) {
                Section(tr("Сейчас идёт"))
                stats.active.forEach { Line(it.title, MomentStatsText.activeDetail(it, today), it.id) }
            }
            if (stats.last != null || stats.next != null) Section(tr("Последнее и ближайшее"))
            stats.last?.let { Line(it.title, MomentStatsText.ago(it, today), it.id) }
            stats.next?.let { Line(it.title, MomentStatsText.ahead(it, today), it.id) }
            if (stats.years.isNotEmpty()) {
                Section(tr("По годам"))
                stats.years.take(Stats.YEARS_SHOWN).forEach { Line(it.year.toString(), MomentStatsText.year(it)) }
            }
        }
    }
    @Composable
    fun Groups(modifier: Modifier) {
        Column(modifier) {
            Section(tr("По группам"))
            stats.groups.forEach { (name, s) ->
                Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                Text(s.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Text(stats.total.text, style = MaterialTheme.typography.bodyLarge)
    // FlowRow запрашивает у взвешенных колонок intrinsic-размеры, которых нет у BoxWithConstraints.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (stats.groups.isEmpty() || maxWidth < 640.dp * LocalDensity.current.fontScale) {
            Column {
                Timeline(Modifier.fillMaxWidth())
                if (stats.groups.isNotEmpty()) Groups(Modifier.fillMaxWidth())
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Timeline(Modifier.weight(1f))
                Groups(Modifier.weight(1f))
            }
        }
    }
}
