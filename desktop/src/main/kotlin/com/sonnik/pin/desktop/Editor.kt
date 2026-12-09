package com.sonnik.pin.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.ListEntity
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.Attachments
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Feature
import com.sonnik.pin.engine.History
import com.sonnik.pin.engine.Lists
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.Reminders
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskListRef
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.ui.HistoryBlock
import java.awt.FileDialog
import java.io.File
import java.time.LocalDate

/** «4.11.2026» ↔ день. */
internal object DateText {
    fun format(day: Long): String = LocalDate.ofEpochDay(day).let { "${it.dayOfMonth}.%02d.${it.year}".format(it.monthValue) }

    fun parse(text: String, today: Long): Long? {
        val m = Regex("""^\s*(\d{1,2})[./-](\d{1,2})(?:[./-](\d{2,4}))?\s*$""").matchEntire(text) ?: return null
        val (d, mo, y) = m.destructured
        val year = when {
            y.isEmpty() -> LocalDate.ofEpochDay(today).year
            y.length == 2 -> 2000 + y.toInt()
            else -> y.toInt()
        }
        return runCatching { LocalDate.of(year, mo.toInt(), d.toInt()).toEpochDay() }.getOrNull()
    }

    fun parseTime(text: String): Int? {
        val m = Regex("""^\s*(\d{1,2})(?:[:.](\d{2}))?\s*$""").matchEntire(text) ?: return null
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].ifEmpty { "0" }.toInt()
        return if (h in 0..23 && min in 0..59) h * 60 + min else null
    }
}

/** «Напомнить за…» в окне правки, минут: от «в срок» до недели. */
internal val REMINDER_PRESETS = listOf(0, 5, 15, 30, 60, 2 * 60, 3 * 60, 6 * 60, 12 * 60, 24 * 60, 2 * 24 * 60, 3 * 24 * 60, 7 * 24 * 60)

/** Варианты повтора для окна правки — от выбранного дня. */
internal fun repeatChoices(day: Long, current: RepeatRule?): List<Pair<String, RepeatRule?>> {
    val d = LocalDate.ofEpochDay(day)
    val codes = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")
    val base = listOfNotNull(
        "Не повторять" to null,
        RepeatRule.parse("daily")?.let { "Каждый день" to it },
        RepeatRule.parse("weekly mon,tue,wed,thu,fri")?.let { "По будням" to it },
        RepeatRule.parse("weekly " + codes[d.dayOfWeek.value - 1])?.let { RepeatRule.describe(it).replaceFirstChar { c -> c.uppercase() } to it },
        RepeatRule.parse("monthly ${d.dayOfMonth}")?.let { RepeatRule.describe(it).replaceFirstChar { c -> c.uppercase() } to it },
        RepeatRule.parse("yearly %02d-%02d".format(d.monthValue, d.dayOfMonth))?.let { RepeatRule.describe(it).replaceFirstChar { c -> c.uppercase() } to it },
    )
    return if (current != null && base.none { it.second == current }) base + (RepeatRule.describe(current).replaceFirstChar { it.uppercase() } to current) else base
}

/**
 * Только что созданный список — по имени из поля: то же правило, что у быстрого добавления ([Lists.match]), — точное имя без учёта
 * регистра, иначе единственный список, начинающийся так же. Раньше ждали точного имени: «Дом» при «Домашние дела» правило отдавало
 * готовый список, окно его не узнавало, и поле очищалось, ничего не выбрав.
 */
internal fun createdList(lists: List<ListEntity>, name: String): ListEntity? =
    Lists.match(lists.filter { !it.deleted }.map { TaskListRef(it.id, it.name) }, name)?.let { ref -> lists.firstOrNull { it.id == ref.id } }

@Composable
internal fun EditorWindow(
    data: PinData,
    target: EditTarget,
    today: Long,
    onClose: () -> Unit,
    onSave: (Draft) -> Unit,
    onDelete: (String) -> Unit,
    onAttach: (String, String, ByteArray) -> Unit,
    onRemoveAttachment: (String, String) -> Unit,
    onCreateList: (String) -> Unit,
    onPrint: (Draft, String?, List<Attachment>) -> Unit,
    /** Щелчок по метке человека в описании — открыть его карточку. */
    onOpenPerson: (String) -> Unit = {},
    /**
     * «Выполнено» / «Вернуть в работу»: сохранить черновик, затем отметить задачу — одной записью, чтобы набранное не пропадало.
     * Черновик null — поля не менялись, нужна только отметка.
     */
    onSaveAndToggle: (Draft?, Boolean) -> Unit = { _, _ -> },
) {
    DialogWindow(
        onCloseRequest = onClose,
        title = if (target.id == null) "Новая задача" else "Задача",
        state = rememberDialogState(size = dialogSize(620, 780)),
        resizable = true,
    ) {
        PinTheme {
            EditorContent(
                data, target, today, onClose, onSave, onDelete, onAttach, onRemoveAttachment, onCreateList, onPrint,
                pickFile = {
                    val dialog = FileDialog(window, "Приложить файл", FileDialog.LOAD).apply { isVisible = true }
                    dialog.file?.let { File(dialog.directory, it) }
                },
                onOpenPerson = onOpenPerson,
                onSaveAndToggle = onSaveAndToggle,
            )
        }
    }
}

/** Содержимое окна правки (отдельно от окна — для снимков экрана). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditorContent(
    data: PinData,
    target: EditTarget,
    today: Long,
    onClose: () -> Unit,
    onSave: (Draft) -> Unit,
    onDelete: (String) -> Unit,
    onAttach: (String, String, ByteArray) -> Unit,
    onRemoveAttachment: (String, String) -> Unit,
    onCreateList: (String) -> Unit,
    /** Напечатать лист задачи: черновик — что сейчас в окне, — список и вложения записи. */
    onPrint: (Draft, String?, List<Attachment>) -> Unit,
    pickFile: () -> File?,
    onOpenPerson: (String) -> Unit = {},
    /** «Выполнено» / «Вернуть в работу»: черновик (null — поля не менялись) и отметка — одной записью. */
    onSaveAndToggle: (Draft?, Boolean) -> Unit = { _, _ -> },
) {
    // Правка начинается с записи на сегодня: отставшая от переноса задача не утащит галочки пропущенного повтора в новый.
    val entry = target.id?.let { data.byId[it]?.let { e -> Edits.rolled(e, today) } }
    // Задача без дня открывается на сегодня — как на телефоне.
    val initial = remember(target) { entry?.let { Edits.draftOf(it, today) } ?: Draft(title = "", day = target.day) }
    var title by remember(target) { mutableStateOf(initial.title) }
    var dateText by remember(target) { mutableStateOf(DateText.format(initial.day)) }
    var timeText by remember(target) { mutableStateOf(initial.timeMinutes?.let(RuText::time) ?: "") }
    var priority by remember(target) { mutableStateOf(initial.priority) }
    var repeat by remember(target) { mutableStateOf(initial.repeat) }
    var listId by remember(target) { mutableStateOf(initial.listId) }
    var personIds by remember(target) { mutableStateOf(initial.personIds) }
    var tags by remember(target) { mutableStateOf(initial.tags.joinToString(", ")) }
    // Новая задача — одно напоминание «в срок», как на телефоне.
    var reminders by remember(target) { mutableStateOf(if (entry == null) listOf(0) else initial.reminders) }
    var body by remember(target) { mutableStateOf(TextFieldValue(initial.body)) }
    var error by remember(target) { mutableStateOf<String?>(null) }
    // Кому можно поручить — пока включены «Люди».
    val who: List<PersonEntity> = if (Feature.PEOPLE.on()) data.people.filter { !it.deleted } else emptyList()
    // «Поручить…» из правого щелчка по строке описания (людей много): строка, которой поручают.
    var pickLine by remember(target) { mutableStateOf<Int?>(null) }
    // «Удалить» — в два шага, как у важных дат: первым нажатием спрашиваем.
    var confirmDelete by remember(target) { mutableStateOf(false) }

    /** Поручить строку под курсором: она станет пунктом «- [ ]», в конец встанет «[[Имя]]»; курсор — сразу после имени. */
    fun assignAtCursor(name: String) {
        val (text, cursor) = Markdown.insertMention(body.text, body.selection.end, name) ?: return
        body = TextFieldValue(text, TextRange(cursor))
    }

    /** Поручить строку предпросмотра [line]; имени нет — снять человека со строки. */
    fun assignLine(line: Int, name: String?) {
        val text = Markdown.setMention(body.text, line, name)
        body = TextFieldValue(text, TextRange(text.length))
    }

    val day = DateText.parse(dateText, today)
    val time = if (timeText.isBlank()) null else DateText.parseTime(timeText)
    val editable = entry == null || entry.entryType == EntryType.ONE_TIME || entry.entryType == EntryType.RECURRING

    /** Всё, что сейчас в окне, одним черновиком — его сохраняют и печатают. */
    fun draft() = initial.copy(
        title = title,
        body = body.text,
        day = day ?: initial.day,
        timeMinutes = time,
        priority = priority,
        tags = tags.split(',', ' ', ';').map { it.trim().removePrefix("#") }.filter { it.isNotEmpty() },
        repeat = repeat,
        listId = listId,
        personIds = personIds,
        reminders = reminders,
    )

    /** Проверка полей: null — всё верно, иначе текст ошибки. Один и тот же для «Сохранить» и «Выполнено». */
    fun problem(): String? = when {
        title.isBlank() -> "Напишите, что сделать"
        day == null -> "Дата — в виде 4.11.2026"
        timeText.isNotBlank() && time == null -> "Время — в виде 18:30"
        else -> null
    }

    fun save() {
        val p = problem()
        if (p != null) error = p else onSave(draft())
    }

    /**
     * «Выполнено» / «Вернуть в работу»: сперва сохраняет набранное — иначе правки, сделанные в окне, пропадали, — затем отмечает.
     * Поля не трогали — только отметка: снятие отметки с выполненного повтора возвращает его галочки.
     */
    fun mark(done: Boolean) {
        val p = problem()
        if (p == null) {
            val d = draft()
            onSaveAndToggle(if (d == initial) null else d, done)
        } else {
            error = p
        }
    }

    pickLine?.let { line -> PersonPickerDialog(who, onClose = { pickLine = null }) { name -> assignLine(line, name) } }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (!editable) {
                Text(
                    "Дни рождения, праздники и планы пока меняются только на телефоне.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            OutlinedTextField(title, { title = it; error = null }, label = { Text("Что сделать") }, textStyle = fieldTextStyle, singleLine = true, modifier = Modifier.fillMaxWidth())

            Label("Когда")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                OutlinedTextField(
                    dateText, { dateText = it; error = null },
                    label = { Text("Дата") },
                    textStyle = fieldTextStyle,
                    singleLine = true,
                    isError = day == null,
                    supportingText = { Text(day?.let { RuText.relativeDayWithDate(it, today) } ?: "например, 4.11.2026") },
                    modifier = Modifier.width(200.dp),
                )
                OutlinedTextField(
                    timeText, { timeText = it; error = null },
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
                    FilterChip(selected = day == d, onClick = { dateText = DateText.format(d) }, label = { Text(label) })
                }
            }

            Label("Напоминания")
            if (time == null) {
                Text("Укажите время задачи — напоминания считаются от него.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            reminders.forEachIndexed { i, minutes ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("🔔 Напомнить")
                    val presets = (REMINDER_PRESETS + minutes).distinct().sorted()
                    Choice(
                        current = Reminders.describeAdvance(minutes),
                        options = presets.map { m -> Reminders.describeAdvance(m) to { reminders = reminders.mapIndexed { j, v -> if (j == i) m else v }.distinct() } },
                    )
                    TextButton(onClick = { reminders = reminders.filterIndexed { j, _ -> j != i } }) { Text("✕") }
                }
            }
            if (reminders.size < Reminders.MAX_REMINDERS) {
                TextButton(onClick = { reminders = reminders + Reminders.suggestNext(reminders) }) { Text("+ Добавить напоминание") }
            }

            Label("Повтор")
            Choice(
                current = repeatChoices(day ?: today, repeat).firstOrNull { it.second == repeat }?.first ?: "Не повторять",
                options = repeatChoices(day ?: today, repeat).map { it.first to { repeat = it.second } },
            )

            Label("Приоритет")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Priority.LOW to "Низкий", Priority.NORMAL to "Обычный", Priority.HIGH to "Важный").forEach { (p, label) ->
                    FilterChip(selected = priority == p, onClick = { priority = p }, label = { Text(label) })
                }
            }

            Label("Список")
            val lists = data.lists.filter { !it.deleted }.sortedBy { it.sortOrder }
            var newList by remember(target) { mutableStateOf("") }
            // Только что созданный список выбирается сам, как только появится в данных.
            var pending by remember(target) { mutableStateOf<String?>(null) }
            pending?.let { name -> createdList(lists, name)?.let { listId = it.id; pending = null } }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Choice(
                    current = lists.firstOrNull { it.id == listId }?.name ?: "Без списка",
                    options = listOf("Без списка" to { listId = null }) + lists.map { l -> l.name to { listId = l.id } },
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

            if (who.isNotEmpty()) {
                Label(if (personIds.size > 1) "Ответственные" else "Ответственный")
                PeopleChoiceMulti(
                    current = personIds.mapNotNull { id -> who.firstOrNull { it.id == id } },
                    people = who,
                    onChange = { personIds = it },
                )
            }

            OutlinedTextField(tags, { tags = it }, label = { Text("Теги через запятую") }, textStyle = fieldTextStyle, singleLine = true, modifier = Modifier.fillMaxWidth())

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Label("Описание (markdown: «- [ ] пункт», **жирный**, ссылки)")
                Spacer(Modifier.weight(1f))
                if (who.isNotEmpty()) {
                    // Строка под курсором: не чекбокс — станет им; в текст пишется «[[Имя]]».
                    PeopleChoice("👤 кому", who, onPick = { assignAtCursor(it.name) })
                }
            }
            OutlinedTextField(
                value = body,
                onValueChange = { new ->
                    val cont = Markdown.continueList(body.text, new.text, new.selection.start)
                    body = if (cont != null) TextFieldValue(cont.first, TextRange(cont.second)) else new
                },
                minLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
            if (body.text.isNotBlank()) {
                Box(Modifier.padding(start = 4.dp)) {
                    MarkdownText(
                        body.text,
                        // Правый щелчок по строке чекбокса — кому она поручена. Людей много — меню было бы длинным: «Поручить…»
                        // открывает выбор с поиском.
                        assignMenu = if (who.isEmpty()) null else ({ line ->
                            if (who.size > Assignments.MANY_PEOPLE) {
                                listOf("Снять" to { assignLine(line, null) }, "Поручить…" to { pickLine = line })
                            } else {
                                listOf("Снять" to { assignLine(line, null) }) + who.map { p -> p.name to { assignLine(line, p.name) } }
                            }
                        }),
                        people = who,
                        onOpenPerson = onOpenPerson,
                    )
                }
            }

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
                        error = "Файл больше 10 МБ"
                    } else if (used + file.length() > Attachments.MAX_TOTAL_BYTES) {
                        error = "Вложения уже занимают ${Attachments.megabytes(used)} МБ, а всего в Pin.zip помещается 50 МБ"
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

            entry?.let { e ->
                Text(
                    buildList {
                        e.originalDay?.let { add("Изначально на " + RuText.relativeDay(it, today)) }
                        if (e.rollovers > 0) add(RuText.rollovers(e.rollovers))
                        if (e.entryStatus == TaskStatus.FAILED) add("Не выполнено: закрыта, в списках задач не показывается")
                    }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // История повторов — только периодической задаче; блок общий с телефоном.
            val history = remember(entry?.id, data) {
                entry?.takeIf { it.schedule != null }?.let { e -> History.build(data.statEvents().filter { ev -> ev.entryId == e.id }) }
            }
            if (history != null) HistoryBlock(history, today)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // Пока спрашивают об удалении, «Печать…» и «Выполнено» уступают место вопросу — иначе ряд не помещается по ширине.
            if (!confirmDelete) {
                TextButton(onClick = { onPrint(draft(), data.listsById[listId]?.name, entry?.let { Attachments.parse(it.attachments) } ?: emptyList()) }) { Text("Печать…") }
            }
            if (entry != null) {
                if (confirmDelete) {
                    Text("Удалить?", modifier = Modifier.align(Alignment.CenterVertically))
                    TextButton(onClick = { onDelete(entry.id) }) { Text("Да, удалить", color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { confirmDelete = false }) { Text("Нет") }
                } else {
                    TextButton(onClick = { confirmDelete = true }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
                    val done = entry.entryStatus == TaskStatus.DONE || (entry.schedule != null && entry.completedDay == today)
                    TextButton(onClick = { mark(!done) }) { Text(if (done) "Вернуть в работу" else "Выполнено") }
                }
            }
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = onClose) { Text("Отмена") }
            Button(onClick = ::save, enabled = editable) { Text("Сохранить") }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Кнопка с выпадающим списком вариантов. */
@Composable
private fun Choice(current: String, options: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { Text("$current  ▾") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (label, pick) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { pick(); open = false })
            }
        }
    }
}

/**
 * Кнопка с выбором человека. Над списком — строка поиска (по имени, «кто это», заметке): курсор в ней с открытия, Enter —
 * первый найденный. [none] — вариант «без человека» (название и действие), стоит первым при любом запросе.
 */
@Composable
private fun PeopleChoice(
    current: String,
    people: List<PersonEntity>,
    none: Pair<String, () -> Unit>? = null,
    onPick: (PersonEntity) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { Text("$current  ▾") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // Живёт, пока список открыт: каждый раз начинают с пустого запроса.
            var query by remember { mutableStateOf("") }
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            val found = remember(people, query) { Assignments.find(people, query) }
            // Ширина строки — как у самого широкого пункта меню: список не меняет ширину, пока печатают.
            PersonSearchLine(
                query, { query = it }, focus,
                onEnter = { found.firstOrNull()?.let { onPick(it); open = false } },
                modifier = Modifier.width(280.dp).padding(horizontal = 12.dp, vertical = 4.dp),
            )
            none?.let { (label, pick) -> DropdownMenuItem(text = { Text(label) }, onClick = { pick(); open = false }) }
            if (found.isEmpty()) {
                Box(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp)) {
                    Text("Никого не нашлось", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            found.forEach { p -> DropdownMenuItem(text = { Text(p.name) }, onClick = { onPick(p); open = false }) }
        }
    }
}

/**
 * Кнопка «Ответственные»: их можно назначить несколько. У отмеченных в меню — галочка, и меню не закрывается, пока
 * отмечают; «Не задано» снимает все отметки, «Готово» применяет и закрывает (шаг в сторону или Esc — не применяет).
 */
@Composable
private fun PeopleChoiceMulti(current: List<PersonEntity>, people: List<PersonEntity>, onChange: (List<String>) -> Unit) {
    var open by remember { mutableStateOf(false) }
    // Отметки — черновик: применяются кнопкой «Готово», при новом открытии начинаются с текущих.
    var chosen by remember { mutableStateOf(current.map { it.id }) }
    Box {
        OutlinedButton(onClick = { chosen = current.map { it.id }; open = true }) {
            Text((if (current.isEmpty()) "Не задано" else "👤 " + current.joinToString(", ") { it.name }) + "  ▾")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // Живёт, пока список открыт: каждый раз начинают с пустого запроса.
            var query by remember { mutableStateOf("") }
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            val found = remember(people, query) { Assignments.find(people, query) }
            // Отметить или снять — и вернуть курсор в строку поиска: пункт меню забирает фокус себе.
            fun toggle(id: String) {
                chosen = if (id in chosen) chosen - id else chosen + id
                focus.requestFocus()
            }
            PersonSearchLine(
                query, { query = it }, focus,
                onEnter = { found.firstOrNull()?.let { toggle(it.id) } },
                modifier = Modifier.width(280.dp).padding(horizontal = 12.dp, vertical = 4.dp),
            )
            DropdownMenuItem(text = { Text("Не задано") }, onClick = { chosen = emptyList(); focus.requestFocus() })
            if (found.isEmpty()) {
                Box(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp)) {
                    Text("Никого не нашлось", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // Отмеченные — с галочкой в отдельном столбце: имена стоят в одну линию.
            found.forEach { p ->
                val checked = p.id in chosen
                DropdownMenuItem(text = { Text(p.name) }, onClick = { toggle(p.id) }, leadingIcon = { if (checked) Text("✓") })
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Готово") }, onClick = { onChange(chosen); open = false })
        }
    }
}

/**
 * Строка поиска человека. Enter с непустым запросом — [onEnter] (первый найденный), с пустым — ничего; стрелки не уводят
 * курсор из строки: остальное под ней выбирают мышью.
 */
@Composable
private fun PersonSearchLine(query: String, onQuery: (String) -> Unit, focus: FocusRequester, onEnter: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        placeholder = { Text("Имя, кто это, заметка", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        // Очистил — и дальше пиши: у кнопки ✕ фокус забирает себе, возвращаем его строке.
        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onQuery(""); focus.requestFocus() }) { Text("✕") } },
        singleLine = true,
        textStyle = fieldTextStyle,
        modifier = modifier.focusRequester(focus).onPreviewKeyEvent { e ->
            when {
                e.type != KeyEventType.KeyDown -> false
                e.key == Key.Enter || e.key == Key.NumPadEnter -> {
                    if (query.isNotEmpty()) onEnter()
                    true
                }
                e.key == Key.DirectionUp || e.key == Key.DirectionDown -> true
                else -> false
            }
        },
    )
}

/** Окно «Поручить…»: выбор человека с поиском для строки описания, когда людей много и меню правого щелчка было бы длинным. */
@Composable
private fun PersonPickerDialog(people: List<PersonEntity>, onClose: () -> Unit, onPick: (String) -> Unit) {
    EditDialog("Кому поручить строку", 560, onClose = onClose) {
        // Живёт, пока окно открыто: каждый раз начинают с пустого запроса.
        var query by remember { mutableStateOf("") }
        val focus = remember { FocusRequester() }
        // Курсор — в строке поиска с открытия: можно сразу набирать.
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        val found = remember(people, query) { Assignments.find(people, query) }
        DialogBody(
            buttons = {
                Spacer(Modifier.weight(1f))
                OutlinedButton(onClick = onClose) { Text("Отмена") }
            },
        ) {
            PersonSearchLine(query, { query = it }, focus, onEnter = { found.firstOrNull()?.let { onPick(it.name); onClose() } }, Modifier.fillMaxWidth())
            if (found.isEmpty()) Hint("Никого не нашлось")
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                found.forEach { p -> PickRow("👤 ${p.name}") { onPick(p.name); onClose() } }
            }
        }
    }
}

/** Строка выбора в окне «Поручить…»: нажатие — поручить этому. */
@Composable
private fun PickRow(label: String, onPick: () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onPick).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
