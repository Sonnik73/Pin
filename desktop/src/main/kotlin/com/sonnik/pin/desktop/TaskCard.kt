package com.sonnik.pin.desktop

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.sonnik.pin.ui.LocalRowHold
import com.sonnik.pin.ui.LocalPlanner
import com.sonnik.pin.ui.CompletionTick
import com.sonnik.pin.ui.TaskTitle
import com.sonnik.pin.ui.ROW_HOLD_MS
import androidx.compose.runtime.LaunchedEffect
import com.sonnik.pin.ui.primaryInk
import com.sonnik.pin.ui.PinButton
import com.sonnik.pin.ui.PinOutlinedButton
import com.sonnik.pin.ui.chipShape
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.ui.LocalStyle
import com.sonnik.pin.ui.cardRadius
import com.sonnik.pin.ui.priorityBorder
import com.sonnik.pin.ui.showPriority
import com.sonnik.pin.ui.TodayPart
import androidx.compose.ui.text.font.FontWeight
import com.sonnik.pin.ui.softCard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import com.sonnik.pin.ui.doneColors
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.EntryList
import com.sonnik.pin.data.bodyFor
import com.sonnik.pin.data.doneLabel
import com.sonnik.pin.data.isCompletedOccurrence
import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.Attachments
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Feature
import com.sonnik.pin.engine.ListColor
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskSnapshot
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.tr
import java.awt.Desktop
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------- Строка задачи ----------

/** Строка сведений о задаче (список, день, время, важность, переносы, повтор, теги); [open] — что открывает щелчок — у списка и тега. */
private class Meta(val text: String, val color: Color? = null, val open: (() -> Unit)? = null)

/** Что переспрашивают в строке задачи: действие из меню, после которого нет пути назад. Тексты — геттеры: язык меняется при работающей программе. */
internal enum class TaskConfirm {
    DELETE,
    FAIL,
    ;

    val title: String
        get() = when (this) {
            DELETE -> tr("Удалить задачу?")
            FAIL -> tr("Не получилось выполнить?")
        }

    val text: String
        get() = when (this) {
            DELETE -> tr("Задача с описанием удаляется. Отмены нет — восстановить её будет нельзя.")
            FAIL -> tr("Задача закроется и уйдёт из списков задач; у периодической закрывается только сегодняшний повтор. Вернуть её можно в поиске — «↺ Вернуть в работу».")
        }

    val yes: String
        get() = when (this) {
            DELETE -> tr("Да, удалить")
            FAIL -> tr("Да, не получилось")
        }
}

/** [startExpanded] — раскрыть описание сразу: в списке человека чужая задача показывается с его пунктами. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskCard(
    task: TaskSnapshot,
    entry: EntryEntity,
    data: PinData,
    today: Long,
    showDay: Boolean = false,
    canToggle: Boolean = true,
    startExpanded: Boolean = false,
    /** [false] — в меню строки нет «⏱ Фокус по задаче» (окно списка задач человека). */
    focusMenu: Boolean = true,
    /** Дополнительные сведения в строке — после дня, времени и повтора, перед тегами (поиск: «выполнено вчера»). */
    notes: List<String> = emptyList(),
    /** Звёздочка важности в конце строки — только в списке квадранта матрицы: [Boolean] — важна ли задача сейчас; переносит её в другое поле, как звёздочка в самом поле. */
    importance: Boolean? = null,
    part: TodayPart? = null,
) {
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val done = task.status == TaskStatus.DONE
    val hold = LocalRowHold.current.takeIf { LocalPlanner.current.motion }
    var completing by remember(task.id, task) { mutableStateOf(false) }
    LaunchedEffect(completing) {
        if (completing) {
            kotlinx.coroutines.delay(ROW_HOLD_MS)
            completing = false
        }
    }
    val checked = done || completing
    // Без дня задачу правила закрыть не могут (не с чего снять снимок выполнения): у такой строки кружок не нажимается —
    // только открыть и перенести на день.
    val checkable = done || entry.dueDay != null
    // Сохраняемое: карточка в ленивом списке, уйдя за край экрана, разбирается — раскрытое описание сворачивалось, когда её прокручивали обратно.
    var expanded by rememberSaveable(entry.id) { mutableStateOf(startExpanded) }
    val list = entry.listId?.takeIf { Feature.LISTS.on() }?.let(data.listsById::get)
    val stripe = list?.let { listColor(it.color) } ?: Color.Transparent
    // «Удалить» и «Не получилось» из меню — с вопросом: после них нет пути назад, а плашек отмены в Windows-версии нет.
    var confirm by remember(entry.id) { mutableStateOf<TaskConfirm?>(null) }
    // Комментарий, который просят: к подпункту описания («💬» у пункта) или к задаче целиком.
    var commentAsk by remember(entry.id) { mutableStateOf<CommentAsk?>(null) }
    // Запись в памяти могла отстать от ночного переноса (файл давно не перечитан): показываем её на сегодняшнем повторе.
    val shown = remember(entry, today) { Edits.rolled(entry, today) }
    // Комментарии принадлежат повтору: строка закрытого отметкой повтора показывает записи этого повтора, остальные —
    // текущего (новый повтор периодической задачи начинается без них).
    val completed = shown.isCompletedOccurrence(task)
    val comments = if (Feature.COMMENTS.on()) shown.rowComments(task) else emptyList()
    // Выполненный повтор периодической задачи — описание на момент отметки; в записи уже чистый список следующего, его не трогаем.
    val body = shown.bodyFor(task)
    val moves = com.sonnik.pin.ui.rememberMovePrompt(entry.id)
    fun move(day: Long, minute: Int?) {
        moves.ask(shown, day, minute ?: shown.timeMinutes) { reason -> actions.reschedule(shown, day, minute, reason) }
    }
    val quick = actions.duplicate?.takeIf { canToggle }?.let { duplicate ->
        com.sonnik.pin.ui.QuickActions(duplicate) { _, day, minute -> move(day, minute) }
    }
    val menu = taskMenu(entry, done, today, actions, focusMenu, canToggle, { move(it, null) }) { confirm = it } +
        com.sonnik.pin.ui.quickMenu(entry, today, done, quick, body)
    // Строка «только посмотреть» (будущий повтор в дне) не правит запись и галочками в описании: они меняли бы текущий повтор.
    val locked = completed || !canToggle
    androidx.compose.foundation.ContextMenuArea(items = { menu.map { (label, act) -> androidx.compose.foundation.ContextMenuItem(label, act) } }) {
    val spacing = when {
        Appearance.planner.compact -> 5.dp
        part != null -> 8.dp
        else -> 12.dp
    }
    val shape = part?.shape(LocalStyle.current.cardRadius(16)) ?: RoundedCornerShape(LocalStyle.current.cardRadius(16))
    // На «Сегодня» общая рамка охватывает и ручку сортировки слева от карточки.
    val frame = if (part == null) {
        Modifier.priorityBorder(task.showPriority(canToggle, entry.dueDay == null), shape).softCard(16.dp)
    } else Modifier
    Surface(
        shape = shape,
        color = if (part != null && LocalStyle.current == PinStyle.NOTEBOOK) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().then(frame).clip(shape).clickable { actions.open(entry) },
    ) {
        // Полоса списка — вдоль левого края на всю высоту карточки. Высоту задаёт само содержимое, а не прикидка
        // «минимальной высоты» ряда: при прикидке каждая метка считается не шире одного слова, строка меток с несколькими
        // ответственными не переносилась, и «описание» со второй строки обрезалось.
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (part != null) Modifier else Modifier.drawBehind { drawRect(stripe, size = Size(4.dp.toPx(), size.height)) })
                .padding(start = 18.dp, end = 16.dp, top = spacing, bottom = spacing),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusMark(checked, if (canToggle && checkable) ({
                    if (!completing) {
                        if (!done && hold != null) {
                            completing = true
                            hold()
                        }
                        actions.toggle(entry, !done)
                    }
                }) else null,
                    important = part != null && task.priority == Priority.HIGH, label = data.titleOf(entry))
                Spacer(Modifier.width(14.dp))
                TaskTitle(
                    data.titleOf(entry), checked,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (part != null && !done) {
                        if (LocalStyle.current.illustrated) FontWeight.SemiBold else FontWeight.Medium
                    } else null,
                    modifier = Modifier.weight(1f),
                )
                // Звёздочка важности — в списке квадранта матрицы: та же, что в самом поле, переносит задачу между полями.
                if (importance != null) {
                    Text(
                        if (importance) "★" else "☆",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primaryInk,
                        modifier = Modifier.clip(chipShape()).clickable { actions.setImportant(entry, !importance) }.padding(horizontal = 8.dp),
                    )
                }
                if (menu.isNotEmpty()) MoreMenu(menu)
            }
            // Тег и список в карточке ведут своими задачами строками «Сегодня» (окно списка); остальное в строке сведений — только текст.
            val hacker = LocalStyle.current == PinStyle.HACKER
            val clock = task.timeMinutes?.let { Meta(RuText.time(it), if (hacker) MaterialTheme.colorScheme.primary else null) }
            val meta = buildList<Meta> {
                val listLabel = list?.let { Meta("● " + it.name, listColor(it.color)) { actions.openEntryList(EntryList(EntryList.Kind.LIST, it.id)) } }
                if (part == null && listLabel != null) add(listLabel)
                // День — только у записи с днём: у снимка записи без дня день нулевой (1970 год).
                if (showDay && entry.dueDay != null) add(Meta(RuText.relativeDayWithDate(task.currentDay, today)))
                clock?.let { add(it) }
                if (part != null && listLabel != null) add(listLabel)
                // Когда выполнена: «выполнено сегодня в 14:32»; у старых записей, где момента нет, — только день.
                entry.doneLabel(task, today, systemZone())?.let { add(Meta(it)) }
                if (task.priority == Priority.HIGH && !done) add(Meta(tr("важно"), MaterialTheme.colorScheme.primary))
                if (task.rollovers > 0) add(Meta(RuText.rollovers(task.rollovers), MaterialTheme.colorScheme.tertiary))
                if (entry.entryType == EntryType.RECURRING) entry.rule?.let { add(Meta("↻ " + RepeatRule.describe(it))) }
                notes.forEach { add(Meta(it)) }
                if (com.sonnik.pin.engine.Feature.TAGS.on()) entry.tagList.forEach { tag -> add(Meta("#$tag") { actions.openEntryList(EntryList(EntryList.Kind.TAG, tag)) }) }
            }
            val attachments = if (Feature.ATTACHMENTS.on()) Attachments.parse(entry.attachments) else emptyList()
            // Ответственные — по метке на каждого; щелчок открывает его карточку. «Люди» выключены или человек удалён — метки нет.
            val responsible = if (Feature.PEOPLE.on()) entry.personIdList.mapNotNull { id -> data.people.firstOrNull { it.id == id && !it.deleted } } else emptyList()
            if (meta.isNotEmpty() || body.isNotBlank() || attachments.isNotEmpty() || responsible.isNotEmpty() || comments.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                FlowRow(
                    Modifier.padding(start = 34.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    meta.forEach { m ->
                        Text(
                            m.text,
                            fontFamily = if (hacker && m === clock) androidx.compose.ui.text.font.FontFamily.Monospace else null,
                            style = MaterialTheme.typography.labelLarge,
                            color = m.color ?: MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = m.open?.let { open -> Modifier.clickable(onClick = open) } ?: Modifier,
                        )
                    }
                    responsible.forEach { p -> Chip("👤 " + p.name) { actions.openPerson(p.id) } }
                    if (body.isNotBlank()) {
                        val (checked, total) = Markdown.checklist(body)
                        Chip((if (expanded) "▾ " else "▸ ") + if (total > 0) tr("пункты {0}/{1}", checked, total) else tr("описание")) { expanded = !expanded }
                    }
                    // Сколько у задачи комментариев: тем же раскрытием, что описание (стрелка — у первого из них).
                    if (comments.isNotEmpty()) {
                        Chip((if (body.isBlank()) (if (expanded) "▾ " else "▸ ") else "") + "💬 ${comments.size}") { expanded = !expanded }
                    }
                    // Копия вложения пишется и программа запускаются в фоне: окно не ждёт диска, а неудача — сообщением.
                    attachments.forEach { a -> Chip("📎 " + a.name) { openAttachment(scope, data, a, onError = { Notifier.show(tr("Вложение не открылось"), it) }) } }
                }
            }
            if (part == null || expanded) com.sonnik.pin.ui.ChecklistProgress(body)
            if (expanded && body.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Box(Modifier.padding(start = 34.dp)) {
                    // Строка «только посмотреть» не правит запись и комментариями к пункту: они относились бы к текущему повтору, а не к показанному.
                    MarkdownText(
                        body,
                        onToggleTask = if (locked) null else ({ line -> actions.setBody(entry, Markdown.toggleTask(body, line)) }),
                        onComment = if (locked || !Feature.COMMENTS.on()) null else ({ line -> commentAsk = CommentAsk(Markdown.itemText(body, line)) }),
                        today = today,
                    )
                }
            }
            // Комментарии — под описанием; добавление и удаление — из этого же места. Строка «только посмотреть» их не правит;
            // у закрытого отметкой повтора новый комментарий — к нему, а не к следующему.
            if (expanded && comments.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                CommentsBlock(
                    shown, today,
                    onAdd = if (canToggle) ({ commentAsk = CommentAsk(null, if (completed) task.currentDay else null) }) else null,
                    onRemove = if (canToggle) ({ actions.deleteComment(entry, it) }) else null,
                    modifier = Modifier.padding(start = 34.dp),
                    list = comments,
                )
            }
        }
    }
    }
    confirm?.let { kind ->
        EditDialog(kind.title, 240, onClose = { confirm = null }) {
            DialogBody(
                buttons = {
                    Spacer(Modifier.weight(1f))
                    PinOutlinedButton(onClick = { confirm = null }) { Text(tr("Отмена")) }
                    // Опасное действие — красной кнопкой: красный текст на обычной заливке не читался бы (основной цвет темы тоже красный).
                    PinButton(
                        onClick = {
                            confirm = null
                            if (kind == TaskConfirm.DELETE) actions.delete(entry) else actions.fail(entry)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                    ) { Text(kind.yes) }
                },
            ) {
                Text(data.titleOf(entry), style = MaterialTheme.typography.titleMedium)
                Text(kind.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    commentAsk?.let { ask ->
        CommentDialog(
            ask, today,
            // День повтора не назван — комментарий относится к текущему (правило возьмёт его у записи на сегодня).
            onSend = { text, item, of -> commentAsk = null; actions.addComment(entry, text, item, of) },
            onClose = { commentAsk = null },
        )
    }
}

/**
 * Действия с задачей: правый щелчок по карточке или кнопка «⋯». [focusMenu] — есть ли «⏱ Фокус по задаче» (в окне списка задач
 * человека его нет). [canToggle] = false — строка «только посмотреть» (будущий повтор в дне, выполненный повтор в прошедшем дне):
 * пунктов, меняющих запись, нет — они действовали бы на текущий повтор, а не на показанный; остаются «Открыть», фокус и печать.
 * [confirm] — переспросить необратимое («Не получилось», «Удалить»); null — выполнять сразу (снимки, списки без вопроса).
 */
internal fun taskMenu(
    entry: EntryEntity,
    done: Boolean,
    today: Long,
    actions: Actions,
    focusMenu: Boolean = true,
    canToggle: Boolean = true,
    move: (Long) -> Unit = {},
    confirm: ((TaskConfirm) -> Unit)? = null,
): List<Pair<String, () -> Unit>> {
    if (entry.entryType != EntryType.ONE_TIME && entry.entryType != EntryType.RECURRING) return emptyList()
    return buildList {
        add(tr("Открыть задачу") to { actions.open(entry) })
        if (canToggle) {
            // Без дня отметить нельзя: у правил нет дня, к которому отнести выполнение.
            if (done || entry.dueDay != null) add((if (done) tr("Вернуть в работу") else tr("Выполнено")) to { actions.toggle(entry, !done) })
            if (!done) {
                add(tr("На сегодня") to { move(today) })
                add(tr("На завтра") to { move(today + 1) })
                add(tr("Через неделю") to { move(today + 7) })
                // «Не получилось» — только у задачи на сегодня или раньше: у будущей ещё не было попытки.
                if ((entry.dueDay ?: Long.MAX_VALUE) <= today) {
                    add(tr("Не получилось выполнить") to { if (confirm != null) confirm(TaskConfirm.FAIL) else actions.fail(entry) })
                }
                if (Feature.FOCUS.on() && focusMenu) add(tr("⏱ Фокус по задаче") to { actions.focus(entry) })
                if (entry.schedule != null) add(tr("Пропустить этот повтор") to { actions.skip(entry) })
                else add(tr("В планы «когда-нибудь»") to { actions.toPlans(entry) })
            }
            if (Feature.PRINT.on()) add(tr("Печать…") to { actions.print(entry) })
            add(tr("Удалить") to { if (confirm != null) confirm(TaskConfirm.DELETE) else actions.delete(entry) })
        } else {
            if (!done && Feature.FOCUS.on() && focusMenu) add(tr("⏱ Фокус по задаче") to { actions.focus(entry) })
            if (Feature.PRINT.on()) add(tr("Печать…") to { actions.print(entry) })
        }
    }
}

@Composable
internal fun MoreMenu(items: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        Text(
            "⋯",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.clip(chipShape()).clickable { open = true }.padding(horizontal = 8.dp, vertical = 2.dp),
        )
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEach { (label, act) ->
                androidx.compose.material3.DropdownMenuItem(text = { Text(label) }, onClick = { open = false; act() })
            }
        }
    }
}

/** [spot] — защита от второго щелчка двойного ([ToggleSpot]); своя нужна только тесту — с его часами. */
@Composable
internal fun StatusMark(done: Boolean, onClick: (() -> Unit)?, spot: ToggleSpot = toggleSpot, important: Boolean = false, label: String? = null) {
    // Выполненное — зелёным (успех), красный акцент оставлен важному.
    val (fill, mark) = doneColors(MaterialTheme.colorScheme.background.luminance() < 0.5f)
    // Точка нажатия в окне: после щелчка строка уходит, и на её месте встаёт соседняя — второй щелчок двойного узнают по месту.
    var origin by remember { mutableStateOf(Offset.Zero) }
    var press by remember { mutableStateOf(Offset.Zero) }
    val radius = with(LocalDensity.current) { 12.dp.toPx() }
    Box(
        Modifier.size(20.dp).clip(RoundedCornerShape(5.dp))
            .then(
                if (onClick != null) Modifier
                    .semantics { if (label != null) contentDescription = label }
                    .onGloballyPositioned { origin = it.positionInWindow() }
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) press = awaitFirstDown(requireUnconsumed = false).position } }
                    .toggleable(done, role = Role.Checkbox) { if (spot.admit(origin.x + press.x, origin.y + press.y, radius)) onClick() }
                else Modifier,
            )
            .then(if (done) Modifier.background(fill) else Modifier.border(2.dp, if (important) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, RoundedCornerShape(5.dp))),
        contentAlignment = Alignment.Center,
    ) {
        CompletionTick(done, mark)
    }
}

@Composable
internal fun Chip(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primaryInk,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .widthIn(max = 280.dp)
            .clip(chipShape())
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 2.dp),
    )
}

/** Цвет списка: в тёмной теме — светлый вариант, как на телефоне. */
@Composable
internal fun listColor(name: String): Color =
    ListColor.parse(name).let { Color(if (MaterialTheme.colorScheme.background.luminance() < 0.5f) it.dark else it.light) }

/** Вложения, которые сейчас копируются или открываются (id вложения): повторный щелчок по чипу не запускает вторую копию. */
private val openingAttachments = ConcurrentHashMap.newKeySet<String>()

/**
 * Открыть вложение программой Windows по умолчанию: файл копируется во временную папку. Копия пишется и программа
 * запускаются в фоне ([scope]) — окно не ждёт диска и сопоставленной программы; неудача — сообщением [onError]
 * (байтов вложения нет в Pin.zip, не записалась копия, не запускается программа). Раньше копия до 10 МБ писалась
 * в главном потоке, а ошибка записи оставалась необработанным исключением в обработчике щелчка.
 */
internal fun openAttachment(scope: CoroutineScope, data: PinData, a: Attachment, onError: (String) -> Unit) {
    val bytes = data.blob(a)
    if (bytes == null) {
        onError(tr("Файл «{0}» не найден в Pin.zip — возможно, вложение не дошло с другого устройства.", a.name))
        return
    }
    if (!openingAttachments.add(a.id)) return
    scope.launch {
        try {
            val problem = withContext(Dispatchers.IO) { openAttachmentFile(a, bytes) }
            if (problem != null) onError(problem)
        } finally {
            openingAttachments.remove(a.id)
        }
    }
}

/** Копия вложения на диске и её запуск программой по умолчанию; null — открыто, иначе текст для пользователя. */
internal fun openAttachmentFile(a: Attachment, bytes: ByteArray, root: File = AttachmentCache.dir(), now: Long = System.currentTimeMillis()): String? {
    AttachmentCache.cleanOld(root, now)
    val file = try {
        AttachmentCache.copy(a, bytes, root, now)
    } catch (e: java.io.IOException) {
        return tr("Не удалось сохранить копию «{0}» во временную папку ({1}).", a.name, e.message ?: tr("нет доступа к папке"))
    }
    return try {
        if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) unsupported(a, file)
        else Desktop.getDesktop().open(file).let { null }
    } catch (e: Exception) {
        // Нет сопоставленной программы, файл занят, антивирус не пустил: копия на месте — называем её путь.
        unsupported(a, file)
    }
}

private fun unsupported(a: Attachment, file: File): String =
    tr("Windows не удалось открыть «{0}» программой по умолчанию. Копия файла лежит здесь: {1}.", a.name, file.path)

/**
 * Временные копии вложений: `<временная папка>\Pin\attachments\<id вложения>\<имя>`. Копия перезаписывается, только когда
 * байты в архиве изменились (сверяется содержимое, а не размер: замена файла того же размера оставляла на диске старую копию).
 */
internal object AttachmentCache {
    fun dir(): File = Portable.home?.attachments ?: File(System.getProperty("java.io.tmpdir"), "Pin/attachments")

    /** Файл копии [a] с байтами [bytes] под [root]: на месте и с тем же содержимым — он и есть, иначе записан заново. [now] — момент, когда копией воспользовались. */
    fun copy(a: Attachment, bytes: ByteArray, root: File, now: Long): File {
        val file = File(File(root, a.id), a.name)
        if (sameContent(file, bytes)) {
            file.setLastModified(now)
            return file
        }
        file.parentFile?.mkdirs()
        // Сначала временный файл, затем подмена: недописанная копия не останется под именем вложения.
        val part = File(file.parentFile, file.name + ".part")
        part.writeBytes(bytes)
        Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        file.setLastModified(now)
        return file
    }

    private fun sameContent(file: File, bytes: ByteArray): Boolean =
        file.isFile && file.length() == bytes.size.toLong() && file.readBytes().contentEquals(bytes)

    /**
     * Убрать копии, которыми не пользовались дольше [maxAge] (время копии обновляется при каждом открытии): иначе они
     * копились бы вечно — в том числе после «убрать» вложения. Не вышло — не беда, попробуем в следующий раз.
     */
    fun cleanOld(root: File, now: Long, maxAge: Long = MAX_AGE_MS) {
        runCatching {
            val cut = now - maxAge
            root.listFiles()?.forEach { item ->
                val stale = if (item.isDirectory) item.listFiles()?.let { files -> files.isNotEmpty() && files.all { it.lastModified() < cut } } == true
                else item.name.endsWith(".part") && item.lastModified() < cut
                if (stale) item.deleteRecursively()
            }
        }
    }

    /** Копией не пользовались неделю — она больше не нужна. */
    const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
}
