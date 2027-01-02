package com.sonnik.pin.desktop

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import com.sonnik.pin.ui.HeldRows
import com.sonnik.pin.ui.CompletionTick
import com.sonnik.pin.ui.streakMotion
import com.sonnik.pin.ui.taskRowMotion
import com.sonnik.pin.ui.primaryInk
import com.sonnik.pin.ui.tertiaryInk
import com.sonnik.pin.ui.PinTextButton
import com.sonnik.pin.ui.chipShape
import com.sonnik.pin.ui.TodayWallpaper
import com.sonnik.pin.ui.wallpaperShadow
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.ui.LocalStyle
import com.sonnik.pin.ui.cardRadius
import com.sonnik.pin.ui.showPriority
import com.sonnik.pin.ui.ListChip
import com.sonnik.pin.ui.TodayQuickHint
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.focus.onFocusChanged
import com.sonnik.pin.ui.TodayPart
import com.sonnik.pin.ui.todayFrame
import com.sonnik.pin.ui.TodayHeading
import com.sonnik.pin.ui.TodayProgress
import com.sonnik.pin.ui.HackerTitle
import com.sonnik.pin.ui.ProgressLayout
import androidx.compose.ui.text.style.TextOverflow
import com.sonnik.pin.ui.NextNotice
import com.sonnik.pin.ui.DragHandle
import com.sonnik.pin.ui.softCard
import com.sonnik.pin.ui.softDepth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.ListEntity
import com.sonnik.pin.engine.CalendarEvent
import com.sonnik.pin.ui.doneColors
import com.sonnik.pin.engine.DayProgress
import com.sonnik.pin.engine.Feature
import com.sonnik.pin.engine.HabitInfo
import com.sonnik.pin.engine.Habits
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.Strings
import com.sonnik.pin.engine.TaskSnapshot
import com.sonnik.pin.engine.TodayBoard
import com.sonnik.pin.engine.tr
import java.time.LocalDate
import java.time.format.TextStyle

/** «Среда, 4 ноября». */
internal fun longDate(day: Long): String {
    val d = LocalDate.ofEpochDay(day)
    val weekday = d.dayOfWeek.getDisplayName(TextStyle.FULL, Strings.locale()).replaceFirstChar { it.uppercase() }
    return "$weekday, ${RuText.dayMonth(d.dayOfMonth, d.monthValue)}"
}

internal fun monthTitle(first: LocalDate): String =
    first.month.getDisplayName(TextStyle.FULL_STANDALONE, Strings.locale()).replaceFirstChar { it.uppercase() } + " " + first.year

// ---------- Сегодня ----------

/** С какой ширины панели «Сегодня» раскладывается в две колонки: задачи слева, прогресс, события и привычки справа. */
internal val TODAY_TWO_COLUMNS_AT = 1000.dp

/** Ширина правой колонки широкого «Сегодня». */
internal val TODAY_SIDE_WIDTH = 320.dp

@Composable
internal fun TodayPane(data: PinData, today: Long) = HeldRows(data, today) { shown ->
    TodayContent(shown, today)
}

@Composable
private fun TodayContent(data: PinData, today: Long) = TodayWallpaper { backdrop ->
    val actions = LocalActions.current
    val board = remember(data, today) { data.board(today) }
    val events = remember(data, today, DesktopFeatures.disabled) { data.calendarView(DesktopFeatures.disabled).upcomingEvents(today, 7) }
    val habits = remember(data, today) { data.habitsFor(today) }
    var listFilter by remember { mutableStateOf<String?>(null) }
    val lists = data.lists.filter { !it.deleted }.sortedBy { it.sortOrder }
    val active = listFilter?.takeIf { Feature.LISTS.on() && it in data.listsById }
    val inList: (List<TaskSnapshot>) -> List<TaskSnapshot> = { tasks -> if (active == null) tasks else tasks.filter { data.byId[it.id]?.listId == active } }
    val options = Appearance.planner
    val blocks = options.blocks
    val alarms = if (Feature.HABITS.on()) remember(data, today) {
        data.entries.filter { !it.deleted && !it.disabled && it.entryType == com.sonnik.pin.engine.EntryType.HABIT }
            .mapNotNull { e -> e.timeMinutes?.let { com.sonnik.pin.engine.HabitAlarm(data.habitInfo(e, today), e.title, it) } }
    } else emptyList()
    fun LazyListScope.notice() {
        item(key = "notice") {
            NextNotice(remember(data, today) { data.openSnapshots(today) }, today, DesktopPrefs.boundaryMinutes, alarms,
                untimedMinutes = DesktopReminders.untimedMinutes)
        }
    }
    // Набранная строка быстрого добавления живёт здесь, а не в самом поле: шапка «Сегодня» — первый элемент списка, и далеко
    // за экраном он уходит из композиции вместе со своим состоянием — вернувшись, поле оказывалось пустым.
    var quickText by remember { mutableStateOf("") }
    // Состояние двух сводок сохраняем при разворачивании окна и возврате в узкий режим.
    var showEvents by remember { mutableStateOf(false) }
    var showHabits by remember { mutableStateOf(false) }
    // С вкладки ушли — строка не висит начатой работой для автообновления (как и раньше).
    DisposableEffect(Unit) { onDispose { QuickAddLine.text.value = "" } }
    // Пустая страница — по разделам после фильтра списком и только из включённых: раньше считалась нефильтрованная доска,
    // и при фильтре пустого списка или выключенных «Скоро»/«Привычках» страница была пустой без «На сегодня задач нет».
    val habitsShown = Feature.HABITS.on() && habits.isNotEmpty()
    val nothing = inList(board.rolledOver).isEmpty() && inList(board.today).isEmpty() && inList(board.done).isEmpty() &&
        (!Feature.UPCOMING.on() || inList(board.upcoming).isEmpty()) && !habitsShown
    val nothingText = active?.let { data.listsById[it]?.name }?.let { tr("В списке «{0}» на сегодня задач нет", it) } ?: tr("На сегодня задач нет")
    val progress = board.progress
    val habitsDone = habits.count { today in it.second.doneDays }
    val habitCount = "$habitsDone/${habits.size}"
    val showFilter = Feature.LISTS.on() && lists.isNotEmpty()
    // Панель от 1000 dp — две колонки: задачи («На сегодня» первыми) слева, прогресс, события и привычки справа, у каждой
    // колонки своя прокрутка; уже — одна колонка, как раньше. Состояние (набранная строка, свёрнутость, фильтр) живёт выше
    // раскладки и при смене числа колонок не теряется.
    BoxWithConstraints(Modifier.fillMaxSize().then(backdrop)) {
        if (maxWidth >= TODAY_TWO_COLUMNS_AT) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LazyColumn(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    todayHead(today, quickText, { quickText = it }, { data.rankedTags }, progress = null, filter = if (showFilter) TodayFilter(lists, active) { listFilter = it } else null)
                    notice()
                    todayTasks(board, inList, data, today, blocks, { actions.review() }, { actions.search(com.sonnik.pin.engine.SearchState.DONE) }, nothing, nothingText)
                    item { Spacer(Modifier.height(24.dp)) }
                }
                Column(
                    // Правый отступ — как у левой колонки: карточки не упираются в край окна.
                    Modifier.width(TODAY_SIDE_WIDTH).fillMaxHeight().verticalScroll(rememberScrollState())
                        .padding(top = 20.dp, end = 20.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (progress.total > 0) TodayProgress(progress, ProgressLayout.SIDE)
                    for (id in blocks) {
                        if (id == "events" && events.isNotEmpty()) {
                            Column {
                                TodayHeading(tr("События"), events.size.toString(), options.folded(id), { options.fold(id) })
                                if (!options.folded(id)) EventsCard(events, today)
                            }
                        }
                        if (id == "habits" && habitsShown) {
                            Column {
                                TodayHeading(tr("Привычки"), habitCount, options.folded(id), { options.fold(id) })
                                if (!options.folded(id)) habits.forEachIndexed { index, (entry, info) ->
                                    HabitRow(entry, info, today, TodayPart.at(index, habits.size))
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Если пользователь расставил разделы сам, всегда следуем его порядку.
            val paired = maxWidth >= 560.dp && events.isNotEmpty() && habitsShown && options["blocks"].isBlank()
            LazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                todayHead(today, quickText, { quickText = it }, { data.rankedTags }, progress = progress.takeIf { it.total > 0 }, filter = null, inline = maxWidth >= 560.dp)
                if (showFilter) {
                    item(key = "filter") {
                        Box(Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(start = TODAY_INSET, end = TODAY_INSET, top = 4.dp)) {
                            ListFilter(lists, active) { listFilter = it }
                        }
                    }
                }
                notice()
                val sectionWidth = Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(horizontal = TODAY_INSET)
                if (paired) {
                    item(key = "overview") {
                        Row(sectionWidth.padding(top = if (showFilter) 6.dp else 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            val event = events.first()
                            SummaryButton(eventText(event), RuText.relativeDay(event.day, today), showEvents, Modifier.weight(1f)) {
                                showEvents = !showEvents
                            }
                            SummaryButton(tr("Привычки"), tr("Сделано {0} из {1}", habitsDone, habits.size), showHabits, Modifier.weight(1f)) {
                                showHabits = !showHabits
                            }
                        }
                    }
                    if (showEvents) item(key = "event-detail") {
                        Box(sectionWidth.padding(top = 8.dp)) { EventsCard(events, today) }
                    }
                    if (showHabits) habitItems(habits, today, sectionWidth)
                }
                for (id in blocks) {
                    if (!paired && id == "events" && events.isNotEmpty()) {
                        item(key = "events-title") {
                            TodayHeading(tr("События"), events.size.toString(), options.folded(id), { options.fold(id) }, sectionWidth)
                        }
                        if (!options.folded(id)) item(key = "events") {
                            Box(sectionWidth) { EventsCard(events, today) }
                        }
                    }
                    if (!paired && id == "habits" && habitsShown) {
                        item(key = "habits-header") {
                            TodayHeading(tr("Привычки"), habitCount, options.folded(id), { options.fold(id) }, sectionWidth)
                        }
                        if (!options.folded(id)) habitItems(habits, today, sectionWidth)
                    }
                    todayTasks(board, inList, data, today, listOf(id), { actions.review() }, { actions.search(com.sonnik.pin.engine.SearchState.DONE) }, nothing && id == blocks.last(), nothingText)
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun SummaryButton(title: String, subtitle: String, open: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        modifier = modifier.softCard(16.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(if (open) "▴" else "▾", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun LazyListScope.habitItems(habits: List<Pair<EntryEntity, HabitInfo>>, today: Long, modifier: Modifier) {
    itemsIndexed(habits, key = { _, pair -> "habit:${pair.first.id}" }) { index, (entry, info) ->
        Box(modifier.padding(top = if (index == 0) 6.dp else 0.dp)) {
            HabitRow(entry, info, today, TodayPart.at(index, habits.size))
        }
    }
}

/** Отступ шапки и заголовков разделов «Сегодня» от края колонки — тот же, что у карточек разделов ([LazyListScope.section]). */
private val TODAY_INSET = 20.dp

/** Фильтр списков шапки «Сегодня» — что показать и что сделать при выборе. */
private class TodayFilter(val lists: List<ListEntity>, val active: String?, val onPick: (String?) -> Unit)

/**
 * Шапка «Сегодня» — первый элемент списка: название с датой и кнопкой «Задача», быстрое добавление, а под ним — то, что
 * в этой раскладке идёт строкой ниже: в двух колонках это фильтр списков ([filter]), в одной — прогресс дня ([progress]).
 */
private fun LazyListScope.todayHead(today: Long, quickText: String, onQuickText: (String) -> Unit, rankedTags: @Composable () -> List<String>, progress: DayProgress?, filter: TodayFilter?, inline: Boolean = false) {
    item {
        val actions = LocalActions.current
        Column(Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(start = TODAY_INSET, end = TODAY_INSET, top = if (inline) 12.dp else 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    if (LocalStyle.current == PinStyle.HACKER) HackerTitle(today)
                    else {
                        BoxWithConstraints(Modifier.padding(end = 4.dp)) {
                            // Учитываем реальную ширину после измерения кнопки и шрифт выбранной темы.
                            val title = tr("Сегодня")
                            val type = MaterialTheme.typography
                            val measurer = rememberTextMeasurer()
                            val sizes = listOfNotNull(type.headlineLarge.takeUnless { inline }, type.headlineMedium, type.headlineSmall)
                            val fit = sizes.firstOrNull {
                                measurer.measure(title, it, maxLines = 1, softWrap = false).size.width <= constraints.maxWidth
                            }
                            Text(title, style = fit ?: type.titleLarge)
                        }
                        Text(longDate(today), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                PaneAddButton(tr("Задача"), Modifier.wallpaperShadow()) {
                    actions.add(today)
                }
            }
            if (Feature.QUICK_ADD.on()) {
                Spacer(Modifier.height(if (inline) 8.dp else 16.dp))
                QuickAddField(today, quickText, onQuickText, rankedTags)
            }
            if (progress != null) {
                Spacer(Modifier.height(12.dp))
                TodayProgress(progress, if (inline) ProgressLayout.INLINE else ProgressLayout.PHONE)
            }
            if (filter != null) {
                Spacer(Modifier.height(12.dp))
                ListFilter(filter.lists, filter.active, filter.onPick)
            }
        }
    }
}

/**
 * Разделы с задачами «Сегодня»: «На сегодня» первыми, перенесённые — следом. Разбор перенесённых — действием «Разобрать →»
 * в строке заголовка этого раздела.
 */
private fun LazyListScope.todayTasks(
    board: TodayBoard,
    inList: (List<TaskSnapshot>) -> List<TaskSnapshot>,
    data: PinData,
    today: Long,
    blocks: List<String>,
    onReview: () -> Unit,
    onArchive: () -> Unit,
    nothing: Boolean,
    nothingText: String,
) {
    val options = Appearance.planner
    val review = Feature.REVIEW.on()
    for (id in blocks) {
        val folded = options.folded(id)
        val fold: (String) -> Unit = { options.fold(id) }
        if (id == "tasks") section(tr("На сегодня"), options.order(inList(board.today), id), data, today, collapsed = folded, onCollapse = fold, dragId = id, inset = TODAY_INSET, onToday = true)
        if (id == "rolled") section(
            tr("Перенесённые"), options.order(inList(board.rolledOver), id), data, today, collapsed = folded, onCollapse = fold, dragId = id, inset = TODAY_INSET, onToday = true,
            action = if (review) SectionAction(tr("Разобрать →"), onReview) else null,
        )
        if (id == "done") section(tr("Выполнено"), inList(board.done), data, today, collapsed = folded, onCollapse = fold, inset = TODAY_INSET, onToday = true)
        if (id == "done" && Feature.ARCHIVE.on()) item(key = "archive") {
            // 8 dp — с внутренней отбивкой кнопки (12) её текст стоит вровень с заголовками разделов и краем карточек.
            Box(Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(start = 8.dp)) {
                PinTextButton(onClick = onArchive, modifier = Modifier.wallpaperShadow()) { Text(tr("Архив выполненных →")) }
            }
        }
        if (id == "soon" && Feature.UPCOMING.on()) {
            section(tr("Скоро"), inList(board.upcoming), data, today, showDay = true, collapsed = folded, onCollapse = fold, inset = TODAY_INSET, onToday = true)
        }
    }
    if (nothing) {
        item(key = "empty") { Box(Modifier.height(240.dp)) { Centered(nothingText) } }
    }
}

/** Фильтр списков: «Все» и списки файла с их цветом. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListFilter(lists: List<ListEntity>, active: String?, onPick: (String?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ListChip(selected = active == null, onClick = { onPick(null) }, label = { Text(tr("Все")) })
        lists.forEach { l ->
            ListChip(
                selected = active == l.id,
                onClick = { onPick(if (active == l.id) null else l.id) },
                label = { Text(l.name) },
                leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(listColor(l.color))) },
            )
        }
    }
}

/** Строка привычки на «Сегодня»: кружок, название и серия. */
@Composable
private fun HabitRow(entry: EntryEntity, info: HabitInfo, today: Long, part: TodayPart) {
    val actions = LocalActions.current
    // Серия — на смену данных или дня, а не на каждую перерисовку строки (расчёт идёт по всей истории привычки).
    val streak = remember(info, today) { Habits.stats(info, today).current }
    HabitTodayRow(entry, today in info.doneDays, streak, info.markMinutes[today], info, today, part) { actions.toggleHabit(entry.id, today) }
}

/** Действие в строке заголовка раздела: текстовая кнопка справа, тем же цветом, что и заголовок. */
internal class SectionAction(val label: String, val onClick: () -> Unit)

/**
 * Заголовок раздела списков. [inset] — отступ текста от края строк раздела: в окнах списков он на 8 dp правее карточек,
 * на «Сегодня» — вровень с ними. [action] — текстовая кнопка в той же строке справа; её правый край — тоже вровень со строками.
 */
@Composable
internal fun SectionTitle(
    text: String,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: (() -> Unit)? = null,
    inset: Dp = 28.dp,
    action: SectionAction? = null,
) {
    Row(
        // Справа всегда на 4 dp меньше: длинный заголовок не ложится на самый край строки.
        Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(start = inset, end = (inset - 4.dp).coerceAtLeast(0.dp), top = 22.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            Text(
                text,
                style = MaterialTheme.typography.titleSmall,
                color = color,
                modifier = if (onClick != null) Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick) else Modifier,
            )
        }
        action?.let { a ->
            Text(
                a.label,
                style = MaterialTheme.typography.titleSmall,
                color = color,
                modifier = Modifier.padding(start = 12.dp, end = 4.dp).clip(RoundedCornerShape(6.dp)).clickable(onClick = a.onClick),
            )
        }
    }
}

/** Привычка на «Сегодня»: кружок отмечает сегодняшний день. Выполненное — зелёным (успех). */
@Composable
internal fun HabitTodayRow(entry: EntryEntity, done: Boolean, streak: Int, minute: Int? = null, info: HabitInfo? = null, today: Long = 0, part: TodayPart = TodayPart(true, true), onToggle: () -> Unit) {
    val open = LocalActions.current.open
    val (fill, mark) = doneColors(MaterialTheme.colorScheme.background.luminance() < 0.5f)
    Surface(onClick = { open(entry) }, shape = part.shape(LocalStyle.current.cardRadius(16)), color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().todayFrame(part, 16.dp, 62.dp)) {
        Column {
            Row(Modifier.padding(horizontal = 18.dp, vertical = if (Appearance.planner.compact) 4.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
                val week = info?.let { Habits.week(it, today) }
                val ratio = if (week != null && week.second > 0) (week.first.toFloat()/week.second).coerceIn(0f,1f) else 0f
                val progress by androidx.compose.animation.core.animateFloatAsState(ratio,
                    androidx.compose.animation.core.tween(if (Appearance.planner.motion) 450 else 0), label = "habit")
                Box(contentAlignment = Alignment.Center) {
                    if (info != null) CircularProgressIndicator(progress = { progress }, modifier = Modifier.size(32.dp),
                        color = com.sonnik.pin.ui.habitInk(info.color), strokeWidth = 3.dp)
                    Box(
                        Modifier.size(22.dp).clip(CircleShape)
                            .background(if (done) fill else Color.Transparent)
                            .border(2.dp, if (done) fill else MaterialTheme.colorScheme.outline, CircleShape)
                            .toggleable(done, role = Role.Checkbox) { onToggle() },
                        contentAlignment = Alignment.Center,
                    ) { CompletionTick(done, mark) }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(listOf(info?.icon.orEmpty(), entry.title).filter { it.isNotBlank() }.joinToString(" "),
                        style = MaterialTheme.typography.titleMedium)
                    val details = listOfNotNull(
                        minute?.let { RuText.time(it) }, week?.let { tr("неделя {0}/{1}", it.first, it.second) },
                    )
                    if (details.isNotEmpty()) Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val flame = streakMotion(streak)
                if (streak > 0) Text("🔥 $streak", flame.padding(start = 8.dp), style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.tertiary)
            }
            if (info != null) com.sonnik.pin.ui.HabitWeek(info, today)
        }
    }
}

/** Раздел со строками задач. [title] = null — строки без заголовка (поле матрицы). [expandedIds] — какие раскрыты сразу (в списке человека — чужие задачи с его пунктами); [hint] — пояснение над строками, когда у раздела свои правила; [focusMenu] — есть ли в меню строки «⏱ Фокус по задаче» (в окне списка задач человека его нет, как на телефоне: он сменил бы вкладку под этим окном и закрыл карточку). [canToggle] — можно ли отметить строку (план и будущий повтор не отмечают); [notes] — дополнение к сведениям строки; [importance] — звёздочка важности в каждой строке (список квадранта матрицы). [inset] и [action] — отступ заголовка и действие в его строке ([SectionTitle]). */
internal fun LazyListScope.section(
    title: String?,
    tasks: List<TaskSnapshot>,
    data: PinData,
    today: Long,
    showDay: Boolean = false,
    collapsed: Boolean = false,
    onCollapse: ((String) -> Unit)? = null,
    expandedIds: Set<String> = emptySet(),
    hint: String? = null,
    focusMenu: Boolean = true,
    canToggle: (TaskSnapshot) -> Boolean = { true },
    /** Дополнение к сведениям строки — у каждой своё (план, будущий повтор). */
    notes: (TaskSnapshot) -> List<String> = { emptyList() },
    importance: Boolean? = null,
    dragId: String? = null,
    inset: Dp = 28.dp,
    action: SectionAction? = null,
    onToday: Boolean = false,
) {
    if (tasks.isEmpty()) return
    val key = title ?: "rows"
    if (title != null) {
        item(key = "h:$title") {
            if (onToday && onCollapse != null) {
                TodayHeading(title, tasks.size.toString(), collapsed, { onCollapse(title) },
                    Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(start = inset, end = inset, top = 6.dp),
                    action?.let { it.label to it.onClick })
            } else SectionTitle(
                (if (onCollapse != null) (if (collapsed) "▸ " else "▾ ") else "") + "$title · ${tasks.size}",
                if (title == tr("Перенесённые")) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = onCollapse?.let { { it(title) } },
                inset = inset,
                action = action,
            )
        }
    }
    if (collapsed) return
    hint?.let {
        item(key = "hint:$key") {
            Box(Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(start = inset, end = (inset - 4.dp).coerceAtLeast(0.dp), top = if (title == null) 12.dp else 2.dp, bottom = 4.dp)) {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    itemsIndexed(tasks, key = { _, task -> "$key:${task.id}" }) { index, task ->
        val entry = data.byId[task.id] ?: return@itemsIndexed
        val animation = taskRowMotion(Appearance.planner.motion, onToday)
        val part = if (onToday) TodayPart.at(index, tasks.size) else null
        val row = animation.widthIn(max = 820.dp).fillMaxWidth().padding(horizontal = 20.dp)
        val stripe = if (part != null && LocalStyle.current == PinStyle.HACKER && Feature.LISTS.on()) {
            entry.listId?.let(data.listsById::get)?.let { listColor(it.color) }
        } else null
        val checkable = canToggle(task)
        val frame = if (part == null) row.padding(vertical = 3.dp) else {
            row.todayFrame(part, 16.dp, 52.dp, stripe, task.showPriority(checkable, entry.dueDay == null))
                .background(MaterialTheme.colorScheme.surfaceContainerLow, part.shape(LocalStyle.current.cardRadius(16)))
        }
        Row(frame) {
            if (dragId != null) DragHandle(dragId, tasks, task)
            TaskCard(task, entry, data, today, showDay, canToggle = checkable, startExpanded = task.id in expandedIds, focusMenu = focusMenu, notes = notes(task), importance = importance, part = part)
        }
    }
}

@Composable
internal fun EventsCard(events: List<CalendarEvent>, today: Long) {
    Surface(shape = RoundedCornerShape(LocalStyle.current.cardRadius(20)), color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth().softCard(20.dp)) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (ev in events.take(6)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(42.dp).background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f),
                        RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                        Text(if (ev.birthday) "🎂" else ev.emoji, style = MaterialTheme.typography.titleLarge)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(ev.name, style = MaterialTheme.typography.titleMedium)
                        val date = RuText.relativeDay(ev.day, today).replaceFirstChar { it.uppercase() }
                        val age = ev.age?.let { " · $it\u00a0" + RuText.plural(it, "год", "года", "лет") }.orEmpty()
                        Text(date + age,
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
                    }
                }
            }
        }
    }
}

/** «🎂 Аня — исполнится 51» или «🎉 День народного единства». */
internal fun eventText(ev: CalendarEvent): String =
    if (ev.birthday) "🎂 ${ev.name}" + (ev.age?.let { tr(" — исполнится {0}", it) } ?: "") else "${ev.emoji} ${ev.name}"

/** Набранное в строке быстрого добавления видит и автообновление: набранная строка — начатая работа, программу не перезапускают. */
internal object QuickAddLine {
    val text = mutableStateOf("")
}

/** Поле в одну строку: вставленный многострочный текст склеивается в одну строку — через пробел, а не слитно («молоко» + новая строка + «хлеб» давало «молокохлеб»). Одни переводы строки — пустая строка. */
internal fun singleLineText(text: String): String {
    val line = text.replace(Regex("""\s*[\r\n]+\s*"""), " ")
    return if (line.isBlank()) "" else line
}

/**
 * Быстрое добавление строкой: «завтра в 18 позвонить маме !», «12 ноября отчёт #работа @дом».
 * Как на телефоне (0.89): распознанное подсвечивается, атрибуты — чипами; поправка — выпадающим списком.
 * [text] и [onText] — набранная строка; её держит вкладка («Сегодня»), а не само поле: шапка — первый элемент списка,
 * и далеко за экраном она уходит из композиции вместе со всем, что помнила.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickAddField(today: Long, text: String, onText: (String) -> Unit, rankedTags: @Composable () -> List<String> = { emptyList() }) {
    val actions = LocalActions.current
    // Автообновлению нужно только знать, набрана ли строка; сам текст живёт во вкладке и пропадает вместе с ней.
    SideEffect { QuickAddLine.text.value = text }
    var focused by remember { mutableStateOf(false) }
    val parsed = remember(text, today) { if (text.isBlank()) null else com.sonnik.pin.engine.QuickAdd.parse(text, today) }
    // Правки чипами живут, пока текст не поправили: изменил строку — разбор заново.
    var dayOverride by remember(text, today) { mutableStateOf<Long?>(null) }
    var timeOverride by remember(text, today) { mutableStateOf<Int?>(null) }
    var timeSet by remember(text, today) { mutableStateOf(false) }
    var priorityOverride by remember(text, today) { mutableStateOf<com.sonnik.pin.engine.Priority?>(null) }
    val draft = parsed?.let { p ->
        p.copy(
            day = dayOverride ?: p.day,
            timeMinutes = if (timeSet) timeOverride else p.timeMinutes,
            priority = priorityOverride ?: p.priority,
        )
    }
    // Вкладка передаст новое значение со следующим кадром, но Enter может прийти раньше.
    var latest by remember(text) { mutableStateOf(text) }
    fun changeText(value: String) {
        latest = value
        onText(value)
    }
    fun submit() {
        val d = com.sonnik.pin.engine.QuickAdd.forSubmit(latest, today, text, draft) ?: return
        actions.quickAdd(d)
        changeText("")
    }
    // Подсветка распознанного: дата/время/«!» — акцентом, теги и список — вторым акцентом. Метки считаются по тому же тексту,
    // что в поле (ключ — [text]): раньше позиции запоминались по разбору, и правка, разбор не меняющая (лишний пробел, регистр),
    // оставляла метки на старых местах — подсвечен пробел и половина тега.
    val colors = MaterialTheme.colorScheme
    val highlight = remember(text, today, colors.primary, colors.tertiary) {
        parsed?.let { p ->
            object : androidx.compose.ui.text.input.VisualTransformation {
                private val marks = com.sonnik.pin.engine.QuickAdd.marks(text, p)
                override fun filter(field: AnnotatedString) = androidx.compose.ui.text.input.TransformedText(
                    buildAnnotatedString {
                        append(field.text)
                        marks.forEach { m ->
                            // Метка, вышедшая за текст поля (вставка, правка на границе), пропускается: пустой диапазон ронял разметку.
                            val start = m.start.coerceAtMost(field.length)
                            val end = m.end.coerceAtMost(field.length)
                            if (start < end) {
                                val style = when (m.kind) {
                                    com.sonnik.pin.engine.QuickAdd.QuickMarkKind.TAG, com.sonnik.pin.engine.QuickAdd.QuickMarkKind.LIST ->
                                        SpanStyle(color = colors.tertiaryInk)
                                    else -> SpanStyle(color = colors.primaryInk)
                                }
                                addStyle(style, start, end)
                            }
                        }
                    },
                    androidx.compose.ui.text.input.OffsetMapping.Identity,
                )
            }
        } ?: androidx.compose.ui.text.input.VisualTransformation.None
    }
    Column {
        OutlinedTextField(
            value = text,
            onValueChange = { changeText(singleLineText(it)) },
            placeholder = { TodayQuickHint(phone = false) },
            trailingIcon = {
                Text("Enter ↵", style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(end = 14.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
                        .padding(horizontal = 9.dp, vertical = 5.dp))
            },
            textStyle = fieldTextStyle,
            singleLine = true,
            visualTransformation = highlight,
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) { submit(); true } else false
            },
            shape = RoundedCornerShape(LocalStyle.current.cardRadius(14)),
            colors = com.sonnik.pin.ui.quickFieldColors(),
        )
        if (Feature.TAGS.on()) com.sonnik.pin.ui.QuickTagHints(text, rankedTags, ::changeText)
        when {
            draft == null && !focused -> Unit
            draft == null -> FlowRow(Modifier.padding(start = 6.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(tr("завтра в 9 тренировка"), tr("в пятницу отчёт #работа"), tr("! срочно позвонить")).forEach { ex ->
                    QuickChip(ex, onClick = { changeText(ex) })
                }
            }
            draft.title.isBlank() -> Text(
                tr("Добавьте, что сделать"),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp, top = 4.dp),
            )
            else -> FlowRow(Modifier.padding(start = 6.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                QuickChoice(
                    com.sonnik.pin.engine.RuText.relativeDay(draft.day, today),
                    listOf(
                        tr("сегодня") to { dayOverride = today },
                        tr("завтра") to { dayOverride = today + 1 },
                        tr("послезавтра") to { dayOverride = today + 2 },
                        tr("через неделю") to { dayOverride = today + 7 },
                        tr("← на день раньше") to { dayOverride = draft.day - 1 },
                        tr("на день позже →") to { dayOverride = draft.day + 1 },
                    ),
                )
                val time = draft.timeMinutes
                QuickChoice(
                    time?.let { com.sonnik.pin.engine.RuText.time(it) } ?: tr("+ время"),
                    listOf(
                        "9:00" to { timeOverride = 9 * 60; timeSet = true },
                        "12:00" to { timeOverride = 12 * 60; timeSet = true },
                        "18:00" to { timeOverride = 18 * 60; timeSet = true },
                        tr("−1 ч") to { timeOverride = ((time ?: 9 * 60) - 60).coerceAtLeast(0); timeSet = true },
                        tr("+30 мин") to { timeOverride = ((time ?: 9 * 60) + 30).coerceAtMost(23 * 60 + 59); timeSet = true },
                        tr("без времени") to { timeOverride = null; timeSet = true },
                    ),
                )
                if (draft.priority == com.sonnik.pin.engine.Priority.HIGH) {
                    QuickChip(tr("важная"), active = true, onClick = { priorityOverride = parsed.priority })
                } else {
                    QuickChip(tr("+ важно"), onClick = { priorityOverride = com.sonnik.pin.engine.Priority.HIGH })
                }
                draft.tags.forEach { QuickChip("#$it") }
                draft.list?.let { QuickChip("@$it") }
            }
        }
    }
}

/** Чип быстрого ввода: просто подпись или кнопка (поправить атрибут, подставить пример). */
@Composable
private fun QuickChip(label: String, active: Boolean = false, onClick: (() -> Unit)? = null) {
    val shape = chipShape()
    Surface(
        shape = shape,
        modifier = Modifier.softDepth(shape, 1.dp),
        color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        onClick = onClick ?: {},
        enabled = onClick != null,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (onClick == null) MaterialTheme.colorScheme.onSurfaceVariant
            else if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

/** Чип-атрибут с выпадающими вариантами поправки — даты и времени. */
@Composable
private fun QuickChoice(current: String, options: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        QuickChip("$current  ▾", active = open, onClick = { open = true })
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (label, pick) ->
                androidx.compose.material3.DropdownMenuItem(text = { Text(label) }, onClick = { pick(); open = false })
            }
        }
    }
}
