package com.sonnik.pin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.*
import java.time.*
import kotlin.math.abs
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot

internal val blockTitles get() = linkedMapOf("events" to tr("События"), "tasks" to tr("На сегодня"), "habits" to tr("Привычки"),
    "rolled" to tr("Перенесённые"), "done" to tr("Выполнено"), "soon" to tr("Скоро"))

internal fun <T> ordered(items: List<T>, order: String, key: (T) -> String): List<T> {
    if (order.isBlank()) return items
    val ranks = order.split(',').withIndex().associate { it.value to it.index }
    return items.sortedBy { ranks[key(it)] ?: Int.MAX_VALUE }
}

// Оформление и порядок локальны. Ключи не зависят от языка интерфейса.
internal class PlannerOptions(
    private val load: (String) -> String = { "" },
    private val save: (String, String) -> Unit = { _, _ -> },
) {
    val handleCenters = mutableMapOf<Pair<String, String>, Float>()
    private val values = mutableStateMapOf<String, String>()
    operator fun get(key: String) = values[key] ?: load(key)
    operator fun set(key: String, value: String) {
        values[key] = value
        save(key, value)
    }

    var wallpaperEnabled: Boolean
        get() = this["wallpaper"] != "0"
        set(value) { this["wallpaper"] = if (value) "1" else "0" }

    var parallaxEnabled: Boolean
        get() = this["parallax"] != "0"
        set(value) { this["parallax"] = if (value) "1" else "0" }

    fun wallpaperLevel(style: PinStyle) = this["wallpaper.${style.name}"].toIntOrNull()?.coerceIn(0, 100)
        ?: style.panorama?.level ?: 100

    fun setWallpaperLevel(style: PinStyle, percent: Int) {
        this["wallpaper.${style.name}"] = percent.coerceIn(0, 100).toString()
    }

    val compact get() = this["compact"] == "1"
    var motionMode: MotionMode
        get() {
            val key = this["motion"]
            return MotionMode.entries.firstOrNull { it.key == key } ?: MotionMode.FULL
        }
        set(value) { this["motion"] = value.key }
    val motion get() = motionMode != MotionMode.OFF
    val depth get() = this["depth"].toIntOrNull()?.coerceIn(50,150) ?: 100
    val blocks get() = ordered(blockTitles.keys.toList(), this["blocks"]) { it }
    // Впервые показываем выполненные дела одной строкой. Явный выбор сохраняется и при обновлении.
    fun folded(id: String) = when (this["fold.$id"]) {
        "1" -> true
        "0" -> false
        else -> id == "done"
    }
    fun fold(id: String) { this["fold.$id"] = if (folded(id)) "0" else "1" }
    fun order(tasks: List<TaskSnapshot>, id: String) = ordered(tasks, this["order.$id"]) { it.id }
}

internal val LocalPlanner = staticCompositionLocalOf { PlannerOptions() }

@Composable
internal fun PlannerControls(tabs: Map<String, String>, phone: Boolean) {
    val p = LocalPlanner.current
    var open by remember { mutableStateOf(false) }
    MotionChoices(p)
    PinTextButton(onClick = { open = !open }) { Text(tr("Карточки и порядок разделов") + if (open) " ▴" else " ▾") }
    if (!open) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        @Composable fun flag(key: String, title: String) {
            val checked = p[key] == "1"
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f))
                Switch(checked, { p[key] = if (it) "1" else "0" })
            }
        }
        flag("compact", tr("Компактные карточки"))
        flag("drag", tr("Перетаскивание задач"))
        if (phone) flag("hide", tr("Прятать кнопку при прокрутке"))
        if (LocalStyle.current.raised) {
            Text(tr("Глубина теней"))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (level in listOf(50,100,150)) PinFilterChip(p.depth == level, { p["depth"] = level.toString() }, { Text("$level%") })
            }
        }
        for ((key, labels) in listOf("blocks" to blockTitles, "tabs" to tabs)) {
            val ids = ordered(labels.keys.toList(), p[key]) { it }
            Text(if (key == "blocks") tr("Порядок на сегодня") else tr("Порядок вкладок"), style = MaterialTheme.typography.titleMedium)
            ids.forEachIndexed { index, id ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(labels.getValue(id), Modifier.weight(1f))
                    for (step in listOf(-1,1)) IconButton(modifier = Modifier.semantics { contentDescription = labels.getValue(id) + if (step < 0) " ↑" else " ↓" }, enabled = index + step in ids.indices, onClick = {
                        p[key] = ids.toMutableList().apply { add(index + step, removeAt(index)) }.joinToString(",")
                    }) { Text(if (step < 0) "↑" else "↓") }
                }
            }
        }
        PinTextButton(onClick = {
            for (key in listOf("blocks","tabs","order.tasks","order.rolled")) p[key] = ""
            blockTitles.keys.forEach { p["fold.$it"] = "" }
        }) { Text(tr("Сбросить порядок")) }
    }
}

@Composable
internal fun DragHandle(id: String, tasks: List<TaskSnapshot>, task: TaskSnapshot) {
    val p = LocalPlanner.current
    if (p["drag"] != "1" || tasks.size < 2) return
    val key = id to task.id
    DisposableEffect(p, key) { onDispose { p.handleCenters.remove(key) } }
    var offset by remember { mutableFloatStateOf(0f) }
    Text(if (offset == 0f) "☰" else if (offset > 0) "↓" else "↑",
        Modifier.onGloballyPositioned {
            p.handleCenters[key] = it.positionInRoot().y + it.size.height / 2f
        }.pointerInput(tasks, id, task.id) {
            detectDragGestures(onDragCancel = { offset = 0f }, onDragEnd = {
                val index = tasks.indexOf(task)
                val target = p.handleCenters[key]?.let { origin ->
                    tasks.indices.minByOrNull { i ->
                        p.handleCenters[id to tasks[i].id]?.let { abs(it - origin - offset) } ?: Float.MAX_VALUE
                    }
                } ?: index
                if (index >= 0 && target != index) {
                    p["order.$id"] = tasks.toMutableList().apply { add(target, removeAt(index)) }.joinToString(",") { it.id }
                }
                offset = 0f
            }) { change, delta -> change.consume(); offset += delta.y }
        }.padding(horizontal = 8.dp, vertical = 18.dp), color = MaterialTheme.colorScheme.primaryInk)
}

@Composable
internal fun NextNotice(
    tasks: List<TaskSnapshot>,
    today: Long,
    boundary: Int,
    alarms: List<HabitAlarm>,
    untimedMinutes: Int,
    phone: Boolean = false,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30000); now = System.currentTimeMillis() } }
    val zone = ZoneId.systemDefault()
    val next = remember(tasks, today, boundary, alarms, untimedMinutes, now, zone) {
        (tasks.filter { it.status == TaskStatus.OPEN }.flatMap { task -> Reminders.moments(task, zone, boundary, untimedMinutes).map { Reminder(task.id, it.first, task.title) } } +
            alarms.flatMap { Reminders.habitMoments(it, today, zone, boundary) })
            .filter { it.at > now }.minByOrNull { it.at }
    } ?: return
    val time = Instant.ofEpochMilli(next.at).atZone(zone)
    val day = if (time.toLocalDate() == Instant.ofEpochMilli(now).atZone(zone).toLocalDate()) "" else "${time.dayOfMonth}.${time.monthValue} "
    val label = tr("Ближайшее напоминание")
    val date = day + RuText.time(time.hour * 60 + time.minute)
    val colors = MaterialTheme.colorScheme
    val style = LocalStyle.current
    val margin = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
    if (!style.illustrated) {
        Text("$label · $date · ${next.title}", margin, style = MaterialTheme.typography.bodyMedium, color = colors.primaryInk)
        return
    }
    val card = if (!phone || style == PinStyle.NOTEBOOK) margin else margin.fillMaxWidth()
        .background(colors.primary.copy(alpha = .06f), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 4.dp)
    Row(card, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Default.Notifications, contentDescription = null, modifier = Modifier.size(17.dp), tint = colors.primary)
        if (phone) {
            Column {
                Text(label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Text("$date · ${next.title}", style = MaterialTheme.typography.labelLarge, color = colors.primaryInk)
            }
        } else {
            Text("$label · $date · ${next.title}", style = MaterialTheme.typography.bodyMedium, color = colors.primaryInk)
        }
    }
}
