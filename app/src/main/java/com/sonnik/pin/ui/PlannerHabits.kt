package com.sonnik.pin.ui

import androidx.compose.foundation.border
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.HabitDesign
import com.sonnik.pin.engine.*
import java.time.LocalDate

private val inks = listOf(Color(0xff008b87), Color(0xff8074ed), Color(0xffd75a43), Color(0xff3378d6))
@Composable
internal fun habitInk(index: Int) = inks.getOrNull(index - 1) ?: MaterialTheme.colorScheme.tertiary

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HabitOptions(value: HabitDesign, today: Long, change: (HabitDesign) -> Unit) {
    Text(tr("Значок и цвет"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (icon in listOf("", "💧","📚","🚶","🌿","💪","☀","☾")) {
            PinFilterChip(value.icon == icon, { change(value.copy(icon = icon)) }, { Text(icon.ifEmpty { "—" }) })
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (i in 0..inks.size) PinFilterChip(value.color == i, { change(value.copy(color = i)) }, {
            Text(if (i == 0) tr("Авто") else "●", color = habitInk(i))
        })
    }
    val until = value.breaks.firstOrNull { today in it }?.last
    Text(tr("Пауза") + (until?.let { " · " + tr("Возврат {0}", LocalDate.ofEpochDay(it + 1)) } ?: ""))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (n in listOf(0, 1, 7, 14, 30)) {
            PinFilterChip((until?.minus(today)?.plus(1) ?: 0L) == n.toLong(), { change(value.pause(today,n)) },
                { Text(if (n == 0) tr("Без паузы") else "$n " + RuText.plural(n, "день", "дня", "дней")) })
        }
    }
}

@Composable
internal fun HabitWeek(h: HabitInfo, today: Long) {
    if (LocalPlanner.current.compact) return
    val colors = MaterialTheme.colorScheme
    val accent = habitInk(h.color)
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        for (day in today - 6..today) {
            val marked = day in h.doneDays
            val scheduled = Habits.isScheduled(h, day)
            val date = LocalDate.ofEpochDay(day).dayOfMonth.toString()
            val state = if (marked) "✓" else if (scheduled) "○" else "–"
            Box(
                Modifier.sizeIn(minWidth = 26.dp, minHeight = 26.dp)
                    .semantics { contentDescription = "$date $state" }
                    .then(when {
                        marked -> Modifier.background(accent.copy(alpha = 0.18f), CircleShape)
                        day == today -> Modifier.border(1.dp, colors.outline, CircleShape)
                        else -> Modifier
                    }),
                contentAlignment = Alignment.Center,
            ) {
                Text(date, style = MaterialTheme.typography.labelMedium,
                    color = if (scheduled || marked) colors.onSurface else colors.onSurfaceVariant)
                if (marked) Box(Modifier.align(Alignment.BottomCenter).size(4.dp).background(accent, CircleShape))
            }
        }
    }
}
