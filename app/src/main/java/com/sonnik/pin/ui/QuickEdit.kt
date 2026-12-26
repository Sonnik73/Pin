package com.sonnik.pin.ui

import com.sonnik.pin.engine.HelpTopic
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.tr

/**
 * Быстрая правка задачи — панель снизу: название, день, время, важность. «Развернуть» — полный редактор: он начинает
 * с набранного здесь ([onExpand] получает черновик), а не с сохранённой записи.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickEditSheet(
    entry: EntryEntity,
    today: Long,
    onSave: (TaskDraft) -> Unit,
    onExpand: (TaskDraft) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        QuickEditContent(entry, today, onSave = { onSave(it); onDismiss() }, onExpand = onExpand)
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun QuickEditContent(entry: EntryEntity, today: Long, onSave: (TaskDraft) -> Unit, onExpand: (TaskDraft) -> Unit = {}) {
    val base = requireNotNull(rememberEditorEntry(entry))
    var title by rememberSaveable(entry.id) { mutableStateOf(entry.title) }
    var day by rememberSaveable(entry.id) { mutableStateOf(entry.dueDay ?: today) }
    var time by rememberSaveable(entry.id) { mutableStateOf(entry.timeMinutes) }
    var important by rememberSaveable(entry.id) { mutableStateOf(entry.entryPriority == Priority.HIGH) }
    var pickTime by rememberSaveable { mutableStateOf(false) }

    /** Весь черновик: панели не видно полей (описание, повтор, теги), но и их она не снимает с записи. */
    fun draft() = TaskDraft(
        title = title.trim(),
        opened = base,
        body = base.body,
        day = day,
        timeMinutes = time,
        // Важность переключается, «низкий» сохраняется, если его не трогали.
        priority = if (important) Priority.HIGH else base.entryPriority.takeIf { it != Priority.HIGH } ?: Priority.NORMAL,
        tags = base.tagList,
        repeat = base.rule,
        listId = base.listId,
        personIds = base.personIdList,
        reminders = TaskDraft.of(base, today).remindersFor(time),
    )

    val confirmDate = dateConfirmation(base, today)
    fun save() {
        if (title.isBlank()) return
        confirmDate(draft(), onSave)
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 8.dp).navigationBarsPadding().imePadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DocumentLinks("tasks/" + entry.id)
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(tr("Что сделать")) },
                trailingIcon = { HelpButton(HelpTopic.TASK) },
                keyboardOptions = SENTENCES,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(today to tr("Сегодня"), today + 1 to tr("Завтра"), today + 7 to tr("Через неделю")).forEach { (d, label) ->
                    PinFilterChip(selected = day == d, onClick = { day = d }, label = { Text(label) })
                }
                if (day !in listOf(today, today + 1, today + 7)) {
                    PinFilterChip(selected = true, onClick = {}, label = { Text(RuText.relativeDayWithDate(day, today)) })
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PinFilterChip(selected = time != null, onClick = { pickTime = true }, label = { Text(time?.let { "🕑 " + RuText.time(it) } ?: tr("🕑 Без времени")) })
                PinFilterChip(selected = important, onClick = { important = !important }, label = { Text(if (important) tr("❗ Важная") else tr("Важная")) })
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            PinTextButton(onClick = { onExpand(draft()) }) { Text(tr("Развернуть ↗")) }
            PinButton(onClick = ::save, enabled = title.isNotBlank()) { Text(tr("Сохранить")) }
        }
    }
    if (pickTime) {
        val initial = time ?: (9 * 60)
        val state = rememberTimePickerState(initialHour = initial / 60, initialMinute = initial % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            title = { Text(tr("Время")) },
            // Окно диалога даёт пикеру локаль системы — внутри нужна локаль интерфейса.
            text = { UiLanguage { TimePicker(state = state) } },
            confirmButton = { PinTextButton(onClick = { time = state.hour * 60 + state.minute; pickTime = false }) { Text(tr("Готово")) } },
            dismissButton = { PinTextButton(onClick = { time = null; pickTime = false }) { Text(tr("Без времени")) } },
        )
    }
}
