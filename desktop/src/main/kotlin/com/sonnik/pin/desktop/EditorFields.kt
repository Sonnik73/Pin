package com.sonnik.pin.desktop

import androidx.compose.ui.text.style.TextOverflow
import com.sonnik.pin.ui.insertWikiLink
import com.sonnik.pin.ui.markdownChange
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.LocalDensity
import com.sonnik.pin.ui.PinButton
import com.sonnik.pin.ui.PinFilterChip
import com.sonnik.pin.ui.PinInputChip
import com.sonnik.pin.ui.PinOutlinedButton
import com.sonnik.pin.ui.PinTextButton
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sonnik.pin.ui.noteLinkChange
import com.sonnik.pin.ui.NoteMarkup
import com.sonnik.pin.ui.LocalDocuments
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
import com.sonnik.pin.engine.TaskComment
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.tr
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Части окна правки ([EditorContent]) — по одной на графу формы. Набранное и его проверки держит само окно, сюда
 * передаются значения и действия; у части есть только своя мелкая память (новый список и его ожидание, вопрос об удалении).
 * Значение, из которого обработчик считает новое (список напоминаний, текст описания), часть получает как чтение
 * состояния и читает заново в момент события — как раньше читал само окно.
 */

/** Начальный размер редакторов плана и задачи. На этой ширине короткие поля задачи идут в две колонки. */
internal const val EDITOR_WIDTH = 760
internal const val EDITOR_HEIGHT = 780

/** Отступ между колонками коротких полей окна задачи. */
internal val EDITOR_COLUMN_GAP = 28.dp

/** Широкая часть формы, с которой короткие поля идут в две колонки: каждой достаётся не меньше 330 dp. */
internal fun editorTwoColumns(contentWidth: Dp): Boolean = contentWidth >= 330.dp * 2 + EDITOR_COLUMN_GAP

/**
 * Остановки Tab на границах колонок окна задачи. Следующий элемент Compose ищет по раскладке, и порядок «сначала вся левая
 * колонка, затем правая» держался бы на удачном соседстве полей; поэтому переходы между колонками заданы явно. Внутри колонки
 * порядок остаётся прежним — сверху вниз, слева направо; из «Повтор» фокус уходит дальше сам, через ответственного.
 */
internal class EditorTabs {
    val title = FocusRequester()
    val date = FocusRequester()

    /** «Через неделю» — последний из быстрых выборов дня. */
    val week = FocusRequester()

    /** «✕» строк напоминаний. */
    val remove = Array(Reminders.MAX_REMINDERS) { FocusRequester() }

    /** «+ Добавить напоминание». */
    val add = FocusRequester()

    /** «Низкий» — первая остановка правой колонки. */
    val low = FocusRequester()

    /** Последняя остановка левой колонки — зависит от того, какие напоминания показаны и доступны ли они. */
    var lastLeft: FocusRequester = week
}

/**
 * «Когда»: дата и время текстом; под датой — какой это день или пример, под ними три быстрых выбора дня. Поле краснеет, когда
 * из него ушли с неверной записью или после неудачного «Сохранить» ([showError]) — а не с первого знака правки: пока печатают
 * «4.1», это ещё не ошибка. [inColumn] — блок в колонке: дата занимает остальную ширину, время — ровно столько, сколько нужно
 * его подписи; во всю ширину — как раньше. [tabs] — остановки Tab: в дату приходят из названия, из последнего быстрого выбора
 * дня — в правую колонку, когда напоминаний в левой больше нет.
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
    inColumn: Boolean,
    tabs: EditorTabs,
) {
    Label(tr("Когда"))
    val dateFocus = remember { MutableInteractionSource() }
    val timeFocus = remember { MutableInteractionSource() }
    val dateActive by dateFocus.collectIsFocusedAsState()
    val timeActive by timeFocus.collectIsFocusedAsState()
    val fields: @Composable RowScope.() -> Unit = {
        OutlinedTextField(
            dateText, onDateText,
            label = { Text(tr("Дата")) },
            textStyle = fieldTextStyle,
            singleLine = true,
            isError = day == null && (showError || !dateActive),
            supportingText = { Text(day?.let { RuText.relativeDayWithDate(it, today) } ?: tr("например, 4.11.2026")) },
            interactionSource = dateFocus,
            modifier = (if (inColumn) Modifier.weight(1f) else Modifier.width(200.dp)).focusRequester(tabs.date),
        )
        OutlinedTextField(
            timeText, onTimeText,
            label = { Text(tr("Время")) },
            textStyle = fieldTextStyle,
            singleLine = true,
            isError = timeText.isNotBlank() && time == null && (showError || !timeActive),
            supportingText = { Text(if (timeText.isNotBlank() && time == null) tr("например, 18:30") else tr("можно пусто")) },
            interactionSource = timeFocus,
            modifier = Modifier.width(if (inColumn) 120.dp else 150.dp),
        )
    }
    // В двух колонках дата получает остаток после времени. FlowRow учитывает минимальную
    // ширину поля даты до распределения веса и сдвигает напоминания за пределы колонки.
    if (inColumn) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top, content = fields)
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { fields() }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(tr("Сегодня") to today, tr("Завтра") to today + 1, tr("Через неделю") to today + 7).forEachIndexed { i, (label, d) ->
            PinFilterChip(
                selected = day == d,
                onClick = { onPickDay(d) },
                label = { Text(label) },
                // Последний быстрый выбор дня замыкает левую колонку, когда напоминаний в ней нет.
                modifier = if (i == 2) Modifier.focusRequester(tabs.week).focusProperties { next = if (tabs.lastLeft === tabs.week) tabs.low else FocusRequester.Default } else Modifier,
            )
        }
    }
}

/**
 * Время задачи не обязательно. До первого выбора выводим время отсчёта из настроек.
 * [tabs] — остановки Tab: последняя строка напоминаний или «+ Добавить напоминание» передаёт фокус правой колонке.
 */
@Composable
internal fun ReminderFields(reminders: () -> List<Int>, onChange: (List<Int>) -> Unit, timeKnown: Boolean, tabs: EditorTabs) {
    Label(tr("Напоминания"))
    if (!timeKnown) {
        Text(tr("Отсчёт от {0}. Время можно изменить в настройках.", RuText.time(DesktopReminders.untimedMinutes)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val shown = reminders()
    shown.forEachIndexed { i, minutes ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("🔔 Напомнить"))
            val presets = (REMINDER_PRESETS + minutes).distinct().sorted()
            Choice(
                current = Reminders.describeAdvance(minutes),
                options = presets.map { m -> Reminders.describeAdvance(m) to { onChange(reminders().mapIndexed { j, v -> if (j == i) m else v }.distinct()) } },
            )
            PinTextButton(
                onClick = { onChange(reminders().filterIndexed { j, _ -> j != i }) },
                // Последняя строка напоминаний замыкает левую колонку.
                modifier = Modifier.focusRequester(tabs.remove[i]).focusProperties { next = if (tabs.lastLeft === tabs.remove[i]) tabs.low else FocusRequester.Default },
            ) { Text("✕") }
        }
    }
    if (shown.size < Reminders.MAX_REMINDERS) {
        PinTextButton(
            onClick = { onChange(reminders() + Reminders.nextOption(reminders(), timeKnown)) },
            // Добавить напоминание — последняя остановка левой колонки: дальше по Tab — правая.
            modifier = Modifier.focusRequester(tabs.add).focusProperties { next = tabs.low },
        ) { Text(tr("+ Добавить напоминание")) }
    }
}

/** «Приоритет»: «Низкий» — первая остановка правой колонки, возврат по Tab из него ведёт в конец левой ([EditorTabs.lastLeft]). */
@Composable
internal fun PriorityFields(priority: Priority, onPriority: (Priority) -> Unit, tabs: EditorTabs) {
    Label(tr("Приоритет"))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Priority.LOW to tr("Низкий"), Priority.NORMAL to tr("Обычный"), Priority.HIGH to tr("Важный")).forEachIndexed { i, (p, label) ->
            PinFilterChip(
                selected = priority == p,
                onClick = { onPriority(p) },
                label = { Text(label) },
                modifier = if (i == 0) Modifier.focusRequester(tabs.low).focusProperties { previous = tabs.lastLeft } else Modifier,
            )
        }
    }
}

/**
 * «Список»: выбор списка, поле нового списка и «Создать». В колонке ([inColumn]) они в одну строку не помещаются: выбор списка
 * идёт строкой, новый список — строкой ниже; во всю ширину — как раньше, одной строкой. Новый список создаётся тут же,
 * а выбирается сам окном, как только появится в данных (до тех пор окно не сохраняет задачу). [onCreateList] получает имя;
 * [target] — что правят (память поля).
 */
@Composable
internal fun ListFields(
    lists: List<ListEntity>,
    listId: String?,
    onListId: (String?) -> Unit,
    onCreateList: (String) -> Unit,
    target: EditTarget,
    inColumn: Boolean,
) {
    Label(tr("Список"))
    var newList by remember(target) { mutableStateOf("") }
    val listChoice: @Composable () -> Unit = {
        Choice(
            current = lists.firstOrNull { it.id == listId }?.name ?: tr("Без списка"),
            options = listOf(tr("Без списка") to { onListId(null) }) + lists.map { l -> l.name to { onListId(l.id) } },
        )
    }
    val newListField: @Composable RowScope.() -> Unit = {
        OutlinedTextField(newList, { newList = it }, placeholder = { Text(tr("Новый список")) }, textStyle = fieldTextStyle, singleLine = true, modifier = if (inColumn) Modifier.weight(1f) else Modifier.width(180.dp))
        PinTextButton(onClick = {
            val name = newList.trim()
            if (name.isNotEmpty()) {
                onCreateList(name)
                newList = ""
            }
        }) { Text(tr("Создать")) }
    }
    if (inColumn) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            listChoice()
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { newListField() }
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            listChoice()
            newListField()
        }
    }
}

@Composable
internal fun RepeatFields(day: Long, repeat: RepeatRule?, onRepeat: (RepeatRule?) -> Unit) {
    Label(tr("Повтор"))
    val choices = repeatChoices(day, repeat)
    Choice(
        current = choices.firstOrNull { it.second == repeat }?.first ?: tr("Не повторять"),
        options = choices.map { it.first to { onRepeat(it.second) } },
    )
}

/**
 * «Описание»: в заголовке — кнопки списков и «кому» (вставить «[[Имя]]» под курсором), под полем — предпросмотр; правый щелчок по строке
 * чекбокса — кому она поручена. Людей много — меню было бы длинным: «Поручить…» открывает выбор с поиском ([onPickLine]).
 */
@OptIn(ExperimentalLayoutApi::class)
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
    /** Сегодняшний день — для времени отметки подпункта в предпросмотре («сегодня», «вчера»). */
    today: Long = LocalDate.now(systemZone()).toEpochDay(),
    /** «💬» у пункта предпросмотра — комментарий к нему: номер строки исходного текста; null — знака нет (у новой задачи). */
    onComment: ((Int) -> Unit)? = null,
) {
    val docs = LocalDocuments.current?.documents
    val shown = body()
    com.sonnik.pin.ui.WikiSuggestions(shown, onBody)
    val focus = remember { FocusRequester() }
    fun insertItem(checkbox: Boolean) {
        val current = body()
        val (text, cursor) = Markdown.insertListItem(current.text, current.selection.min, checkbox)
        onBody(TextFieldValue(text, TextRange(cursor)))
        focus.requestFocus()
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(tr("Описание"))
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            PinOutlinedButton(onClick = { onBody(body().insertWikiLink()); focus.requestFocus() }) { Text(tr("Ссылка Pin")) }
            PinOutlinedButton(onClick = { insertItem(checkbox = true) }) { Text(tr("☐ пункт")) }
            PinOutlinedButton(onClick = { insertItem(checkbox = false) }) { Text(tr("• список")) }
            if (who.isNotEmpty()) {
                PeopleChoice(tr("👤 кому"), who, onPick = { onAssignAtCursor(Assignments.mention(it)) })
            }
        }
    }
    OutlinedTextField(
        value = shown,
        visualTransformation = NoteMarkup(MaterialTheme.colorScheme.primary, docs),
        onValueChange = { new ->
            val current = body()
            onBody(current.markdownChange(current.noteLinkChange(new, docs)))
        },
        minLines = 6,
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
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
                        val labels = Assignments.pickerLabels(who)
                        listOf(tr("Снять") to { onAssignLine(line, null) }) + who.map { p -> (labels[p.id] ?: p.name) to { onAssignLine(line, Assignments.mention(p)) } }
                    }
                }),
                people = who,
                onOpenPerson = onOpenPerson,
                today = today,
                onComment = onComment,
            )
        }
    }
}

/**
 * «Комментарии»: записи по ходу дела — у периодической задачи это комментарии текущего повтора (прошедшие — в «Истории
 * повторов»). Комментарий сохраняется сразу, а не с полями окна (как вложение), поэтому у новой задачи — только подсказка.
 * [onAdd] — комментарий к задаче целиком, [onRemove] — убрать комментарий; «💬» у пункта предпросмотра описания — комментарий
 * к пункту ([BodyField.onComment]).
 */
@Composable
internal fun CommentsFields(entry: EntryEntity?, today: Long, onAdd: () -> Unit, onRemove: (TaskComment) -> Unit) {
    Label(tr("Комментарии"))
    if (entry == null) {
        Text(tr("Комментарий можно добавить после сохранения задачи."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        CommentsBlock(entry, today, onAdd = onAdd, onRemove = onRemove, header = false)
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
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PinInputChip(
                                modifier = Modifier.weight(1f, fill = false),
                                selected = false,
                                onClick = { openAttachment(scope, data, a, onError = onError) },
                                label = { Text("📎 " + a.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                            if (gone != a.id) PinTextButton(onClick = { gone = a.id }) { Text(tr("убрать")) }
                        }
                        if (gone == a.id) {
                            Text(a.name)
                            Text(tr("Убрать файл из задачи?"))
                            FlowRow {
                                PinTextButton(onClick = { gone = null; onRemoveAttachment(entry.id, a.id) }) { Text(tr("Да, убрать"), color = MaterialTheme.colorScheme.error) }
                                PinTextButton(onClick = { gone = null }) { Text(tr("Нет")) }
                            }
                        }
                    }
                }
            }
        }
        PinOutlinedButton(onClick = {
            val file = pickFile() ?: return@PinOutlinedButton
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
    val secondary: @Composable RowScope.() -> Unit = {
        if (com.sonnik.pin.engine.Feature.PRINT.on()) PinTextButton(onClick = onPrint) { Text(tr("Печать…")) }
        if (entry != null) {
            if (askOverwrite) {
                PinTextButton(onClick = onOverwrite) { Text(tr("Да, записать")) }
                PinTextButton(onClick = onKeepTheirs) { Text(tr("Нет")) }
            } else {
                TwoStepButton(askDelete, tr("Удалить"), tr("Удалить задачу?"))
                // Пока спрашивают об удалении, «Выполнено» уступает место вопросу (с ним ряд не помещается по ширине), а «Печать…»
                // остаётся: вопрос начинается там, где стояла «Удалить», и «Да, удалить» встаёт правее её — второй щелчок двойного
                // попадает в текст вопроса, а не в подтверждение.
                if (!askDelete.open) {
                    val done = entry.entryStatus == TaskStatus.DONE || (entry.schedule != null && entry.completedDay == today)
                    PinTextButton(onClick = { onMark(!done) }, enabled = markEnabled) { Text(if (done) tr("Вернуть в работу") else tr("Выполнено")) }
                }
            }
        }
    }
    val primary: @Composable RowScope.() -> Unit = {
        PinOutlinedButton(onClick = onClose) { Text(tr("Отмена")) }
        PinButton(onClick = onSave, enabled = canSave) { Text(tr("Сохранить")) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        val spacing = Arrangement.spacedBy(8.dp)
        if (maxWidth < 580.dp * LocalDensity.current.fontScale && (entry != null || com.sonnik.pin.engine.Feature.PRINT.on())) {
            Column {
                Row(Modifier.horizontalScroll(rememberScrollState()), spacing, Alignment.CenterVertically, content = secondary)
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically, content = primary)
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), spacing, Alignment.CenterVertically) {
                secondary()
                Spacer(Modifier.weight(1f))
                primary()
            }
        }
    }
}
