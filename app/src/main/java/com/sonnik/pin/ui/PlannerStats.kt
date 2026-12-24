package com.sonnik.pin.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
            events.filter { it.kind !in Stats.NOT_TASKS && it.day in bucket.from..bucket.to &&
                (it.event == "DONE" || it.event == "ROLLED" || (it.event in setOf("MISSED","FAILED") && it.rollovers == 0)) }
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
