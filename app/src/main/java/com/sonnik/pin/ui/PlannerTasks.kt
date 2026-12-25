package com.sonnik.pin.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.*
import com.sonnik.pin.engine.*
import java.time.*

class QuickActions(
    val duplicate: (TaskDraft) -> Unit,
    val move: (EntryEntity, Long, Int?) -> Unit,
)
internal val LocalQuickActions = staticCompositionLocalOf<QuickActions?> { null }

internal fun weekend(day: Long): Long {
    val weekday = LocalDate.ofEpochDay(day).dayOfWeek.value
    return day + (6 - weekday).let { if (it <= 0) it + 7 else it }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun quickMenu(entry: EntryEntity, today: Long, done: Boolean, actions: QuickActions?, body: String): List<Pair<String, () -> Unit>> {
    if (actions == null || entry.entryType !in setOf(EntryType.ONE_TIME, EntryType.RECURRING)) return emptyList()
    var picking by remember(entry.id) { mutableStateOf(false) }
    if (picking) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = maxOf(today, entry.dueDay ?: today) * 86400000L)
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                PinTextButton(enabled = (picker.selectedDateMillis ?: 0) >= today * 86400000L, onClick = {
                    picker.selectedDateMillis?.let { actions.move(entry, it / 86400000L, null) }
                    picking = false
                }) { Text(tr("Перенести")) }
            },
            dismissButton = { PinTextButton(onClick = { picking = false }) { Text(tr("Отмена")) } },
        ) { PlannerDatePicker(state = picker) }
    }
    return buildList {
        if (!done) {
            add(tr("На вечер") + " · 18:00" to {
                val now = LocalDateTime.now()
                val day = maxOf(today, now.toLocalDate().toEpochDay() + if (now.hour >= 18) 1 else 0)
                actions.move(entry, day, 1080)
            })
            add(tr("На выходные") to { actions.move(entry, weekend(today), null) })
            add(tr("На дату…") to { picking = true })
        }
        add(tr("Дублировать") to {
            actions.duplicate(TaskDraft.of(entry, today).copy(day = maxOf(today, entry.dueDay ?: today), body = Markdown.resetChecklist(body)))
        })
    }
}

@Composable
internal fun ChecklistProgress(body: String) {
    val (done, total) = remember(body) { Markdown.checklist(body) }
    if (total > 0) LinearProgressIndicator(progress = { done.toFloat() / total },
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(3.dp))
}

/** В невысоком окне календарь прокручивается независимо от подтверждения диалога. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlannerDatePicker(
    state: DatePickerState,
    showModeToggle: Boolean = true,
    title: (@Composable () -> Unit)? = null,
) {
    BoxWithConstraints {
        val compact = maxHeight < 490.dp
        val scroll = rememberScrollState()
        // В коротком окне после выбора из нижней недели возвращаем выбранную дату в поле зрения.
        LaunchedEffect(state.selectedDateMillis) {
            if (state.displayMode == DisplayMode.Picker && scroll.value > 0) scroll.scrollTo(0)
        }
        Column(Modifier.verticalScroll(scroll)) {
            DatePicker(
                state = state,
                showModeToggle = showModeToggle || compact,
                title = title ?: if (compact) null else ({
                    DatePickerDefaults.DatePickerTitle(displayMode = state.displayMode, modifier = Modifier.padding(start = 24.dp, top = 16.dp))
                }),
            )
        }
    }
}
