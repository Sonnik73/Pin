package com.sonnik.pin.desktop

import com.sonnik.pin.ui.tertiaryInk
import com.sonnik.pin.ui.PinOutlinedButton
import com.sonnik.pin.ui.PinTextButton
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.DialogWindowScope
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.rememberDialogState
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
import com.sonnik.pin.engine.OccurrenceHistory
import com.sonnik.pin.engine.Reminders
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskComment
import com.sonnik.pin.engine.TaskListRef
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.Tags
import com.sonnik.pin.engine.tr
import com.sonnik.pin.ui.HistoryBlock
import com.sonnik.pin.ui.SelectedTags
import com.sonnik.pin.ui.TagChoices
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
        tr("Не повторять") to null,
        RepeatRule.parse("daily")?.let { tr("Каждый день") to it },
        RepeatRule.parse("weekly mon,tue,wed,thu,fri")?.let { tr("По будням") to it },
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

/** У задачи и плана одинаковое растягиваемое окно. На низком экране высоту ограничивает рабочая область. */
@Composable
internal fun EntryEditorWindow(title: String, onClose: () -> Unit, content: @Composable DialogWindowScope.() -> Unit) {
    DialogWindow(
        onCloseRequest = onClose,
        title = title,
        state = rememberDialogState(size = dialogSize(EDITOR_WIDTH, EDITOR_HEIGHT)),
        resizable = true,
    ) {
        DarkTitleBar()
        PinTheme { content() }
    }
}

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
    /** Напечатать лист задачи: черновик — что сейчас в окне, — список, вложения записи и её комментарии (на лист — по выбору). */
    onPrint: (Draft, String?, List<Attachment>, List<TaskComment>) -> Unit,
    /** Щелчок по метке человека в описании — открыть его карточку. */
    onOpenPerson: (String) -> Unit = {},
    /**
     * «Выполнено» / «Вернуть в работу»: сохранить черновик, затем отметить задачу — одной записью, чтобы набранное не пропадало.
     * Черновик null — поля не менялись, нужна только отметка.
     */
    onSaveAndToggle: (Draft?, Boolean) -> Unit = { _, _ -> },
    /** Комментарий: текст, текст подпункта (null — к задаче целиком) и день повтора (null — текущий); удалить — какой комментарий. */
    onAddComment: (String, String?, Long?) -> Unit = { _, _, _ -> },
    onDeleteComment: (TaskComment) -> Unit = {},
) {
    EntryEditorWindow(if (target.id == null) tr("Новая задача") else tr("Задача"), onClose) {
        EditorContent(
            data, target, today, onClose, onSave, onDelete, onAttach, onRemoveAttachment, onCreateList, onPrint,
            pickFile = {
                val dialog = FileDialog(window, tr("Приложить файл"), FileDialog.LOAD).apply { isVisible = true }
                dialog.file?.let { File(dialog.directory, it) }
            },
            onOpenPerson = onOpenPerson,
            onSaveAndToggle = onSaveAndToggle,
            onAddComment = onAddComment,
            onDeleteComment = onDeleteComment,
        )
    }
}

/**
 * Запись [current] изменилась с момента открытия окна ([opened]) не самим окном — на другом устройстве, пока окно открыто
 * (хранилище перечитывает файл каждые три секунды). Время изменения не в счёт — его двигает любое действие; вложения и
 * комментарии окно меняет само («Приложить файл», «убрать», комментарий) — черновик их не перезаписывает. «Сохранить»
 * с прежними полями перезаписал бы чужую правку старым значением.
 */
internal fun changedOutside(opened: EntryEntity?, current: EntryEntity?): Boolean {
    if (opened == null || current == null) return false
    val same = { e: EntryEntity ->
        // Служебные версии меняются и при добавлении комментария в этом же окне.
        val extra = com.sonnik.pin.data.MdFiles.decodeExtra(e.extra) - com.sonnik.pin.data.TaskMerge.KEY
        e.copy(updatedAt = 0, attachments = null, comments = null, extra = com.sonnik.pin.data.MdFiles.encodeExtra(extra))
    }
    return same(opened) != same(current)
}

/**
 * Окно правки простояло открытым через ночь. Запись за это время перенесена ([settledToday]): невыполненная — на сегодня (исходный
 * день и счётчик переносов — у записи), периодическая — на новый повтор с чистым списком. Окно же помнит поля с открытия —
 * [initial] (запись с открытия — [opened]; у новой задачи её нет). База черновика на сегодня — запись на нынешнем дне. Новая задача,
 * открытая на «сегодня» ([openedToday]), и наутро относится к «сегодня»; открытая на другой день (из календаря) — к нему.
 * Раньше датой черновика был текст поля с открытия: сохранение наутро уводило разовую задачу на вчерашний день («перенесено
 * 1 раз», событие ROLLED за вчера), а периодической возвращало галочки прошлого повтора.
 */
internal fun settledBase(opened: EntryEntity?, initial: Draft, openedToday: Long, today: Long): Draft =
    opened?.let { Edits.draftOf(it, today) } ?: initial.copy(day = if (initial.day == openedToday) today else initial.day)

/** День черновика: поле даты меняли — как записано (null — запись неверна); не меняли — как в записи на сегодня ([settledBase]). */
internal fun draftDay(edited: Boolean, dateText: String, settled: Draft, today: Long): Long? =
    if (edited) DateText.parse(dateText, today) else settled.day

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
    /** Напечатать лист задачи: черновик — что сейчас в окне, — список, вложения записи и её комментарии (на лист — по выбору). */
    onPrint: (Draft, String?, List<Attachment>, List<TaskComment>) -> Unit,
    pickFile: () -> File?,
    onOpenPerson: (String) -> Unit = {},
    /** «Выполнено» / «Вернуть в работу»: черновик (null — поля не менялись) и отметка — одной записью. */
    onSaveAndToggle: (Draft?, Boolean) -> Unit = { _, _ -> },
    /** Комментарий: текст, текст подпункта (null — к задаче целиком) и день повтора (null — текущий); удалить — какой комментарий. */
    onAddComment: (String, String?, Long?) -> Unit = { _, _, _ -> },
    onDeleteComment: (TaskComment) -> Unit = {},
) {
    // Правка начинается с записи на сегодня: отставшая от переноса задача не утащит галочки пропущенного повтора в новый.
    val entry = target.id?.let { data.byId[it]?.let { e -> Edits.rolled(e, today) } }
    // Запись на момент открытия окна: с ней сверяется, не изменили ли задачу на другом устройстве, пока окно открыто.
    val opened = remember(target) { entry }
    // Задачу удалили на другом устройстве, пока окно открыто: править нечего, а молча закрыть окно — потерять набранное.
    val gone = target.id != null && entry?.deleted == true
    // Задача без дня открывается на сегодня — как на телефоне.
    val initial = remember(target) { entry?.let { Edits.draftOf(it, today) } ?: Draft(title = "", day = target.day) }
    // День, когда окно открыли: новая задача, открытая на «сегодня», и наутро относится к «сегодня».
    val openedToday = remember(target) { today }
    var title by remember(target) { mutableStateOf(initial.title) }
    var dateText by remember(target) { mutableStateOf(DateText.format(entry?.dueDay ?: initial.day)) }
    // Поле даты правили — сохраняют как записано; нетронутое следует записи (окно простояло ночь — задача перенесена на сегодня).
    var dateEdited by remember(target) { mutableStateOf(false) }
    var timeText by remember(target) { mutableStateOf(initial.timeMinutes?.let(RuText::time) ?: "") }
    var priority by remember(target) { mutableStateOf(initial.priority) }
    var repeat by remember(target) { mutableStateOf(initial.repeat) }
    var listId by remember(target) { mutableStateOf(initial.listId) }
    var personIds by remember(target) { mutableStateOf(initial.personIds) }
    var tags by remember(target) { mutableStateOf(initial.tags.joinToString(", ")) }
    // Новая задача — одно напоминание «в срок», как на телефоне.
    var reminders by remember(target) { mutableStateOf(if (entry == null) listOf(0) else initial.reminders) }
    var body by remember(target) { mutableStateOf(TextFieldValue(initial.body)) }
    // Описание не правили — как в записи на сегодня (ночной перенос начинает новый повтор с чистым списком).
    var bodyEdited by remember(target) { mutableStateOf(false) }
    var error by remember(target) { mutableStateOf<String?>(null) }
    // Окно простояло открытым через ночь: запись перенесена на сегодня, а окно помнит поля с открытия. Запись с открытия на сегодняшнем
    // дне — с ней сверяются, не изменили ли задачу на другом устройстве: ночной перенос — не чужая правка. Нетронутые дату и описание
    // берутся из записи на сегодня ([settledBase]) и показываются в полях: что в окне, то и сохранится.
    val settledEntry = opened?.let { Edits.rolled(it, today) }
    val base = settledBase(opened, initial, openedToday, today)
    val settled = base.copy(day = settledEntry?.dueDay ?: base.day)
    val confirmDate = com.sonnik.pin.ui.dateConfirmation(settledEntry, today)
    LaunchedEffect(settled) {
        if (!dateEdited) dateText = DateText.format(settled.day)
        if (!bodyEdited && body.text != settled.body) body = TextFieldValue(settled.body)
    }
    // Запись изменилась на другом устройстве, пока окно открыто: «Сохранить» сначала спрашивает ([pendingSave] — что сохранить).
    val changedElsewhere = !gone && changedOutside(settledEntry, entry)
    var pendingSave by remember(target) { mutableStateOf<(() -> Unit)?>(null) }
    // Кому можно поручить — пока включены «Люди».
    val who: List<PersonEntity> = if (Feature.PEOPLE.on()) data.people.filter { !it.deleted } else emptyList()
    // «Поручить…» из правого щелчка по строке описания (людей много): строка, которой поручают.
    var pickLine by remember(target) { mutableStateOf<Int?>(null) }
    // Комментарий, который просят: к подпункту предпросмотра описания («💬») или к задаче целиком.
    var commentAsk by remember(target) { mutableStateOf<CommentAsk?>(null) }
    // Только что созданный список выбирается сам, как только появится в данных. Пока он не пришёл, «Сохранить» ждёт: иначе
    // «Создать» и сразу «Сохранить» уходили задачей без списка, а список оставался пустым.
    var pendingList by remember(target) { mutableStateOf<String?>(null) }
    val lists = data.lists.filter { !it.deleted }.sortedBy { it.sortOrder }
    pendingList?.let { name -> createdList(lists, name)?.let { listId = it.id; pendingList = null } }

    /** Описание изменили в окне (набрали, поручили строку): с этого момента сохраняется то, что в окне. */
    fun editBody(value: TextFieldValue) {
        body = value
        bodyEdited = true
    }

    /** Поручить строку под курсором: она станет пунктом «- [ ]», в конец встанет «[[Имя]]»; курсор — сразу после имени. */
    fun assignAtCursor(name: String) {
        val (text, cursor) = Markdown.insertMention(body.text, body.selection.end, name) ?: return
        editBody(TextFieldValue(text, TextRange(cursor)))
    }

    /** Поручить строку предпросмотра [line]; имени нет — снять человека со строки. */
    fun assignLine(line: Int, name: String?) {
        val text = Markdown.setMention(body.text, line, name)
        editBody(TextFieldValue(text, TextRange(text.length)))
    }

    val day = draftDay(dateEdited, dateText, settled, today)
    val time = if (timeText.isBlank()) null else DateText.parseTime(timeText)
    val editable = entry == null || entry.entryType == EntryType.ONE_TIME || entry.entryType == EntryType.RECURRING

    // Порядок Tab в двух колонках — по границам ([EditorTabs]); какая остановка левой колонки последняя, решают показанные напоминания.
    val tabs = remember(target) { EditorTabs() }
    tabs.lastLeft = when {
        // Без времени задачи строк напоминаний нет — левую колонку замыкает последний быстрый выбор дня.
        time == null -> tabs.week
        reminders.size < Reminders.MAX_REMINDERS -> tabs.add
        reminders.isNotEmpty() -> tabs.remove[reminders.lastIndex]
        else -> tabs.week
    }

    /** Всё, что сейчас в окне, одним черновиком — его сохраняют и печатают. Нетронутые дату и описание — из записи на сегодня: их за ночь мог перенести ночной перенос. */
    fun draft() = settled.copy(
        title = title,
        body = if (bodyEdited) body.text else settled.body,
        day = day ?: settled.day,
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
        title.isBlank() -> tr("Напишите, что сделать")
        day == null -> tr("Дата — в виде 4.11.2026")
        timeText.isNotBlank() && time == null -> tr("Время — в виде 18:30")
        else -> null
    }

    /** Сохранить набранное: запись с открытия окна менялась на другом устройстве — сначала спросят, записывать ли поверх. */
    fun run(action: () -> Unit) {
        if (changedElsewhere) pendingSave = action else action()
    }

    fun save() {
        val p = problem()
        // Не изменилось — и сохранять нечего: «Сохранить» для этого недоступен, окно закрывают «Отменой».
        if (p != null) error = p else if (draft() != settled) confirmDate(draft()) { result -> run { onSave(result) } }
    }

    /**
     * «Выполнено» / «Вернуть в работу»: сперва сохраняет набранное — иначе правки, сделанные в окне, пропадали, — затем отмечает.
     * Поля не трогали — только отметка: снятие отметки с выполненного повтора возвращает его галочки.
     */
    fun mark(done: Boolean) {
        val p = problem()
        if (p == null) {
            val d = draft()
            // Поля не трогали — перезаписывать нечего, и спрашивать не о чем.
            if (d == settled) onSaveAndToggle(null, done)
            else if (d.repeat != null) confirmDate(d) { result -> run { onSaveAndToggle(result, done) } }
            else run { onSaveAndToggle(d, done) }
        } else {
            error = p
        }
    }

    val notice = when {
        error != null -> error
        gone -> tr("Задача удалена на другом устройстве — сохранить правку некуда. Набранное можно перенести в другую задачу.")
        pendingSave != null -> tr("Задача изменилась на другом устройстве, пока окно открыто. Записать вместо неё то, что в окне?")
        else -> null
    }

    pickLine?.let { line -> PersonPickerDialog(who, onClose = { pickLine = null }) { name -> assignLine(line, name) } }
    commentAsk?.let { ask ->
        CommentDialog(
            ask, today,
            // Комментарий к пункту — по тексту пункта в описании, которое уйдёт в запись, когда нажмут «Сохранить».
            // День повтора не назван — комментарий относится к текущему (правило возьмёт его у записи на сегодня).
            onSend = { text, item, of -> commentAsk = null; onAddComment(text, item, of) },
            onClose = { commentAsk = null },
        )
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (!editable && !gone) {
                Text(
                    tr("Дни рождения, праздники и планы пока меняются только на телефоне."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.tertiaryInk,
                )
            }
            OutlinedTextField(
                title, { title = it; error = null },
                label = { Text(tr("Что сделать")) }, textStyle = fieldTextStyle, singleLine = true,
                isError = error != null && title.isBlank(),
                // По Tab из названия — в дату, первую остановку левой колонки.
                modifier = Modifier.fillMaxWidth().focusRequester(tabs.title).focusProperties { next = tabs.date },
            )

            // Короткие поля — в две колонки ([editorTwoColumns]): слева «Когда» и «Напоминания», справа «Приоритет», «Список»
            // и «Повтор». Название, ответственные, теги, описание и вложения — во всю ширину. Каждая колонка — группа фокуса:
            // внутри неё Tab идёт сверху вниз и не выпрыгивает в соседнюю, пока не дойдёт до конца. Из «Повтор» фокус уходит
            // дальше сам, через ответственного; явной связи с тегами здесь нет — она пропускала бы ответственного.
            BoxWithConstraints {
                val two = editorTwoColumns(maxWidth)
                val left: @Composable () -> Unit = {
                    WhenFields(
                        dateText, { dateText = it; dateEdited = true; error = null },
                        day, today,
                        timeText, { timeText = it; error = null },
                        time,
                        showError = error != null,
                        // Быстрый выбор дня — тоже правка поля: исправляет дату, строка ошибки о ней больше не верна.
                        onPickDay = { dateText = DateText.format(it); dateEdited = true; error = null },
                        inColumn = two,
                        tabs = tabs,
                    )
                    ReminderFields({ reminders }, onChange = { reminders = it }, timeKnown = time != null, tabs = tabs)
                }
                val priorityFields: @Composable () -> Unit = { PriorityFields(priority, { priority = it }, tabs) }
                val listFields: @Composable () -> Unit = {
                    ListFields(
                        lists,
                        // Список выбрали руками — ожидание созданного снимается.
                        listId, { listId = it; pendingList = null },
                        onCreateList = { name -> onCreateList(name); pendingList = name }, target = target, inColumn = two,
                    )
                }
                val repeatFields: @Composable () -> Unit = { RepeatFields(day ?: today, repeat, { repeat = it }) }
                if (two) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(EDITOR_COLUMN_GAP)) {
                        Column(Modifier.weight(1f).focusGroup(), verticalArrangement = Arrangement.spacedBy(14.dp)) { left() }
                        Column(Modifier.weight(1f).focusGroup(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            priorityFields()
                            listFields()
                            repeatFields()
                        }
                    }
                } else {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        left()
                        priorityFields()
                        listFields()
                        repeatFields()
                    }
                }
            }

            if (who.isNotEmpty()) {
                Label(if (personIds.size > 1) tr("Ответственные") else tr("Ответственный"))
                PeopleChoiceMulti(
                    current = personIds.mapNotNull { id -> who.firstOrNull { it.id == id } },
                    people = who,
                    onChange = { personIds = it },
                )
            }

            if (Feature.TAGS.on()) {
                EditorTags(tags, data.rankedTags) { tags = it; error = null }
            }

            BodyField(
                { body }, ::editBody, who,
                onAssignAtCursor = ::assignAtCursor, onAssignLine = ::assignLine,
                onPickLine = { pickLine = it }, onOpenPerson = onOpenPerson,
                today = today,
                // Комментарий к пункту — по тексту пункта в описании на момент щелчка.
                onComment = if (!com.sonnik.pin.engine.Feature.COMMENTS.on() || entry == null || !editable || gone) null else ({ line -> commentAsk = CommentAsk(Markdown.itemText(body.text, line)) }),
            )

            // Комментарии — только у задачи: сохраняются сразу, не с полями окна.
            if (entry == null || editable) {
                if (com.sonnik.pin.engine.Feature.COMMENTS.on()) CommentsFields(
                    entry?.takeIf { !it.deleted }, today,
                    onAdd = { commentAsk = CommentAsk(null) },
                    onRemove = onDeleteComment,
                )
            }

            if (com.sonnik.pin.engine.Feature.ATTACHMENTS.on()) AttachmentsFields(
                entry?.takeIf { !it.deleted }, data, pickFile,
                onAttach, onRemoveAttachment, onError = { error = it },
            )

            entry?.let { e ->
                Text(
                    buildList {
                        e.originalDay?.let { add(tr("Изначально на {0}", RuText.relativeDay(it, today))) }
                        if (e.rollovers > 0) add(RuText.rollovers(e.rollovers))
                        // «выполнено вчера в 09:05»; у старых записей, где момента нет, — только день.
                        e.completedDay?.let { day ->
                            add(e.completedAt?.let { RuText.done(it, today, systemZone()) } ?: tr("выполнено {0}", RuText.relativeDay(day, today)))
                        }
                        if (e.entryStatus == TaskStatus.FAILED) add(tr("Не выполнено: закрыта, в списках задач не показывается"))
                    }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // История повторов — только периодической задаче; блок общий с телефоном. Комментарии принадлежат повтору: под каждым
            // прошедшим — записанное за него, в том числе за только что выполненный (карточка показывает уже следующий).
            val history = remember(entry?.id, data) {
                entry?.takeIf { it.schedule != null }?.let { e -> History.build(data.statEvents().filter { ev -> ev.entryId == e.id }) }
            }
            val past = if (com.sonnik.pin.engine.Feature.COMMENTS.on()) entry?.pastComments(entry.commentOccurrence).orEmpty() else emptyMap()
            if (entry?.schedule != null && (history != null || past.isNotEmpty())) {
                val alive = editable && !gone && com.sonnik.pin.engine.Feature.COMMENTS.on()
                HistoryBlock(
                    history ?: OccurrenceHistory(emptyList()),
                    today,
                    notes = past,
                    onNote = if (alive) {
                        { day -> commentAsk = CommentAsk(null, day) }
                    } else {
                        null
                    },
                    onRemove = if (alive) {
                        { day, index -> past[day]?.getOrNull(index)?.let(onDeleteComment) }
                    } else {
                        null
                    },
                )
            }
        }
        // «Выход» спрашивает о набранном: окно задачи отмечает себя, пока черновик отличается от исходного.
        val draftKey = remember(target) { Any() }
        DisposableEffect(draftKey) { onDispose { Drafts.forget(draftKey) } }
        SideEffect { if (draft() != settled) Drafts.set(draftKey) else Drafts.forget(draftKey) }
        FormNotice(notice)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        EditorFooter(
            target, entry, today,
            canSave = editable && !gone && pendingList == null && draft() != settled,
            markEnabled = editable && !gone,
            onPrint = {
                // Лист — о текущем повторе: его комментарии.
                onPrint(draft(), data.listsById[listId]?.name, entry?.let { Attachments.parse(it.attachments) } ?: emptyList(), entry?.shownComments() ?: emptyList())
            },
            onMark = ::mark, onDelete, onClose, onSave = ::save,
            askOverwrite = pendingSave != null,
            // «Да, записать»: набранное в окне становится записью; «Нет» — вопрос закрывается, окно остаётся открытым.
            onOverwrite = {
                val action = pendingSave
                pendingSave = null
                action?.invoke()
            },
            onKeepTheirs = { pendingSave = null },
        )
    }
}

@Composable
internal fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Кнопка с выпадающим списком вариантов; [enabled] = false — не нажимается (напоминание без времени задачи). */
@Composable
internal fun Choice(current: String, options: List<Pair<String, () -> Unit>>, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    Box {
        PinOutlinedButton(onClick = { open = true }, enabled = enabled) { Text("$current  ▾") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (label, pick) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { pick(); open = false })
            }
        }
    }
}

@Composable
internal fun EditorTags(tags: String, rankedTags: List<String>, changeTags: (String) -> Unit) {
    OutlinedTextField(
        tags, changeTags, label = { Text(tr("Теги через запятую")) },
        textStyle = fieldTextStyle, singleLine = true, modifier = Modifier.fillMaxWidth(),
        trailingIcon = { TagPickerButton(tags, rankedTags, changeTags) },
    )
    SelectedTags(tags, changeTags)
}

@Composable
private fun TagPickerButton(tags: String, rankedTags: List<String>, changeTags: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        PinTextButton(onClick = { open = true }) { Text(tr("Выбрать теги")) }
        if (open) {
            // DropdownMenu запрашивает высоту всех строк заранее. LazyColumn в TagChoices измеряет только видимые.
            Popup(
                popupPositionProvider = remember { BelowAnchor(0) },
                onDismissRequest = { open = false },
                properties = PopupProperties(focusable = true),
            ) {
                Surface(
                    modifier = Modifier.padding(8.dp).width(340.dp).heightIn(max = 440.dp),
                    shape = MenuDefaults.shape,
                    color = MenuDefaults.containerColor,
                    tonalElevation = MenuDefaults.TonalElevation,
                    shadowElevation = MenuDefaults.ShadowElevation,
                ) {
                    TagChoices(tags, rankedTags) {
                        changeTags(it)
                        open = false
                    }
                }
            }
        }
    }
}
