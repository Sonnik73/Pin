package com.sonnik.pin.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.DateEdit
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.engine.*

/** Дата в редакторе — ближайшая задача. Без переноса передаём прежний якорь серии. */
internal fun TaskDraft.forEditorSave(entry: EntryEntity?): TaskDraft =
    if (entry != null && repeat != null && repeat == entry.rule && day == entry.dueDay)
        copy(day = entry.repeatAnchor ?: day) else this

private class PendingDate(val draft: TaskDraft, val submit: (TaskDraft) -> Unit)

@Composable
internal fun dateConfirmation(entry: EntryEntity?, today: Long): (TaskDraft, (TaskDraft) -> Unit) -> Unit {
    var pending by remember(entry?.id) { mutableStateOf<PendingDate?>(null) }
    val prompt = rememberMovePrompt(entry?.id)
    fun confirm(draft: TaskDraft, submit: (TaskDraft) -> Unit) {
        if (entry == null) submit(draft)
        else prompt.ask(entry, draft.day, draft.timeMinutes) { reason ->
            submit(draft.forEditorSave(entry).copy(moveReason = reason.ifEmpty { null }))
        }
    }
    val request = pending
    if (request != null && entry != null) {
        val draft = request.draft
        val series = draft.repeat != null
        val shifted = if (series) draft.shiftedSeries(entry) else draft
        fun accept(value: TaskDraft) {
            pending = null
            confirm(value, request.submit)
        }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(if (series) tr("Что перенести?") else tr("Вернуть задачу в работу?")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(RuText.dateWithYear(draft.day))
                    if (series) {
                        PinButton({ accept(draft.copy(dateEdit = DateEdit.OCCURRENCE)) }, Modifier.fillMaxWidth()) {
                            Text(tr("Только этот повтор"))
                        }
                        Text(tr("Дальше по прежнему расписанию") + " · " + RepeatRule.describe(requireNotNull(draft.repeat)))
                        PinOutlinedButton({ accept(shifted) }, Modifier.fillMaxWidth()) { Text(tr("Всю серию")) }
                        Text(tr("Новое расписание") + " · " + RepeatRule.describe(requireNotNull(shifted.repeat)))
                    } else {
                        Text(tr("Предыдущее выполнение останется в истории."))
                        PinButton({ accept(draft.copy(dateEdit = DateEdit.REOPEN)) }, Modifier.fillMaxWidth()) {
                            Text(tr("Вернуть в работу"))
                        }
                        PinOutlinedButton({ accept(draft) }, Modifier.fillMaxWidth()) { Text(tr("Оставить выполненной")) }
                    }
                }
            },
            confirmButton = { PinTextButton({ pending = null }) { Text(tr("Отмена")) } },
        )
    }
    return { draft, submit ->
        val changed = entry != null && draft.day != entry.dueDay
        val series = entry?.entryType == EntryType.RECURRING && draft.repeat != null && draft.repeat == entry.rule
        val completed = entry?.entryStatus == TaskStatus.DONE && draft.repeat == null && draft.day > today
        if (changed && (series || completed)) pending = PendingDate(draft, submit)
        else confirm(draft, submit)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MoveNotice(day: Long, calendar: Boolean, onCalendar: () -> Unit, onUndo: () -> Unit) {
    Surface(Modifier.widthIn(max = 540.dp).padding(horizontal = 10.dp), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 6.dp) {
        FlowRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Перенесено") + " · " + RuText.dateWithYear(day), Modifier.padding(vertical = 12.dp))
            if (calendar) PinTextButton(onClick = onCalendar) { Text(tr("Открыть календарь")) }
            PinTextButton(onClick = onUndo) { Text(tr("Отменить")) }
        }
    }
}
