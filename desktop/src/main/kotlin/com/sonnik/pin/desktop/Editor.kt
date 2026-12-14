package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import com.sonnik.pin.data.ListEntity
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.Attachments
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Feature
import com.sonnik.pin.engine.History
import com.sonnik.pin.engine.Lists
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskListRef
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.Tags
import com.sonnik.pin.ui.HistoryBlock
import java.awt.FileDialog
import java.io.File
import java.time.LocalDate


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
        DarkTitleBar()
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

/** Содержимое окна правки (отдельно от окна — для снимков экрана); части формы — в EditorFields.kt. */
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
        tags = Tags.parse(tags),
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

            WhenFields(
                dateText, { dateText = it; error = null },
                day, today,
                timeText, { timeText = it; error = null },
                time,
                onPickDay = { dateText = DateText.format(it) },
            )

            ReminderFields({ reminders }, onChange = { reminders = it }, timeKnown = time != null)

            OrganizeFields(
                day = day ?: today, repeat = repeat, onRepeat = { repeat = it },
                priority = priority, onPriority = { priority = it },
                lists = data.lists.filter { !it.deleted }.sortedBy { it.sortOrder },
                listId = listId, onListId = { listId = it },
                onCreateList = onCreateList, target = target,
            )

            if (who.isNotEmpty()) {
                Label(if (personIds.size > 1) "Ответственные" else "Ответственный")
                PeopleChoiceMulti(
                    current = personIds.mapNotNull { id -> who.firstOrNull { it.id == id } },
                    people = who,
                    onChange = { personIds = it },
                )
            }

            OutlinedTextField(tags, { tags = it }, label = { Text("Теги через запятую") }, textStyle = fieldTextStyle, singleLine = true, modifier = Modifier.fillMaxWidth())

            BodyField(
                { body }, { body = it }, who,
                onAssignAtCursor = ::assignAtCursor, onAssignLine = ::assignLine,
                onPickLine = { pickLine = it }, onOpenPerson = onOpenPerson,
            )

            AttachmentsFields(
                entry, data, pickFile,
                onAttach, onRemoveAttachment, onError = { error = it },
            )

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
        EditorFooter(
            target, entry, today, editable,
            onPrint = { onPrint(draft(), data.listsById[listId]?.name, entry?.let { Attachments.parse(it.attachments) } ?: emptyList()) },
            onMark = ::mark, onDelete, onClose, onSave = ::save,
        )
    }
}

@Composable
internal fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Кнопка с выпадающим списком вариантов. */
@Composable
internal fun Choice(current: String, options: List<Pair<String, () -> Unit>>) {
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
