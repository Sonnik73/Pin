package com.sonnik.pin.ui

import androidx.compose.material.icons.filled.Edit
import androidx.compose.ui.text.style.TextOverflow
import com.sonnik.pin.engine.HelpTopic
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.text.input.KeyboardType
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.OccurrenceHistory
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.Reminders
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.Tags
import com.sonnik.pin.engine.tr
import java.time.ZoneId

private const val DAY_MILLIS = 24L * 60 * 60 * 1000

/**
 * Годы в календаре выбора даты: диапазон Material3 (1900–2100) расширен так, чтобы вместить год [day] — иначе календарь
 * падает на дате вне диапазона (такая приходит с быстрого добавления «через 999 месяцев» или с синхронизацией).
 * То же правило, что [pickerYears] для нескольких дней.
 */
internal fun pickerYearRange(day: Long): IntRange = pickerYears(day)

/**
 * Поля редактора в начале: черновик панели быстрой правки («Развернуть») или запись [entry] (null — новая задача на [newDay]).
 * Списка и людей, которых уже удалили, в полях не показываем — как раньше.
 */
internal fun startDraft(entry: EntryEntity?, draft: TaskDraft?, today: Long, newDay: Long, lists: List<com.sonnik.pin.data.ListEntity>, people: List<com.sonnik.pin.data.PersonEntity>): TaskDraft {
    fun TaskDraft.shown() = copy(
        listId = listId?.takeIf { id -> lists.any { it.id == id } },
        personIds = personIds.filter { id -> people.any { it.id == id } },
    )
    if (draft != null) return draft.shown()
    if (entry == null) return TaskDraft("", day = newDay)
    return TaskDraft.of(entry, today).shown()
}

/** Полноэкранный редактор задачи или плана. Клавиатура уменьшает область прокрутки, действия остаются над ней. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EntryEditorScaffold(
    title: String,
    help: HelpTopic,
    canSave: Boolean,
    onClose: () -> Unit,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?,
    fields: @Composable () -> Unit,
) {
    BackHandler(onBack = onClose)
    Scaffold(
        topBar = {
            EntryEditorBar(title, help, canSave, onClose, onSave, onDelete, closeIcon = true)
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            fields()
            Spacer(Modifier.height(32.dp))
        }
    }
}

/** В карточках человека и привычки оставляем место заголовку даже с крупным шрифтом. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailsBar(title: String, help: HelpTopic, onClose: () -> Unit, onEdit: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 312.dp * LocalDensity.current.fontScale
        TopAppBar(
            title = {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            },
            navigationIcon = {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад")) }
            },
            actions = {
                HelpButton(help)
                if (compact) {
                    IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, tr("Редактировать")) }
                } else {
                    PinTextButton(onClick = onEdit) { Text(tr("Редактировать")) }
                }
            },
        )
    }
}

/** В узкой панели оставляем место имени и показываем действие сохранения галочкой. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EntryEditorBar(
    title: String,
    help: HelpTopic,
    canSave: Boolean,
    onClose: () -> Unit,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?,
    closeIcon: Boolean = false,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 354.dp * LocalDensity.current.fontScale
        TopAppBar(
            title = {
                Text(title, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    style = if (compact) MaterialTheme.typography.titleMedium else LocalTextStyle.current)
            },
            navigationIcon = {
                IconButton(onClick = onClose) {
                    if (closeIcon) Icon(Icons.Filled.Close, tr("Закрыть"))
                    else Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад"))
                }
            },
            actions = {
                HelpButton(help)
                if (onDelete != null) {
                    IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, tr("Удалить")) }
                }
                if (compact) {
                    IconButton(onClick = onSave, enabled = canSave) { Icon(Icons.Filled.Check, tr("Сохранить")) }
                } else {
                    PinTextButton(onClick = onSave, enabled = canSave) { Text(tr("Сохранить")) }
                }
            },
        )
    }
}

/** Сохраняем вместе с полями и при повороте. Не дублируем историю версий и вложения в Bundle. */
@Composable
internal fun rememberEditorEntry(entry: EntryEntity?, draft: TaskDraft? = null): EntryEntity? =
    if (entry == null) null else rememberSaveable(entry.id) {
        draft?.opened ?: entry.copy(extra = null, attachments = null, comments = null, completedBody = null)
    }

/** Редактор задачи: [entry] = null — новая задача на [newDay]. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(
    entry: EntryEntity?,
    today: Long,
    newDay: Long = today,
    allTags: Collection<String> = emptyList(),
    lists: List<com.sonnik.pin.data.ListEntity> = emptyList(),
    /** Люди — выбор ответственного и поручение пунктов описания. */
    people: List<com.sonnik.pin.data.PersonEntity> = emptyList(),
    /** История повторов — для периодической задачи; null — не показывать. */
    history: OccurrenceHistory? = null,
    /** С чего начать поля: черновик панели быстрой правки («Развернуть») — набранное в ней не пропадает. */
    draft: TaskDraft? = null,
    onSave: (TaskDraft) -> Unit,
    onDelete: () -> Unit,
    /** Отметка без сохранения набранного — для вызовов, где черновика не бывает (снимки экрана). Приложение задаёт [onSaveAndToggle]. */
    onToggleDone: (Boolean) -> Unit = {},
    onClose: () -> Unit,
    /**
     * «Отметить выполненной» / «Вернуть в невыполненные»: сперва сохраняет набранное — иначе правки, сделанные в
     * редакторе, пропадали, — затем отметка по сохранённой записи. `TaskDraft` = null — поля не трогали, только отметка.
     */
    onSaveAndToggle: ((TaskDraft?, Boolean) -> Unit)? = null,
    /** «Фокус на задаче»: набранное сохраняется (null — не менялось), затем открывается экран фокуса. */
    onFocus: ((TaskDraft?) -> Unit)? = null,
    onAttach: ((android.net.Uri) -> Unit)? = null,
    onRemoveAttachment: (String) -> Unit = {},
    untimedMinutes: Int = Reminders.DEFAULT_UNTIMED_MINUTES,
) {
    val base = rememberEditorEntry(entry, draft)
    val start = startDraft(base, draft, today, newDay, lists, people)
    var title by rememberSaveable { mutableStateOf(start.title) }
    var body by rememberSaveable { mutableStateOf(start.body) }
    // У существующей серии показываем текущий срок. Начало серии сохраняется отдельно в forEditorSave.
    var day by rememberSaveable { mutableLongStateOf(if (draft == null) entry?.dueDay ?: start.day else start.day) }
    var repeat by rememberSaveable { mutableStateOf(if (draft != null) draft.repeat?.let(RepeatRule::format) else entry?.repeatRule) }
    var pickRepeat by rememberSaveable { mutableStateOf(false) }
    var time by rememberSaveable { mutableStateOf(start.timeMinutes) }
    // Напоминания строками: «Напомнить за 2 часа», «за день»… до пяти. «В срок» по умолчанию только при заданном времени.
    var editedReminders by rememberSaveable { mutableStateOf<List<Int>?>(null) }
    val reminders = editedReminders ?: start.remindersFor(time)
    var priority by rememberSaveable { mutableStateOf(start.priority) }
    var tags by rememberSaveable { mutableStateOf(start.tags.joinToString(", ")) }
    var listId by rememberSaveable { mutableStateOf(start.listId) }
    // Ответственные — id через запятую строкой, как теги: их может быть несколько.
    var responsible by rememberSaveable { mutableStateOf(start.personIds.joinToString(",")) }
    val responsibleIds = responsible.split(',').filter(String::isNotBlank)
    var pickPerson by rememberSaveable { mutableStateOf(false) }
    var pickDate by rememberSaveable { mutableStateOf(false) }
    var pickTime by rememberSaveable { mutableStateOf(false) }
    // Какую строку напоминания правим (-1 — никакую).
    var pickAdvance by rememberSaveable { mutableIntStateOf(-1) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    // Название стёрли, а «Отметить выполненной» просит сохранить остальное: показать, что мешает.
    var titleProblem by rememberSaveable { mutableStateOf(false) }
    // Ответственный и поручение пунктов — пока включены «Люди».
    val who = if (com.sonnik.pin.engine.Feature.PEOPLE.on()) people else emptyList()

    val canSave = title.isNotBlank()
    fun draft(): TaskDraft =
        TaskDraft(title, body, day, time, priority, Tags.parse(tags), RepeatRule.parse(repeat), listId = listId, personIds = responsibleIds, reminders = reminders, opened = base)
    // Запись, какой её открыли: черновик совпадает с ней — сохранять нечего (remindBefore — производное от reminders).
    val opened = base?.let { TaskDraft.of(it, today).copy(day = it.dueDay ?: start.day, remindBefore = 0, opened = base) }

    /** Набранное или null, если поля не трогали: тогда запись не правится — снятие отметки вернёт галочки выполненного повтора. */
    fun changedDraft(): TaskDraft? {
        val d = draft()
        return if (opened == null || d != opened) d else null
    }

    /** Черновик нельзя сохранить из-за пустого названия — показать это; false — дальше идти нельзя. */
    fun savesCleanly(): Boolean {
        if (changedDraft() == null || canSave) return true
        titleProblem = true
        return false
    }

    val confirmDate = dateConfirmation(base, today)
    fun save() {
        if (!canSave) return
        confirmDate(draft()) { onSave(it); onClose() }
    }

    /** «Отметить выполненной» / «Вернуть в невыполненные»: сперва сохраняет набранное, затем отметка. */
    fun markDone(done: Boolean) {
        if (!savesCleanly()) return
        val saveAndToggle = onSaveAndToggle
        fun finish(value: TaskDraft?) {
            if (saveAndToggle != null) saveAndToggle(value, done) else onToggleDone(done)
            onClose()
        }
        val value = changedDraft()
        if (value != null) confirmDate(value, ::finish) else finish(value)
    }

    /** «Фокус на задаче»: набранное сохраняется, иначе правки, сделанные в редакторе, пропали бы вместе с ним. */
    fun startFocus() {
        if (!savesCleanly()) return
        val value = changedDraft()
        if (value != null) confirmDate(value) { onFocus?.invoke(it) } else onFocus?.invoke(null)
    }

    // Комментарии: раздел под описанием — текущий повтор; «История повторов» — заметки к прошедшим. Диалог один на экран.
    val commentsOn = com.sonnik.pin.engine.Feature.COMMENTS.on()
    val commentActions = LocalComments.current.takeIf { commentsOn }
    val commentAsk = rememberCommentAsk()
    commentAsk.Dialog(today) { text, item, of -> entry?.let { commentActions?.add(it, text, item, of) } }

    EntryEditorScaffold(
        help = HelpTopic.TASK,
        title = if (entry == null) tr("Новая задача") else tr("Задача"),
        canSave = canSave,
        onClose = onClose,
        onSave = ::save,
        onDelete = if (entry == null) null else ({ confirmDelete = true }),
    ) {
        OutlinedTextField(
            value = title,
            onValueChange = { title = it; titleProblem = false },
            label = { Text(tr("Что сделать")) },
            isError = titleProblem && !canSave,
            supportingText = if (titleProblem && !canSave) {
                { Text(tr("Напишите, что сделать, — иначе набранное негде сохранить")) }
            } else {
                null
            },
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Label(if (repeat != null && entry?.rule == null) tr("Повторять, начиная с") else tr("Когда"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PinFilterChip(selected = day == today, onClick = { day = today }, label = { Text(tr("Сегодня")) })
                PinFilterChip(selected = day == today + 1, onClick = { day = today + 1 }, label = { Text(tr("Завтра")) })
                PinAssistChip(
                    onClick = { pickDate = true },
                    label = { Text(if (day == today || day == today + 1) tr("Другой день…") else RuText.relativeDayWithDate(day, today)) },
                )
                PinAssistChip(
                    onClick = { pickTime = true },
                    label = { Text(time?.let { tr("в {0}", RuText.time(it)) } ?: tr("Без времени")) },
                )
                PinAssistChip(
                    onClick = { pickRepeat = true },
                    label = { Text(RepeatRule.parse(repeat)?.let { "↻ " + RepeatRule.describe(it) } ?: tr("Не повторять")) },
                )
            }
        }

        RemindersSection(
            reminders = reminders,
            untimedMinutes = untimedMinutes.takeIf { time == null },
            onEdit = { pickAdvance = it },
            onRemove = { i -> editedReminders = reminders.filterIndexed { j, _ -> j != i } },
            onAdd = { pickAdvance = reminders.size },
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Label(tr("Приоритет"))
            val options = listOf(Priority.LOW to tr("Низкий"), Priority.NORMAL to tr("Обычный"), Priority.HIGH to tr("Важный"))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                options.forEachIndexed { i, (p, label) ->
                    SegmentedButton(
                        selected = priority == p,
                        onClick = { priority = p },
                        shape = segmentShape(i, options.size),
                    ) { Text(label) }
                }
            }
        }

        ListPicker(lists, listId, { listId = it }, Modifier.fillMaxWidth())

        if (who.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Label(if (responsibleIds.size > 1) tr("Ответственные") else tr("Ответственный"))
                val names = Assignments.namesOf(responsibleIds, who)
                PinAssistChip(
                    onClick = { pickPerson = true },
                    label = { Text(if (names.isEmpty()) tr("Не задан") else "👤 ${names.joinToString(", ")}") },
                )
            }
        }

        if (com.sonnik.pin.engine.Feature.TAGS.on()) TagField(tags, { tags = it }, allTags, Modifier.fillMaxWidth())

        if (com.sonnik.pin.engine.Feature.ATTACHMENTS.on()) AttachmentsSection(
            list = com.sonnik.pin.engine.Attachments.parse(entry?.attachments),
            onAdd = if (entry != null) onAttach else null,
            onOpen = LocalOpenAttachment.current,
            onRemove = { onRemoveAttachment(it.id) },
            modifier = Modifier.fillMaxWidth(),
        )

        entry?.let { DocumentLinks("tasks/" + it.id) }
        MarkdownField(body = body, onChange = { body = it }, people = who, listButtonsInPreview = true)

        // Комментарии — задача и её подпункты; у плана и прочих записей их нет.
        if (entry == null || entry.entryType == EntryType.ONE_TIME || entry.entryType == EntryType.RECURRING) {
            if (commentsOn) CommentsSection(entry, today, ask = commentAsk)
        }

        if (entry != null) {
            val originalDay = entry.originalDay
            val info = buildList {
                if (originalDay != null && originalDay != entry.dueDay) add(tr("изначально на {0}", RuText.relativeDay(originalDay, today)))
                if (entry.rollovers > 0) add(RuText.rollovers(entry.rollovers))
                // «выполнено вчера в 09:05»; у старых записей, где момента нет, — только день.
                entry.completedDay?.let { day ->
                    add(entry.completedAt?.let { RuText.done(it, today, ZoneId.systemDefault()) } ?: tr("выполнено {0}", RuText.relativeDay(day, today)))
                }
                if (entry.entryStatus == TaskStatus.FAILED) add(tr("не выполнено: закрыта, в списках задач не показывается"))
            }
            if (info.isNotEmpty()) {
                Text(
                    info.joinToString(" · ").replaceFirstChar { it.uppercaseChar() },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Комментарии принадлежат повтору: под каждым прошедшим — записанное за него, в том числе за только что
            // выполненный (строка задачи показывает уже следующий). Дни с комментариями, о которых журнал не знает, — тоже.
            val past = if (commentsOn) entry.pastComments(entry.commentOccurrence) else emptyMap()
            if (entry.rule != null && (history != null || past.isNotEmpty())) {
                HistoryBlock(
                    history ?: OccurrenceHistory(emptyList()),
                    today,
                    notes = past,
                    onNote = commentActions?.let { { day -> commentAsk.request(null, day) } },
                    onRemove = commentActions?.let { actions ->
                        { day, index -> past[day]?.getOrNull(index)?.let { actions.delete(entry, it) } }
                    },
                )
            }
            val done = entry.entryStatus == TaskStatus.DONE
            if (!done && onFocus != null && com.sonnik.pin.engine.Feature.FOCUS.on()) {
                PinTextButton(onClick = ::startFocus) { Text(tr("⏱ Фокус на задаче — 25 минут")) }
            }
            // Без дня задачу правила закрыть не могут: кнопка «Отметить выполненной» у неё не показывается —
            // иначе редактор закрылся бы, задача осталась открытой, а плашка «Выполнено» всё равно встала бы.
            if (done || entry.dueDay != null) {
                PinTextButton(onClick = { markDone(!done) }) {
                    Text(if (done) tr("Вернуть в невыполненные") else tr("Отметить выполненной"))
                }
            }
        }
    }

    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = day * DAY_MILLIS, yearRange = pickerYearRange(day))
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                PinTextButton(onClick = {
                    state.selectedDateMillis?.let { day = Math.floorDiv(it, DAY_MILLIS) }
                    pickDate = false
                }) { Text(tr("Готово")) }
            },
            dismissButton = { PinTextButton(onClick = { pickDate = false }) { Text(tr("Отмена")) } },
        ) {
            // Окно диалога — отдельное представление: локаль языка интерфейса в него не доходит из корня.
            UiLanguage { PlannerDatePicker(state = state, showModeToggle = false) }
        }
    }

    if (pickTime) {
        val initial = time ?: (9 * 60)
        val state = rememberTimePickerState(initialHour = initial / 60, initialMinute = initial % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            title = { Text(tr("Время")) },
            text = { TimePicker(state = state) },
            confirmButton = {
                PinTextButton(onClick = { time = state.hour * 60 + state.minute; pickTime = false }) { Text(tr("Готово")) }
            },
            dismissButton = {
                PinTextButton(onClick = { time = null; pickTime = false }) { Text(tr("Без времени")) }
            },
        )
    }

    if (pickAdvance in 0..reminders.size) {
        val index = pickAdvance
        // Новая строка появляется только после выбора. Отмена не включает напоминания.
        AdvanceDialog(
            reminders.getOrNull(index) ?: Reminders.nextOption(reminders, time != null),
            onPick = { m ->
                val updated = if (index == reminders.size) reminders + m
                    else reminders.mapIndexed { j, v -> if (j == index) m else v }
                editedReminders = updated.distinct()
                pickAdvance = -1
            },
            onDismiss = { pickAdvance = -1 },
        )
    }

    if (pickRepeat) {
        RepeatDialog(
            current = RepeatRule.parse(repeat),
            day = day,
            onPick = { repeat = it?.let(RepeatRule::format); pickRepeat = false },
            onDismiss = { pickRepeat = false },
        )
    }

    if (pickPerson) {
        PeoplePickerDialog(
            people = who,
            title = tr("Ответственные"),
            selected = responsibleIds.toSet(),
            onChange = { responsible = it.joinToString(",") },
            none = tr("Без ответственных"),
            onDismiss = { pickPerson = false },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(tr("Удалить задачу?")) },
            text = { Text(tr("«{0}» исчезнет из списка. История выполнений в статистике сохранится.", entry?.title)) },
            confirmButton = {
                PinTextButton(onClick = { confirmDelete = false; onDelete(); onClose() }) { Text(tr("Удалить")) }
            },
            dismissButton = { PinTextButton(onClick = { confirmDelete = false }) { Text(tr("Отмена")) } },
        )
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** «Напомнить заранее»: готовые варианты или своё время — дни, часы, минуты. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdvanceDialog(current: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val presets = Reminders.ADVANCE_OPTIONS + listOf(2 * 60, 3 * 60, 24 * 60, 3 * 24 * 60)
    var custom by rememberSaveable { mutableStateOf(current !in presets) }
    var days by rememberSaveable { mutableStateOf((current / (24 * 60)).takeIf { it > 0 }?.toString() ?: "") }
    var hours by rememberSaveable { mutableStateOf((current % (24 * 60) / 60).takeIf { it > 0 }?.toString() ?: "") }
    var minutes by rememberSaveable { mutableStateOf((current % 60).takeIf { it > 0 }?.toString() ?: "") }
    fun num(s: String) = s.filter(Char::isDigit).take(3).toIntOrNull() ?: 0
    val total = (num(days) * 24 * 60 + num(hours) * 60 + num(minutes)).coerceAtMost(Reminders.MAX_ADVANCE)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { HelpTitle(tr("Напомнить"), HelpTopic.REMINDERS) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.forEach { m ->
                        PinFilterChip(selected = !custom && m == current, onClick = { onPick(m) }, label = { Text(Reminders.describeAdvance(m)) })
                    }
                    PinFilterChip(selected = custom, onClick = { custom = true }, label = { Text(tr("Своё…")) })
                }
                if (custom) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(Triple(tr("дн"), days) { v: String -> days = v }, Triple(tr("ч"), hours) { v: String -> hours = v }, Triple(tr("мин"), minutes) { v: String -> minutes = v })
                            .forEach { (label, value, set) ->
                                OutlinedTextField(
                                    value = value,
                                    onValueChange = { set(it.filter(Char::isDigit).take(3)) },
                                    label = { Text(label) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                    }
                    Text(
                        // Без предлога: по-английски у describeAdvance приставки нет («15 minutes before»), а фраза — «15 minutes in advance».
                        if (total == 0) tr("Укажите, за сколько напомнить") else tr("{0} до срока", Reminders.advanceText(total)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (custom) PinTextButton(onClick = { onPick(total) }, enabled = total > 0) { Text(tr("Готово")) }
        },
        dismissButton = { PinTextButton(onClick = onDismiss) { Text(tr("Отмена")) } },
    )
}

/** Время отсчёта показываем и до выбора первого напоминания. */
@Composable
private fun RemindersSection(
    reminders: List<Int>,
    untimedMinutes: Int?,
    onEdit: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onAdd: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Label(tr("Напоминания"))
        if (untimedMinutes != null) {
            Text(
                tr("Отсчёт от {0}. Время можно изменить в настройках.", RuText.time(untimedMinutes)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        reminders.forEachIndexed { i, minutes ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                PinTextButton(onClick = { onEdit(i) }, modifier = Modifier.weight(1f)) {
                    Text(
                        "🔔 " + reminderLine(minutes),
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                IconButton(onClick = { onRemove(i) }) {
                    Icon(Icons.Filled.Close, contentDescription = tr("Убрать напоминание"))
                }
            }
        }
        if (reminders.size < Reminders.MAX_REMINDERS) {
            PinTextButton(onClick = onAdd) { Text(tr("+ Добавить напоминание")) }
        }
    }
}

/** «Напомнить за 2 часа», «Напомнить в срок». */
internal fun reminderLine(minutes: Int): String = tr("Напомнить {0}", Reminders.describeAdvance(minutes))
