package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.ListEntity
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.engine.Attachments
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.Reminders
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskStatus
import java.io.File

/**
 * Части окна правки ([EditorContent]) — по одной на графу формы. Набранное и его проверки держит само окно, сюда
 * передаются значения и действия; у части есть только своя мелкая память (новый список и его ожидание, вопрос об удалении).
 * Значение, из которого обработчик считает новое (список напоминаний, текст описания), часть получает как чтение
 * состояния и читает заново в момент события — как раньше читал само окно.
 */

/** «Когда»: дата и время текстом; под датой — какой это день или пример, под ними три быстрых выбора дня. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WhenFields(
    dateText: String,
    onDateText: (String) -> Unit,
    day: Long?,
    today: Long,
    timeText: String,
    onTimeText: (String) -> Unit,
    time: Int?,
    /** Быстрый выбор дня меняет только дату: строка ошибки внизу окна, как и раньше, остаётся. */
    onPickDay: (Long) -> Unit,
) {
    Label("Когда")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        OutlinedTextField(
            dateText, onDateText,
            label = { Text("Дата") },
            textStyle = fieldTextStyle,
            singleLine = true,
            isError = day == null,
            supportingText = { Text(day?.let { RuText.relativeDayWithDate(it, today) } ?: "например, 4.11.2026") },
            modifier = Modifier.width(200.dp),
        )
        OutlinedTextField(
            timeText, onTimeText,
            label = { Text("Время") },
            textStyle = fieldTextStyle,
            singleLine = true,
            isError = timeText.isNotBlank() && time == null,
            supportingText = { Text("можно пусто") },
            modifier = Modifier.width(150.dp),
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Сегодня" to today, "Завтра" to today + 1, "Через неделю" to today + 7).forEach { (label, d) ->
            FilterChip(selected = day == d, onClick = { onPickDay(d) }, label = { Text(label) })
        }
    }
}

/** «Напоминания»: по строке на каждое («за сколько» и снять), пока есть место — добавить; без времени задачи — пояснение. */
@Composable
internal fun ReminderFields(reminders: () -> List<Int>, onChange: (List<Int>) -> Unit, timeKnown: Boolean) {
    Label("Напоминания")
    if (!timeKnown) {
        Text("Укажите время задачи — напоминания считаются от него.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val shown = reminders()
    shown.forEachIndexed { i, minutes ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("🔔 Напомнить")
            val presets = (REMINDER_PRESETS + minutes).distinct().sorted()
            Choice(
                current = Reminders.describeAdvance(minutes),
                options = presets.map { m -> Reminders.describeAdvance(m) to { onChange(reminders().mapIndexed { j, v -> if (j == i) m else v }.distinct()) } },
            )
            TextButton(onClick = { onChange(reminders().filterIndexed { j, _ -> j != i }) }) { Text("✕") }
        }
    }
    if (shown.size < Reminders.MAX_REMINDERS) {
        TextButton(onClick = { onChange(reminders() + Reminders.suggestNext(reminders())) }) { Text("+ Добавить напоминание") }
    }
}

/** «Повтор», «Приоритет» и «Список» — где задача живёт; новый список создаётся тут же и выбирается сам. */
@Composable
internal fun OrganizeFields(
    day: Long,
    repeat: RepeatRule?,
    onRepeat: (RepeatRule?) -> Unit,
    priority: Priority,
    onPriority: (Priority) -> Unit,
    lists: List<ListEntity>,
    listId: String?,
    onListId: (String?) -> Unit,
    onCreateList: (String) -> Unit,
    target: EditTarget,
) {
    Label("Повтор")
    val choices = repeatChoices(day, repeat)
    Choice(
        current = choices.firstOrNull { it.second == repeat }?.first ?: "Не повторять",
        options = choices.map { it.first to { onRepeat(it.second) } },
    )

    Label("Приоритет")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Priority.LOW to "Низкий", Priority.NORMAL to "Обычный", Priority.HIGH to "Важный").forEach { (p, label) ->
            FilterChip(selected = priority == p, onClick = { onPriority(p) }, label = { Text(label) })
        }
    }

    Label("Список")
    var newList by remember(target) { mutableStateOf("") }
    // Только что созданный список выбирается сам, как только появится в данных.
    var pending by remember(target) { mutableStateOf<String?>(null) }
    pending?.let { name -> createdList(lists, name)?.let { onListId(it.id); pending = null } }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Choice(
            current = lists.firstOrNull { it.id == listId }?.name ?: "Без списка",
            options = listOf("Без списка" to { onListId(null) }) + lists.map { l -> l.name to { onListId(l.id) } },
        )
        OutlinedTextField(newList, { newList = it }, placeholder = { Text("Новый список") }, textStyle = fieldTextStyle, singleLine = true, modifier = Modifier.width(180.dp))
        TextButton(onClick = {
            val name = newList.trim()
            if (name.isNotEmpty()) {
                onCreateList(name)
                pending = name
                newList = ""
            }
        }) { Text("Создать") }
    }
}

/**
 * «Описание»: в заголовке — «кому» (вставить «[[Имя]]» под курсором), под полем — предпросмотр; правый щелчок по строке
 * чекбокса — кому она поручена. Людей много — меню было бы длинным: «Поручить…» открывает выбор с поиском ([onPickLine]).
 */
@Composable
internal fun BodyField(
    /** Текст описания: читают заново в момент события — нажатия клавиш приходят пачкой до перерисовки. */
    body: () -> TextFieldValue,
    onBody: (TextFieldValue) -> Unit,
    who: List<PersonEntity>,
    onAssignAtCursor: (String) -> Unit,
    onAssignLine: (Int, String?) -> Unit,
    onPickLine: (Int) -> Unit,
    onOpenPerson: (String) -> Unit,
) {
    val shown = body()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Label("Описание (markdown: «- [ ] пункт», **жирный**, ссылки)")
        Spacer(Modifier.weight(1f))
        if (who.isNotEmpty()) {
            // Строка под курсором: не чекбокс — станет им; в текст пишется «[[Имя]]».
            PeopleChoice("👤 кому", who, onPick = { onAssignAtCursor(it.name) })
        }
    }
    OutlinedTextField(
        value = shown,
        onValueChange = { new ->
            val cont = Markdown.continueList(body().text, new.text, new.selection.start)
            onBody(if (cont != null) TextFieldValue(cont.first, TextRange(cont.second)) else new)
        },
        minLines = 6,
        modifier = Modifier.fillMaxWidth(),
    )
    if (shown.text.isNotBlank()) {
        Box(Modifier.padding(start = 4.dp)) {
            MarkdownText(
                shown.text,
                // Правый щелчок по строке чекбокса — кому она поручена. Людей много — меню было бы длинным: «Поручить…»
                // открывает выбор с поиском.
                assignMenu = if (who.isEmpty()) null else ({ line ->
                    if (who.size > Assignments.MANY_PEOPLE) {
                        listOf("Снять" to { onAssignLine(line, null) }, "Поручить…" to { onPickLine(line) })
                    } else {
                        listOf("Снять" to { onAssignLine(line, null) }) + who.map { p -> p.name to { onAssignLine(line, p.name) } }
                    }
                }),
                people = who,
                onOpenPerson = onOpenPerson,
            )
        }
    }
}

/** «Вложения»: файлы записи (открыть, убрать) и кнопка приложить ещё; у новой задачи — только после сохранения. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AttachmentsFields(
    entry: EntryEntity?,
    data: PinData,
    pickFile: () -> File?,
    onAttach: (String, String, ByteArray) -> Unit,
    onRemoveAttachment: (String, String) -> Unit,
    onError: (String) -> Unit,
) {
    Label("Вложения")
    if (entry == null) {
        Text("Файлы можно приложить после сохранения задачи.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Attachments.parse(entry.attachments).forEach { a ->
                InputChip(
                    selected = false,
                    onClick = { openAttachment(data, a) },
                    label = { Text("📎 " + a.name) },
                )
                TextButton(onClick = { onRemoveAttachment(entry.id, a.id) }) { Text("убрать") }
            }
        }
        OutlinedButton(onClick = {
            val file = pickFile() ?: return@OutlinedButton
            val used = data.blobs.values.sumOf { it.size.toLong() }
            if (file.length() > Attachments.MAX_BYTES) {
                onError("Файл больше 10 МБ")
            } else if (used + file.length() > Attachments.MAX_TOTAL_BYTES) {
                onError("Вложения уже занимают ${Attachments.megabytes(used)} МБ, а всего в Pin.zip помещается 50 МБ")
            } else {
                onAttach(entry.id, file.name, file.readBytes())
            }
        }) { Text("📎 Приложить файл") }
        Text(
            "До 10 МБ. Файлы едут на телефон в Pin.zip.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Нижний ряд окна: печать, удаление (в два шага), «Выполнено» / «Вернуть в работу», отмена и сохранение. */
@Composable
internal fun EditorFooter(
    target: EditTarget,
    entry: EntryEntity?,
    today: Long,
    editable: Boolean,
    onPrint: () -> Unit,
    onMark: (Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onClose: () -> Unit,
    onSave: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        // «Удалить» — в два шага, как у важных дат: первым нажатием спрашиваем.
        var confirmDelete by remember(target) { mutableStateOf(false) }
        // Пока спрашивают об удалении, «Печать…» и «Выполнено» уступают место вопросу — иначе ряд не помещается по ширине.
        if (!confirmDelete) {
            TextButton(onClick = onPrint) { Text("Печать…") }
        }
        if (entry != null) {
            if (confirmDelete) {
                Text("Удалить?", modifier = Modifier.align(Alignment.CenterVertically))
                TextButton(onClick = { onDelete(entry.id) }) { Text("Да, удалить", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = { confirmDelete = false }) { Text("Нет") }
            } else {
                TextButton(onClick = { confirmDelete = true }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
                val done = entry.entryStatus == TaskStatus.DONE || (entry.schedule != null && entry.completedDay == today)
                TextButton(onClick = { onMark(!done) }) { Text(if (done) "Вернуть в работу" else "Выполнено") }
            }
        }
        Spacer(Modifier.weight(1f))
        OutlinedButton(onClick = onClose) { Text("Отмена") }
        Button(onClick = onSave, enabled = editable) { Text("Сохранить") }
    }
}
