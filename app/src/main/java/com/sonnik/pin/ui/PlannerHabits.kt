package com.sonnik.pin.ui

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
            FilterChip(value.icon == icon, { change(value.copy(icon = icon)) }, { Text(icon.ifEmpty { "—" }) })
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (i in 0..inks.size) FilterChip(value.color == i, { change(value.copy(color = i)) }, {
            Text(if (i == 0) tr("Авто") else "●", color = habitInk(i))
        })
    }
    val until = value.breaks.firstOrNull { today in it }?.last
    Text(tr("Пауза") + (until?.let { " · " + tr("Возврат {0}", LocalDate.ofEpochDay(it + 1)) } ?: ""))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (n in listOf(0, 1, 7, 14, 30)) {
            FilterChip((until?.minus(today)?.plus(1) ?: 0L) == n.toLong(), { change(value.pause(today,n)) },
                { Text(if (n == 0) tr("Без паузы") else "$n " + RuText.plural(n, "день", "дня", "дней")) })
        }
    }
}

@Composable
internal fun HabitWeek(h: HabitInfo, today: Long) {
    if (LocalPlanner.current.compact) return
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        for (day in today-6..today) {
            val color = when {
                day in h.doneDays -> habitInk(h.color)
                Habits.isScheduled(h,day) -> MaterialTheme.colorScheme.outline
                else -> MaterialTheme.colorScheme.outlineVariant
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(LocalDate.ofEpochDay(day).dayOfMonth.toString(), style = MaterialTheme.typography.labelSmall)
                Text(if (day in h.doneDays) "✓" else if (Habits.isScheduled(h,day)) "○" else "–", color = color, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
