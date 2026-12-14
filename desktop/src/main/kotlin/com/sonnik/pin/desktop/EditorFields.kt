package com.sonnik.pin.desktop

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.runtime.rememberCoroutineScope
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
import com.sonnik.pin.engine.tr
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Части окна правки ([EditorContent]) — по одной на графу формы. Набранное и его проверки держит само окно, сюда
 * передаются значения и действия; у части есть только своя мелкая память (новый список и его ожидание, вопрос об удалении).
 * Значение, из которого обработчик считает новое (список напоминаний, текст описания), часть получает как чтение
 * состояния и читает заново в момент события — как раньше читал само окно.
 */

/**
 * «Когда»: дата и время текстом; под датой — какой это день или пример, под ними три быстрых выбора дня. Поле краснеет, когда
 * из него ушли с неверной записью или после неудачного «Сохранить» ([showError]) — а не с первого знака правки: пока печатают
 * «4.1», это ещё не ошибка.
 */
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
    /** Быстрый выбор дня меняет только дату и снимает строку ошибки окна. */
    onPickDay: (Long) -> Unit,
    showError: Boolean = true,
) {
    Label(tr("Когда"))
    val dateFocus = remember { MutableInteractionSource() }
    val timeFocus = remember { MutableInteractionSource() }
    val dateActive by dateFocus.collectIsFocusedAsState()
    val timeActive by timeFocus.collectIsFocusedAsState()
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        OutlinedTextField(
            dateText, onDateText,
            label = { Text(tr("Дата")) },
            textStyle = fieldTextStyle,
            singleLine = true,
            isError = day == null && (showError || !dateActive),
            supportingText = { Text(day?.let { RuText.relativeDayWithDate(it, today) } ?: tr("например, 4.11.2026")) },
            interactionSource = dateFocus,
            modifier = Modifier.width(200.dp),
        )
        OutlinedTextField(
            timeText, onTimeText,
            label = { Text(tr("Время")) },
            textStyle = fieldTextStyle,
            singleLine = true,
            isError = timeText.isNotBlank() && time == null && (showError || !timeActive),
            supportingText = { Text(if (timeText.isNotBlank() && time == null) tr("например, 18:30") else tr("можно пусто")) },
            interactionSource = timeFocus,
            modifier = Modifier.width(150.dp),
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(tr("Сегодня") to today, tr("Завтра") to today + 1, tr("Через неделю") to today + 7).forEach { (label, d) ->
            FilterChip(selected = day == d, onClick = { onPickDay(d) }, label = { Text(label) })
        }
    }
}

/**
 * «Напоминания»: по строке на каждое («за сколько» и снять), пока есть место — добавить; без времени задачи ([timeKnown] = false)
 * — пояснение, и менять нечего: напоминания считаются от времени задачи и без него никогда не срабатывают, а сохранялись.
 */
@Composable
internal fun ReminderFields(reminders: () -> List<Int>, onChange: (List<Int>) -> Unit, timeKnown: Boolean) {
    Label(tr("Напоминания"))
    if (!timeKnown) {
        Text(tr("Укажите время задачи — напоминания считаются от него."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val shown = reminders()
    shown.forEachIndexed { i, minutes ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("🔔 Напомнить"))
            val presets = (REMINDER_PRESETS + minutes).distinct().sorted()
            Choice(
                current = Reminders.describeAdvance(minutes),
                enabled = timeKnown,
                options = presets.map { m -> Reminders.describeAdvance(m) to { onChange(reminders().mapIndexed { j, v -> if (j == i) m else v }.distinct()) } },
            )
            TextButton(onClick = { onChange(reminders().filterIndexed { j, _ -> j != i }) }) { Text("✕") }
        }
    }
    if (shown.size < Reminders.MAX_REMINDERS) {
        TextButton(onClick = { onChange(reminders() + Reminders.suggestNext(reminders())) }, enabled = timeKnown) { Text(tr("+ Добавить напоминание")) }
    }
}

/**
 * «Повтор», «Приоритет» и «Список» — где задача живёт; новый список создаётся тут же, а выбирается сам окном, как только
 * появится в данных (до тех пор окно не сохраняет задачу). [onCreateList] получает имя; [target] — что правят (память поля).
 */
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
    Label(tr("Повтор"))
    val choices = repeatChoices(day, repeat)
    Choice(
        current = choices.firstOrNull { it.second == repeat }?.first ?: tr("Не повторять"),
        options = choices.map { it.first to { onRepeat(it.second) } },
    )

    Label(tr("Приоритет"))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Priority.LOW to tr("Низкий"), Priority.NORMAL to tr("Обычный"), Priority.HIGH to tr("Важный")).forEach { (p, label) ->
            FilterChip(selected = priority == p, onClick = { onPriority(p) }, label = { Text(label) })
        }
    }

    Label(tr("Список"))
    var newList by remember(target) { mutableStateOf("") }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Choice(
            current = lists.firstOrNull { it.id == listId }?.name ?: tr("Без списка"),
            options = listOf(tr("Без списка") to { onListId(null) }) + lists.map { l -> l.name to { onListId(l.id) } },
        )
        OutlinedTextField(newList, { newList = it }, placeholder = { Text(tr("Новый список")) }, textStyle = fieldTextStyle, singleLine = true, modifier = Modifier.width(180.dp))
        TextButton(onClick = {
            val name = newList.trim()
            if (name.isNotEmpty()) {
                onCreateList(name)
                newList = ""
            }
        }) { Text(tr("Создать")) }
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
        Label(tr("Описание (markdown: «- [ ] пункт», **жирный**, ссылки)"))
        Spacer(Modifier.weight(1f))
        if (who.isNotEmpty()) {
            // Строка под курсором: не чекбокс — станет им; в текст пишется «[[Имя]]».
            PeopleChoice(tr("👤 кому"), who, onPick = { onAssignAtCursor(it.name) })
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
                        listOf(tr("Снять") to { onAssignLine(line, null) }, tr("Поручить…") to { onPickLine(line) })
                    } else {
                        listOf(tr("Снять") to { onAssignLine(line, null) }) + who.map { p -> p.name to { onAssignLine(line, p.name) } }
                    }
                }),
                people = who,
                onOpenPerson = onOpenPerson,
            )
        }
    }
}

/**
 * «Вложения»: файлы записи (открыть, убрать) и кнопка приложить ещё; у новой задачи — только после сохранения. Выбранный
 * файл читается в фоне ([rememberCoroutineScope]): до 10 МБ читались в главном потоке, и окно замирало. «Убрать» — в два шага:
 * файла после этого в Pin.zip нет, вернуть нечем.
 */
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
    Label(tr("Вложения"))
    if (entry == null) {
        Text(tr("Файлы можно приложить после сохранения задачи."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        val scope = rememberCoroutineScope()
        // «Убрать» — в два шага: какого файла спросили (id вложения).
        var gone by remember(entry.id) { mutableStateOf<String?>(null) }
        val files = Attachments.parse(entry.attachments)
        if (files.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                files.forEach { a ->
                    // Чип и его «убрать» — одной строкой: не расходятся по разным рядам потока.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        InputChip(
                            selected = false,
                            onClick = { openAttachment(scope, data, a, onError = onError) },
                            label = { Text("📎 " + a.name) },
                        )
                        if (gone == a.id) {
                            Text(tr("Убрать файл из задачи?"))
                            TextButton(onClick = { gone = null; onRemoveAttachment(entry.id, a.id) }) { Text(tr("Да, убрать"), color = MaterialTheme.colorScheme.error) }
                            TextButton(onClick = { gone = null }) { Text(tr("Нет")) }
                        } else {
                            TextButton(onClick = { gone = a.id }) { Text(tr("убрать")) }
                        }
                    }
                }
            }
        }
        OutlinedButton(onClick = {
            val file = pickFile() ?: return@OutlinedButton
            // Файл читается в фоне, пределы проверяются по прочитанному ([readAttachment]).
            val used = data.blobs.values.sumOf { it.size.toLong() }
            scope.launch {
                val (bytes, problem) = withContext(Dispatchers.IO) { readAttachment(file, used) }
                if (bytes != null) onAttach(entry.id, file.name, bytes) else onError(problem ?: tr("Не удалось прочитать файл"))
            }
        }) { Text(tr("📎 Приложить файл")) }
        Text(
            tr("До 10 МБ. Файлы едут на телефон в Pin.zip."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Прочитать файл, чтобы приложить: [used] — сколько уже занимают вложения; [limit] и [total] — пределы файла и всех вложений
 * (как у правила [com.sonnik.pin.data.RecordEdits.addAttachment]; в тестах их подменяют, чтобы не писать десятимегабайтный файл).
 * Слишком большой, сверх общего предела или не читается — текст ошибки (байтов нет). Читает диск — не в главном потоке интерфейса.
 */
internal fun readAttachment(
    file: File,
    used: Long,
    limit: Int = Attachments.MAX_BYTES,
    total: Long = Attachments.MAX_TOTAL_BYTES,
): Pair<ByteArray?, String?> {
    val bytes = try {
        file.readBytes()
    } catch (e: java.io.IOException) {
        return null to tr("Не удалось прочитать файл «{0}»: {1}", file.name, e.message ?: tr("нет доступа к файлу"))
    }
    return when {
        bytes.size > limit -> null to tr("Файл больше 10 МБ")
        used + bytes.size > total ->
            null to tr("Вложения уже занимают {0} МБ, а всего в Pin.zip помещается 50 МБ", Attachments.megabytes(used))
        else -> bytes to null
    }
}

/**
 * Нижний ряд окна: печать, удаление (в два шага), «Выполнено» / «Вернуть в работу», отмена и сохранение. [canSave] — можно ли
 * сохранить: задача такого типа правится, не удалена на другом устройстве, и в окне что-то изменилось. [markEnabled] — можно ли
 * отметить: у дня рождения, праздника и плана в этом окне «Выполнено» гаснет вместе с «Сохранить». [askOverwrite] — спрашивают,
 * записать ли набранное поверх изменившейся на другом устройстве записи («Да, записать» / «Нет»).
 */
@Composable
internal fun EditorFooter(
    target: EditTarget,
    entry: EntryEntity?,
    today: Long,
    canSave: Boolean,
    markEnabled: Boolean,
    onPrint: () -> Unit,
    onMark: (Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onClose: () -> Unit,
    onSave: () -> Unit,
    askOverwrite: Boolean = false,
    onOverwrite: () -> Unit = {},
    onKeepTheirs: () -> Unit = {},
) {
    // «Удалить» — в два шага, как у важных дат: первым нажатием спрашиваем.
    val askDelete = rememberAsk(target) { entry?.let { onDelete(it.id) } }
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onPrint) { Text(tr("Печать…")) }
        if (entry != null) {
            if (askOverwrite) {
                TextButton(onClick = onOverwrite) { Text(tr("Да, записать")) }
                TextButton(onClick = onKeepTheirs) { Text(tr("Нет")) }
            } else {
                TwoStepButton(askDelete, tr("Удалить"), tr("Удалить задачу?"))
                // Пока спрашивают об удалении, «Выполнено» уступает место вопросу (с ним ряд не помещается по ширине), а «Печать…»
                // остаётся: вопрос начинается там, где стояла «Удалить», и «Да, удалить» встаёт правее её — второй щелчок двойного
                // попадает в текст вопроса, а не в подтверждение.
                if (!askDelete.open) {
                    val done = entry.entryStatus == TaskStatus.DONE || (entry.schedule != null && entry.completedDay == today)
                    TextButton(onClick = { onMark(!done) }, enabled = markEnabled) { Text(if (done) tr("Вернуть в работу") else tr("Выполнено")) }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        OutlinedButton(onClick = onClose) { Text(tr("Отмена")) }
        Button(onClick = onSave, enabled = canSave) { Text(tr("Сохранить")) }
    }
}
