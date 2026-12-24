package com.sonnik.pin.ui

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import com.sonnik.pin.engine.PinStyle
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.layout.layout
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import com.sonnik.pin.data.ListEntity
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.EntryList
import com.sonnik.pin.data.bodyFor
import com.sonnik.pin.data.doneLabel
import com.sonnik.pin.data.isCompletedOccurrence
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.FocusState
import com.sonnik.pin.engine.Habits
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.QuickDraft
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskSnapshot
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.tr
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(
    ui: PinUi,
    onOpen: (String) -> Unit,
    onAdd: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onSettings: () -> Unit,
    onQuickAdd: (QuickDraft) -> Unit = {},
    onSearch: () -> Unit = {},
    onReview: () -> Unit = {},
    onHabitToggle: (String) -> Unit = {},
    onHabitOpen: (String) -> Unit = {},
    focus: FocusState? = null,
    onFocus: () -> Unit = {},
    onMatrix: () -> Unit = {},
    onArchive: () -> Unit = {},
    /** Свайп влево — на завтра; null — свайп выключен. */
    onTomorrow: ((String) -> Unit)? = null,
    /** «Не получилось выполнить»: разовая закрывается (её можно вернуть), у повторяющейся закрывается только сегодняшний повтор. */
    onFail: (String) -> Unit = {},
    onBodyChange: (String, String) -> Unit = { _, _ -> },
    /** Какие задачи раскрыты сразу (для скриншотов). */
    expandedIds: Set<String> = emptySet(),
    onResolve: (com.sonnik.pin.data.TaskMerge.Conflict, Int) -> Unit = { _, _ -> },
) = CityToday { backdrop ->
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val fail = failWithConfirm(onFail)
    val options = LocalPlanner.current
    val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
    Scaffold(
        modifier = backdrop,
        containerColor = tabCanvasColor(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        val date = RuText.headline(ui.today).replaceFirstChar { it.uppercase() }
                        if (LocalStyle.current == PinStyle.HACKER) {
                            HackerTitle(date)
                            return@Column
                        }
                        val paper = LocalStyle.current == PinStyle.NOTEBOOK
                        Text(
                            if (paper) tr("Сегодня").uppercase() else tr("Сегодня"),
                            style = if (paper) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                            color = if (paper) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            date,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    if (com.sonnik.pin.engine.Feature.MATRIX.on()) IconButton(onClick = onMatrix) {
                        Icon(PinIcons.Matrix, contentDescription = tr("Матрица Эйзенхауэра"))
                    }
                    if (com.sonnik.pin.engine.Feature.SEARCH.on()) IconButton(onClick = onSearch) {
                        Icon(Icons.Filled.Search, contentDescription = tr("Поиск и все записи"))
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = tr("Настройки"))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        bottomBar = {
            val hidden = options["hide"] == "1" && scroll.canScrollBackward && scroll.canScrollForward && scroll.lastScrolledForward
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).then(
                Modifier.layout { measurable, constraints ->
                    val button = measurable.measure(constraints)
                    layout(button.width, button.height) { if (!hidden) button.place(0, 0) }
                }
            ), contentAlignment = Alignment.CenterEnd) {
                FilledTonalButton(
                    modifier = Modifier.cityShadow(),
                    onClick = onAdd,
                    shape = LocalStyle.current.actionShape(),
                    colors = if (LocalStyle.current != PinStyle.CLASSIC) androidx.compose.material3.ButtonDefaults.buttonColors()
                        else androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(),
                    elevation = if (LocalStyle.current.raised) androidx.compose.material3.ButtonDefaults.buttonElevation(defaultElevation = 4.dp * (options.depth / 100f))
                        else androidx.compose.material3.ButtonDefaults.filledTonalButtonElevation(),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text(" " + tr("Задача"))
                }
            }
        },
    ) { padding ->
        var listFilter by rememberSaveable { mutableStateOf<String?>(null) }
        val listsOn = com.sonnik.pin.engine.Feature.LISTS.on()
        val habitsOn = com.sonnik.pin.engine.Feature.HABITS.on()
        val reviewOn = com.sonnik.pin.engine.Feature.REVIEW.on()
        val upcomingOn = com.sonnik.pin.engine.Feature.UPCOMING.on()
        val quickOn = com.sonnik.pin.engine.Feature.QUICK_ADD.on()
        val focusOn = com.sonnik.pin.engine.Feature.FOCUS.on()
        val activeFilter = listFilter?.takeIf { listsOn && it in ui.listsById }
        val inList: (List<TaskSnapshot>) -> List<TaskSnapshot> = { tasks ->
            if (activeFilter == null) tasks else tasks.filter { ui.entries[it.id]?.listId == activeFilter }
        }
        // После отметки список ещё мгновение показывает данные, какие были на нажатие ([ListHold]): строка с галочкой остаётся
        // на месте, и её видно, прежде чем она уедет в «Выполнено». Сама отметка уходит в базу сразу.
        val hold = remember { ListHold() }
        val requestHold = remember { { hold.hold() } }
        val (board, shown) = hold.settled(ui.board to ui)
        val disabled = LocalDisabledFeatures.current
        val events = remember(ui.events, disabled) {
            ui.events.filter {
                when (com.sonnik.pin.engine.DayEvent.parse(it).kind) {
                    com.sonnik.pin.engine.DayEvent.Kind.HOLIDAY -> com.sonnik.pin.engine.Feature.HOLIDAYS !in disabled
                    com.sonnik.pin.engine.DayEvent.Kind.MOMENT -> com.sonnik.pin.engine.Feature.MOMENTS !in disabled
                    else -> com.sonnik.pin.engine.Feature.PEOPLE !in disabled
                }
            }
        }
        val empty = board.openCount == 0 && board.done.isEmpty() && board.upcoming.isEmpty() && events.isEmpty() && (!habitsOn || ui.habits.isEmpty())
        // Конфетти, когда дела дня закрыты (переход «ещё есть» → «всё сделано»).
        var confetti by remember { mutableIntStateOf(0) }
        var wasAllDone by remember { mutableStateOf(board.progress.allDone) }
        LaunchedEffect(board.progress.allDone) {
            if (board.progress.allDone && !wasAllDone) confetti++
            wasAllDone = board.progress.allDone
        }
        Box(Modifier.fillMaxSize()) {
        Confetti(confetti, Modifier.fillMaxSize().zIndex(1f))
        CompositionLocalProvider(LocalRowHold provides requestHold) {
        val direction = LocalLayoutDirection.current
        val blocks = options.blocks
        val folds = blocks.associateWith { options.folded(it) }
        LazyColumn(
            state = scroll,
            modifier = Modifier.fillMaxSize().absolutePadding(
                left = padding.calculateLeftPadding(direction),
                top = padding.calculateTopPadding(),
                right = padding.calculateRightPadding(direction),
            ),
            // Список проходит под кнопкой, а в конце прокрутки последняя строка видна целиком.
            contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 8.dp),
        ) {
            if (ui.syncConflicts.isNotEmpty()) item(key = "conflicts") {
                SyncConflicts(ui.syncConflicts, ui.people, ui.lists, onResolve)
            }
            if (board.progress.total > 0) {
                item(key = "progress") {
                    TodayProgress(board.progress, ProgressLayout.PHONE, Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                }
            }
            if (quickOn) item(key = "quick") {
                QuickAddField(ui.today, onQuickAdd, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), rankedTags = ui.rankedTags)
            }
            if (listsOn && ui.lists.isNotEmpty()) {
                item(key = "lists") {
                    ListFilterRow(ui.lists, activeFilter, { listFilter = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                }
            }
            if (empty) {
                item(key = "empty") { EmptyToday(Modifier.height(360.dp)) }
            }
            if (focus != null && focusOn) {
                item(key = "focus") {
                    FocusBanner(
                        focus,
                        focus.taskId?.let { ui.entries[it]?.title },
                        onClick = onFocus,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }
            item(key = "notice") {
                val open = remember(ui.entries) { ui.entries.values.filter { !it.deleted && !it.disabled &&
                    it.entryType in setOf(EntryType.ONE_TIME, EntryType.RECURRING) }.mapNotNull { it.toSnapshot() } }
                NextNotice(open, ui.today, ui.settings.dayBoundaryMinutes,
                    if (!habitsOn) emptyList() else ui.habits.mapNotNull { h -> ui.entries[h.id]?.let { e -> e.timeMinutes?.let { com.sonnik.pin.engine.HabitAlarm(h, e.title, it) } } }, phone = true)
            }
            for (id in blocks) {
                val folded = folds[id] == true
                val fold: (String) -> Unit = { options.fold(id) }
                when (id) {
                    "events" -> if (events.isNotEmpty()) {
                        item(key = "events-header") { TodayHeading(tr("События"), events.size.toString(), folded, { options.fold(id) }, Modifier.padding(horizontal = 18.dp)) }
                        if (!folded) item(key = "events") { EventsStrip(events) }
                    }
                    "habits" -> {
                        val todayHabits = if (!habitsOn) emptyList() else ui.habits.filter { Habits.isScheduled(it, ui.today) || ui.today in it.doneDays }
                        if (todayHabits.isNotEmpty()) {
                            item(key = "habits-header") {
                                TodayHeading(tr("Привычки"), "${todayHabits.count { ui.today in it.doneDays }}/${todayHabits.size}", folded, { options.fold(id) }, Modifier.padding(horizontal = 18.dp))
                            }
                            if (!folded) itemsIndexed(todayHabits, key = { _, h -> "habit-${h.id}" }) { index, h ->
                                HabitRow(ui.entries[h.id]?.title ?: "", h, ui.today, onToggle = { onHabitToggle(h.id) }, onOpen = { onHabitOpen(h.id) }, part = TodayPart.at(index, todayHabits.size))
                            }
                        }
                    }
                    "tasks" -> section(tr("На сегодня"), options.order(inList(board.today), id), shown, onOpen, onToggle, onBodyChange, expandedIds, onTomorrow = onTomorrow, onFail = fail, onToday = true, collapsible = true, collapsed = folded, onCollapse = fold, dragId = id)
                    "rolled" -> section(
                        tr("Перенесённые"), options.order(inList(board.rolledOver), id), shown, onOpen, onToggle, onBodyChange, expandedIds, accent = true, onTomorrow = onTomorrow, onFail = fail, onToday = true, collapsible = true, collapsed = folded, onCollapse = fold, dragId = id,
                        action = if (reviewOn) tr("Разобрать") + " →" to onReview else null,
                    )
                    "done" -> {
                        section(tr("Выполнено"), inList(board.done), shown, onOpen, onToggle, onBodyChange, expandedIds, onToday = true, collapsible = true, collapsed = folded, onCollapse = fold)
                        // Выполненное видно здесь до конца дня; с завтрашнего — в архиве.
                        item(key = "archive") {
                            if (com.sonnik.pin.engine.Feature.ARCHIVE.on()) TextButton(onClick = onArchive, modifier = Modifier.padding(start = 8.dp).cityShadow()) {
                                Text(tr("Архив выполненных") + " →")
                            }
                        }
                    }
                    "soon" -> if (upcomingOn) section(tr("Скоро"), inList(board.upcoming), shown, onOpen, onToggle, onBodyChange, expandedIds, showDay = true, onToday = true, collapsible = true, collapsed = folded, onCollapse = fold)
                }
            }
        }
        }
        }
    }

}

/** Сколько список ещё показывает прежние данные после отметки: строку с поставленной галочкой видно, прежде чем она уедет. */
internal const val ROW_HOLD_MS = 450L

/**
 * Сколько строка остаётся «уходящей», если база так и не ответила изменением данных (правило отказало — например, ядро не
 * принимает второе «Выполнено» подряд): дольше удержания списка, чтобы медленный ответ успел прийти, но не навсегда.
 */
internal const val REJECT_RESET_MS = 3_000L

/**
 * Задержка показа после отметки. Отметка уходит в базу сразу — если писать её по таймеру внутри строки, строка могла уйти
 * из композиции (прокрутка, другая вкладка) раньше конца задержки, и отметка терялась. А список ещё [ROW_HOLD_MS] показывает
 * данные, какие были на нажатие ([settled]): строка с галочкой остаётся на месте, и лишь потом уезжает в «Выполнено».
 * Строка просит задержку через [LocalRowHold], когда её галочку ставят; одна задержка на список.
 */
internal class ListHold {
    /** Что список показывал на нажатие; null — задержки нет, показываются свежие данные. */
    private var frozen by mutableStateOf<Any?>(null)
    private var current: Any? = null

    /** Что показать списку: замороженное на время задержки или свежее [live]. */
    @Composable
    @Suppress("UNCHECKED_CAST")
    fun <T> settled(live: T): T {
        val shown = frozen ?: live
        current = shown
        LaunchedEffect(frozen) {
            if (frozen != null) {
                kotlinx.coroutines.delay(ROW_HOLD_MS)
                frozen = null
            }
        }
        return shown as T
    }

    /** Строку отметили: с этого момента на [ROW_HOLD_MS] список показывает то, что показывал. */
    fun hold() {
        if (frozen == null) frozen = current
    }
}

/** Просьба строки: «меня отметили — подержи прежние данные» ([ListHold]); null — список без задержки. */
internal val LocalRowHold = androidx.compose.runtime.compositionLocalOf<(() -> Unit)?> { null }

/**
 * Можно ли унести строку «на завтра» свайпом влево: не выполненную и не позже сегодняшнего дня. План свайпом не переносят:
 * правило переноса записало бы плану день, план уехал бы на «Сегодня» и застрял в «Перенесённых».
 */
internal fun canSwipeTomorrow(task: TaskSnapshot, today: Long): Boolean =
    task.status != TaskStatus.DONE && task.type != EntryType.PLAN && task.currentDay <= today

/** Как строка выглядит в своём списке сверх обычного: [canToggle] = null — как всегда (задача с днём), иначе — можно ли её отметить; [notes] — дополнение к сведениям; [trailing] — действие в конце строки перед «Не получилось» (звёздочка важности в списке квадранта). */
internal class RowLook(
    val canToggle: Boolean? = null,
    val notes: List<String> = emptyList(),
    val trailing: (@Composable () -> Unit)? = null,
)

/**
 * Раздел со строками задач: прилипающий заголовок со счётом ([title] = null — строки без заголовка) и строки. На «Сегодня»,
 * в списках (человека, тега, списка) — те же разделы и строки; [look] — что строка может сверх обычного.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun LazyListScope.section(
    title: String?,
    tasks: List<TaskSnapshot>,
    ui: PinUi,
    onOpen: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onBodyChange: (String, String) -> Unit,
    expandedIds: Set<String>,
    accent: Boolean = false,
    showDay: Boolean = false,
    collapsible: Boolean = false,
    collapsed: Boolean = false,
    onCollapse: (String) -> Unit = {},
    /** Пояснение над строками — когда у раздела свои правила (у «Без даты» в списке человека). */
    hint: String? = null,
    /** Свайп влево — на завтра; null — свайп выключен. */
    onTomorrow: ((String) -> Unit)? = null,
    /** Кнопка «Не получилось выполнить» — только у открытых задач на сегодня и раньше. */
    onFail: (TaskSnapshot, EntryEntity) -> Unit = { _, _ -> },
    look: (TaskSnapshot) -> RowLook = { RowLook() },
    /** Действие в конце заголовка (название и что делает) — у «Перенесённых» на «Сегодня» это разбор. */
    action: Pair<String, () -> Unit>? = null,
    dragId: String? = null,
    onToday: Boolean = false,
) {
    if (tasks.isEmpty()) return
    val prefix = title ?: "rows"
    // Заголовок прилипает к верху, пока листаешь его раздел.
    if (title != null) {
        stickyHeader(key = "header-$title") {
            // Только закреплённый заголовок должен закрывать проходящие под ним строки.
            val cover = MaterialTheme.colorScheme.background
            val header = if (onToday && LocalCity.current != null) {
                var pinned by remember { mutableStateOf(false) }
                Modifier.onGloballyPositioned { pinned = it.positionInParent().y <= 0f }
                    .background(if (pinned) cover else Color.Transparent)
            } else Modifier.background(cover)
            Box(Modifier.fillMaxWidth().then(header)) {
                if (onToday) {
                    TodayHeading(title, tasks.size.toString(), collapsed, { onCollapse(title) },
                        Modifier.padding(start = 18.dp, end = 16.dp, top = 6.dp), action)
                } else SectionHeader(title, tasks.size, accent, collapsible, collapsed, onToggle = { onCollapse(title) }, action = action)
            }
        }
    }
    if (collapsed) return
    hint?.let {
        item(key = "hint-$prefix") {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 22.dp, end = 22.dp, bottom = 2.dp))
        }
    }
    itemsIndexed(tasks, key = { _, task -> "$prefix-${task.id}" }) { index, task ->
        val l = look(task)
        TaskLine(
            task, ui, showDay, expandedIds, if (LocalPlanner.current.motion) Modifier.animateItem() else Modifier,
            onOpen, onToggle, onBodyChange, onTomorrow, onFail, notes = l.notes, canToggle = l.canToggle,
            part = if (onToday) TodayPart.at(index, tasks.size) else null,
            trailing = if (dragId != null && LocalPlanner.current["drag"] == "1") ({ DragHandle(dragId, tasks, task) }) else l.trailing,
        )
    }
}

/**
 * Строка задачи в любом списке — с галочкой, свайпами и «Не получилось»: одна и та же на «Сегодня», в списках (человека,
 * тега, списка), в поиске, в списке квадранта и дня. [modifier] — от списка (плавный переезд между разделами). Без дня задачу
 * правила закрыть не могут (не с чего снять снимок выполнения): такая строка только открывается и уходит «на завтра» — с днём
 * она станет как все. «Не получилось выполнить» — только у открытых задач на сегодня и раньше. [canToggle] = false — строку
 * не отмечают (план, будущий повтор): ни галочки, ни свайпа вправо, ни «Не получилось»; [trailing] — действие в конце строки.
 * Свайпы: вправо — готово, влево — на завтра ([onTomorrow] = null — выключен); план влево не уносят ([canSwipeTomorrow]).
 */
@Composable
internal fun TaskLine(
    task: TaskSnapshot,
    ui: PinUi,
    showDay: Boolean = false,
    expandedIds: Set<String> = emptySet(),
    modifier: Modifier = Modifier,
    onOpen: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onBodyChange: (String, String) -> Unit = { _, _ -> },
    onTomorrow: ((String) -> Unit)? = null,
    onFail: (TaskSnapshot, EntryEntity) -> Unit = { _, _ -> },
    /** Дополнительные сведения в строке — когда список не разделён по дням (поиск: «выполнено вчера»). */
    notes: List<String> = emptyList(),
    canToggle: Boolean? = null,
    part: TodayPart? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val entry = ui.entries[task.id] ?: return
    val realDone = task.status == TaskStatus.DONE
    // Без дня задачу правила закрыть не могут (не с чего снять снимок выполнения).
    val checkable = canToggle ?: (entry.dueDay != null)
    // День в списке, не разделённом по дням, — только у записи с днём: у снимка записи без дня день нулевой (1970 год).
    val dayShown = showDay && entry.dueDay != null
    // Отметка поставлена, ответ базы ещё не пришёл: строка выглядит выполненной и не отмечается второй раз (как [TaskRow]).
    // Снимок строки сменился — запись ответила: строка показывает своё настоящее состояние.
    var completing by remember(task.id, task) { mutableStateOf(false) }
    LaunchedEffect(completing) {
        // Правило отказало, и данные не изменились: «уходящий» вид снимается сам.
        if (completing) {
            kotlinx.coroutines.delay(REJECT_RESET_MS)
            completing = false
        }
    }
    val requestHold = LocalRowHold.current.takeIf { LocalPlanner.current.motion }
    // Свайпы: вправо — готово, влево — на завтра. Пока строка «уходится» (отметка отправлена, ответа ещё нет), оба выключены:
    // «вернуть» дослало бы снятие отметки и отменило бы только что поставленную.
    val swiping = !completing
    // «На завтра» — свайпом влево и через меню строки: одно и то же действие, одни и те же строки (план и будущее не уносят).
    val tomorrow: (() -> Unit)? = if (swiping && canSwipeTomorrow(task, ui.today)) onTomorrow?.let { move -> { move(task.id) } } else null
    Box(modifier) {
        SwipeTask(
            done = realDone,
            onDone = if (checkable && swiping && com.sonnik.pin.engine.Feature.SWIPE_DONE.on()) ({ onToggle(task.id, it) }) else null,
            // Жест включают и выключают в «Функциях»; пункт меню от этого не зависит.
            onTomorrow = if (com.sonnik.pin.engine.Feature.SWIPE_TOMORROW.on()) tomorrow else null,
        ) {
            TaskRow(
                task,
                entry,
                ui.today,
                dayShown,
                entry.listId?.takeIf { com.sonnik.pin.engine.Feature.LISTS !in LocalDisabledFeatures.current }?.let { ui.listsById[it] },
                onOpen = { onOpen(task.id) },
                onToggle = { onToggle(task.id, it) },
                onBody = { onBodyChange(task.id, it) },
                startExpanded = task.id in expandedIds,
                canToggle = checkable,
                onFail = if (realDone || !checkable || task.currentDay > ui.today) null else ({ onFail(task, entry) }),
                onTomorrow = tomorrow,
                notes = notes,
                trailing = trailing,
                completing = completing,
                part = part,
                // Галочка и зачёркивание — сразу, в базу — тоже сразу (не по таймеру: строка могла уйти из композиции,
                // и отметка терялась); список подержит прежние данные, чтобы строку с галочкой было видно.
                // Второе нажатие, пока строка «уходится», не отправляется — «выполнено» и следом «снять» отменяли бы друг друга.
                // Состояние читается здесь живьём: между двумя нажатиями кадр мог и не пройти.
                onCheck = { checked ->
                    when {
                        completing -> Unit
                        checked && !realDone -> {
                            completing = true
                            requestHold?.invoke()
                            onToggle(task.id, true)
                        }
                        else -> onToggle(task.id, checked)
                    }
                },
            )
        }
    }
}

/**
 * «Не получилось выполнить» для строк задач: у повторяющейся задачи с отмеченными пунктами спрашивает — повтор закроется,
 * а пункты начнутся заново. Одно и то же на «Сегодня» и в списке человека.
 */
@Composable
internal fun failWithConfirm(onFail: (String) -> Unit): (TaskSnapshot, EntryEntity) -> Unit {
    var confirmFail by remember { mutableStateOf<(() -> Unit)?>(null) }
    confirmFail?.let { yes ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmFail = null },
            title = { Text(tr("Не получилось выполнить?")) },
            text = { Text(tr("Повтор закроется, а отмеченные пункты списка начнутся заново — со следующим повтором.")) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { confirmFail = null; yes() }) { Text(tr("Не получилось")) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { confirmFail = null }) { Text(tr("Отмена")) }
            },
        )
    }
    return { task, entry ->
        if (task.type == EntryType.RECURRING && com.sonnik.pin.engine.Markdown.checklist(entry.bodyFor(task)).first > 0) {
            confirmFail = { onFail(task.id) }
        } else {
            onFail(task.id)
        }
    }
}

/**
 * Действия строки — за «⋮» в её конце: название и что делает ([items]); пусто — кнопки нет.
 *
 * «Не получилось выполнить» закрывает задачу и не нужно на каждой строке каждого дня. Прежде это была вторая круглая кнопка,
 * зеркально галочке (кружок с крестиком), и читалась она как «убрать из списка»: крестик в конце строки — знак удаления.
 * В меню у действия есть название.
 */
@Composable
private fun RowMenu(items: List<Pair<String, () -> Unit>>) {
    if (items.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, contentDescription = tr("Ещё"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEach { (label, run) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; run() })
            }
        }
    }
}

/** Строка сведений о задаче (список, день, время, важность, переносы, повтор, теги); [open] — что открывает нажатие — у списка и тега. */
private class Meta(val text: String, val color: Color = Color.Unspecified, val open: (() -> Unit)? = null)

/** Строка задачи — как на «Сегодня», так и в списках (человека, тега, списка): галочка, свайпы и «Не получилось» задаются разделом. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskRow(
    task: TaskSnapshot,
    entry: EntryEntity,
    today: Long,
    showDay: Boolean,
    list: ListEntity?,
    onOpen: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onBody: (String) -> Unit,
    startExpanded: Boolean = false,
    /** [false] — строку нельзя отметить (задача без дня): галочки нет, только открыть. */
    canToggle: Boolean = true,
    /** «Не получилось выполнить» и «На завтра» — пунктами меню за «⋮»; null — действия у строки нет (и меню, если нет ни одного). */
    onFail: (() -> Unit)? = null,
    onTomorrow: (() -> Unit)? = null,
    /** Дополнительные сведения в строке — после дня, времени и повтора, перед тегами (поиск: «выполнено вчера»). */
    notes: List<String> = emptyList(),
    /** Действие в конце строки перед «Не получилось» — звёздочка важности в списке квадранта матрицы. */
    trailing: (@Composable () -> Unit)? = null,
    /** Отметка отправлена, ответ базы ещё не пришёл: строка выглядит выполненной и не отмечается второй раз (состояние — в [TaskLine]). */
    completing: Boolean = false,
    part: TodayPart? = null,
    /** Что значит нажатие на галочку с желаемым состоянием; по умолчанию — отметить или вернуть ([onToggle]). */
    onCheck: (Boolean) -> Unit = onToggle,
) {
    val realDone = task.status == TaskStatus.DONE
    // Отметка: галочка и зачёркивание сразу, в базу — тоже сразу; в «Выполнено» строка уезжает через мгновение — список это
    // время показывает прежние данные ([ListHold]).
    val done = realDone || completing
    val fade by androidx.compose.animation.core.animateFloatAsState(if (completing && LocalPlanner.current.motion) 0.55f else 1f, label = "fade")
    var expanded by rememberSaveable(task.id) { mutableStateOf(startExpanded) }
    // Выполненный повтор периодической задачи: в записи уже чистый список следующего, здесь — описание на момент
    // отметки, только смотреть.
    val completedOccurrence = entry.isCompletedOccurrence(task)
    val body = entry.bodyFor(task)
    // Когда выполнена: «выполнено сегодня в 14:32» — в поясе устройства; у старых записей, где момента нет, — только день.
    val doneLabel = remember(entry, task, today) { entry.doneLabel(task, today, ZoneId.systemDefault()) }
    // Комментарии: чип «💬 N» под строкой раскрывает описание и комментарии, «💬» у пункта — комментарий к пункту.
    // Комментарии принадлежат повтору: строка закрытого отметкой повтора показывает записи этого повтора, остальные —
    // текущего (новый повтор периодической задачи начинается без них). Строка «только посмотреть» комментарии не правит.
    val commentsOn = com.sonnik.pin.engine.Feature.COMMENTS.on()
    val comments = LocalComments.current.takeIf { commentsOn && canToggle != false }
    val shown = if (completedOccurrence) task.currentDay else entry.commentOccurrence
    val commentList = if (commentsOn) entry.commentsFor(shown) else emptyList()
    val commentAsk = rememberCommentAsk()
    // Меню строки: «На завтра», затем редкое «Не получилось выполнить».
    val quick = quickMenu(entry, today, done, LocalQuickActions.current.takeUnless { canToggle == false }, body)
    val menu = buildList {
        onTomorrow?.let { add(tr("На завтра") to it) }
        onFail?.let { add(tr("Не получилось выполнить") to it) }
        addAll(quick)
    }
    // На «Сегодня» кружок отмечает важность, цвет списка остаётся рядом с его названием.
    val ring = when {
        part == null && list != null -> list.color()
        task.priority == Priority.HIGH && !done -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outline
    }
    Surface(
        color = when {
            part != null && LocalStyle.current == PinStyle.NOTEBOOK -> MaterialTheme.colorScheme.background
            done || LocalStyle.current.illustrated -> MaterialTheme.colorScheme.surfaceContainerLow
            else -> MaterialTheme.colorScheme.surfaceContainer
        },
        shape = part?.shape(LocalStyle.current.cardRadius(18)) ?: RoundedCornerShape(LocalStyle.current.cardRadius(18)),
        border = if (part != null || LocalStyle.current.raised) null else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = if (part == null) {
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (LocalPlanner.current.compact) 1.dp else 4.dp).alpha(fade).softCard(18.dp)
        } else {
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).alpha(fade).todayFrame(part, 18.dp, 52.dp, list?.color())
        },
    ) {
    Column {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 4.dp, end = if (menu.isNotEmpty() || trailing != null) 4.dp else 14.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Место галочки пустое: название стоит там же, где у остальных строк раздела.
        if (canToggle) RoundCheck(done, onCheck, ring) else Spacer(Modifier.size(48.dp))
        Column(Modifier.weight(1f).padding(vertical = if (LocalPlanner.current.compact) 1.dp else if (part != null) 6.dp else 8.dp)) {
            Text(
                task.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (done) null else if (LocalStyle.current.illustrated) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (done) TextDecoration.LineThrough else null,
                color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            // Список и тег в строке ведут своими задачами строками «Сегодня»; остальное в строке сведений — только текст.
            val openList = LocalEntryLists.current
            val hacker = LocalStyle.current == PinStyle.HACKER
            val clock = task.timeMinutes?.let { Meta(RuText.time(it), if (hacker) MaterialTheme.colorScheme.primary else Color.Unspecified) }
            val meta = buildList {
                val listLabel = list?.let { Meta("● " + it.name, it.color()) { openList(EntryList(EntryList.Kind.LIST, it.id).code()) } }
                if (part == null && listLabel != null) add(listLabel)
                if (showDay) add(Meta(RuText.relativeDayWithDate(task.currentDay, today)))
                clock?.let { add(it) }
                if (part != null && listLabel != null) add(listLabel)
                doneLabel?.let { add(Meta(it)) }
                if (task.priority == Priority.HIGH && !done) add(Meta(tr("важно"), MaterialTheme.colorScheme.primary))
                if (task.rollovers > 0) add(Meta(RuText.rollovers(task.rollovers), MaterialTheme.colorScheme.tertiary))
                if (entry.entryType == EntryType.RECURRING) entry.rule?.let { add(Meta("↻ " + RepeatRule.describe(it))) }
                notes.forEach { add(Meta(it)) }
                if (com.sonnik.pin.engine.Feature.TAGS.on()) entry.tagList.forEach { tag -> add(Meta("#$tag") { openList(EntryList(EntryList.Kind.TAG, tag).code()) }) }
            }
            // Ответственные — по метке на каждого; нажатие открывает человека. «Люди» выключили или человек удалён — метки нет.
            val people = LocalPeople.current
            val responsible = if (com.sonnik.pin.engine.Feature.PEOPLE.on()) entry.personIdList.mapNotNull { id -> people.nameOf(id)?.let { id to it } } else emptyList()
            if (meta.isNotEmpty() || body.isNotBlank() || entry.attachments != null || responsible.isNotEmpty() || commentList.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    meta.forEach { m ->
                        Text(
                            m.text,
                            fontFamily = if (hacker && m === clock) androidx.compose.ui.text.font.FontFamily.Monospace else null,
                            style = if (part == null) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall,
                            color = if (m.color == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else m.color,
                            maxLines = 1,
                            modifier = m.open?.let { open -> Modifier.clickable(onClickLabel = tr("Открыть список задач"), onClick = open) } ?: Modifier,
                        )
                    }
                    responsible.forEach { (id, name) ->
                        Text(
                            "👤 $name",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.clickable { people.open(id) },
                        )
                    }
                    BodyToggle(body, expanded, { expanded = it }, Modifier)
                    if (com.sonnik.pin.engine.Feature.ATTACHMENTS.on()) AttachmentButton(com.sonnik.pin.engine.Attachments.parse(entry.attachments), LocalOpenAttachment.current)
                    // Сколько у задачи комментариев — тем же чипом, что «описание»; раскрывает описание и комментарии.
                    if (commentList.isNotEmpty()) {
                        Text(
                            "💬 ${commentList.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                                .clickable(onClickLabel = tr("Комментарии"), onClick = { expanded = !expanded })
                                .padding(horizontal = 8.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            if (part == null || expanded) ChecklistProgress(body)
        }
        trailing?.invoke()
        RowMenu(menu)
    }
    if (expanded) {
        val under = Modifier.fillMaxWidth().padding(start = 52.dp, end = 14.dp)
        if (body.isNotBlank()) {
            val modifier = under.padding(bottom = 10.dp)
            if (completedOccurrence) MarkdownView(body, modifier) else ExpandedBody(body, onBody, modifier, onComment = comments?.let { { line -> commentAsk.request(Markdown.itemText(body, line)) } })
        }
        // Комментарии — под описанием; добавление и удаление — из этого же места.
        if (commentList.isNotEmpty() || comments != null) {
            CommentsBlock(
                entry, today,
                // Новый комментарий — к показанному повтору: у закрытого отметкой это его день, а не следующий.
                onAdd = comments?.let { { commentAsk.request(null, if (completedOccurrence) task.currentDay else null) } },
                modifier = under.padding(bottom = 6.dp),
                occurrence = shown,
            )
        }
    }
    }
    }
    // День повтора не назван — комментарий относится к текущему (правило возьмёт его у записи).
    commentAsk.Dialog(today) { text, item, of -> comments?.add(entry, text, item, of) }
}

/**
 * Ближайшие дни рождения, праздники и важные даты — лентой карточек.
 * Строка «Завтра — день рождения: Аня, 34 года» разбирается ядром на «когда», «что» и тип ([com.sonnik.pin.engine.DayEvent.parse]);
 * значок и цвет — по типу. Разбором строк лента занимается, пока источник отдаёт строки: у поводов без эмодзи тип ядро
 * узнаёт по словам «день рождения» / «birthday» — как раньше узнавала сама лента.
 */
@Composable
private fun EventsStrip(events: List<String>) {
    val colors = MaterialTheme.colorScheme
    androidx.compose.foundation.lazy.LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        items(events) { raw ->
            val event = com.sonnik.pin.engine.DayEvent.parse(raw)
            val tint = when (event.kind) {
                com.sonnik.pin.engine.DayEvent.Kind.MOMENT -> colors.primary
                com.sonnik.pin.engine.DayEvent.Kind.HOLIDAY -> colors.tertiary
                else -> colors.secondary
            }
            Surface(
                color = tint.copy(alpha = 0.14f).compositeOver(colors.surface),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.width(168.dp).softCard(18.dp),
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (event.kind == com.sonnik.pin.engine.DayEvent.Kind.MOMENT) Icon(PinIcons.Place, null, tint = tint, modifier = Modifier.size(20.dp))
                    else Text(event.kind.emoji, fontSize = 18.sp)
                    Text(event.what.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text(event.whenText, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun EmptyToday(modifier: Modifier) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            EmptyIllustration(EmptyArt.TODAY)
            Spacer(Modifier.height(12.dp))
            Text(
                tr("На сегодня ничего не приколото.\nНажмите «Задача», чтобы добавить первую."),
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
