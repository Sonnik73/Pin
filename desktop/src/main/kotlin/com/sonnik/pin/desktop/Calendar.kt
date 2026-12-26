package com.sonnik.pin.desktop

import com.sonnik.pin.ui.HeldRows
import com.sonnik.pin.ui.motionShift
import com.sonnik.pin.ui.tertiaryInk
import androidx.compose.material3.ButtonDefaults
import com.sonnik.pin.ui.PinTextButton
import com.sonnik.pin.ui.softCard
import com.sonnik.pin.ui.softDepth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.EntryList
import com.sonnik.pin.engine.CalendarEvent
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.MarkKind
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.Strings
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.tr
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle

// ---------- Календарь ----------

/** День, который выбирают, листая месяцы: в месяце с сегодняшним днём — сегодня, в другом — его первое число. */
internal fun monthPickDay(first: LocalDate, today: Long): Long {
    val t = LocalDate.ofEpochDay(today)
    return if (t.year == first.year && t.month == first.month) today else first.toEpochDay()
}

@Composable
internal fun CalendarPane(data: PinData, today: Long, jump: androidx.compose.runtime.MutableState<Long?>? = null) {
    var month by remember { mutableStateOf(LocalDate.ofEpochDay(today).withDayOfMonth(1)) }
    var selected by remember { mutableLongStateOf(today) }
    androidx.compose.runtime.LaunchedEffect(jump?.value) {
        val day = jump?.value ?: return@LaunchedEffect
        month = LocalDate.ofEpochDay(day).withDayOfMonth(1)
        selected = day
        jump.value = null
    }
    val first = month
    val gridStart = first.minusDays((first.dayOfWeek.value - 1).toLong()).toEpochDay()
    val gridEnd = gridStart + 41
    val visible = remember(data, DesktopFeatures.disabled) { data.calendarView(DesktopFeatures.disabled) }
    val marks = remember(visible, today, first) { visible.monthMarks(gridStart, gridEnd, today) }
    val events = remember(visible, first) { visible.monthEvents(gridStart, gridEnd).groupBy { it.day } }
    // Названия открытых задач — в клетках месяца; одним запросом на весь месяц.
    val openTasks = remember(visible, first, today) { monthOpenTasks(visible.dayItemsBetween(gridStart, gridEnd, today)) }

    fun selectDay(day: Long) {
        selected = day
        month = LocalDate.ofEpochDay(day).withDayOfMonth(1)
    }

    val actions = LocalActions.current
    // Новые данные из синхронизации, смена дня или месяца отменяют незавершённый жест.
    val moves = com.sonnik.pin.ui.rememberMovePrompt(visible)
    val drag = remember(visible, today, first, actions, moves) {
        CalendarDrag(today) { task, day ->
            val shown = Edits.rolled(task, today)
            moves.ask(shown, day, shown.timeMinutes) { reason ->
                actions.reschedule(shown, day, null, reason)
                selectDay(day)
            }
        }
    }

    @Composable
    fun MonthGrid(modifier: Modifier, compact: Boolean, narrow: Boolean = false) {
        Column(modifier) {
            if (narrow) Text(monthTitle(first), style = MaterialTheme.typography.titleLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!narrow) {
                    Text(
                        monthTitle(first),
                        style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.weight(1f),
                    )
                }
                PinTextButton(onClick = { month = LocalDate.ofEpochDay(today).withDayOfMonth(1); selected = today }) { Text(tr("Сегодня")) }
                // Листая месяцы, выбирают день в новом месяце: иначе выбранный оставался в прежнем (за сеткой), а панель
                // справа продолжала показывать его задачи.
                IconButton(onClick = { month = month.minusMonths(1); selected = monthPickDay(month, today) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, tr("Предыдущий месяц")) }
                IconButton(onClick = { month = month.plusMonths(1); selected = monthPickDay(month, today) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, tr("Следующий месяц")) }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth()) {
                DayOfWeek.entries.forEach { d ->
                    Text(
                        d.getDisplayName(TextStyle.SHORT_STANDALONE, Strings.locale()).replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (d.value >= 6) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).padding(if (compact) 2.dp else 6.dp),
                        maxLines = 1,
                    )
                }
            }
            val slide = Modifier.motionShift(gridStart, horizontal = true)
            for (week in 0 until 6) {
                Row(Modifier.fillMaxWidth().weight(1f).then(slide)) {
                    for (dow in 0 until 7) {
                        val day = gridStart + week * 7 + dow
                        val date = LocalDate.ofEpochDay(day)
                        DayCell(
                            date = date,
                            compact = compact,
                            inMonth = date.month == first.month,
                            isToday = day == today,
                            isSelected = day == selected,
                            marks = marks[day],
                            events = events[day].orEmpty(),
                            tasks = openTasks[day].orEmpty(),
                            onClick = { selectDay(day) },
                            modifier = Modifier.weight(1f).fillMaxHeight().onGloballyPositioned { drag.cells[day] = it },
                            drag = drag,
                        )
                    }
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { drag.pane = it }) {
        val details = events[selected].orEmpty()
        val minGrid = with(LocalDensity.current) { 336.dp + MaterialTheme.typography.labelSmall.lineHeight.toDp() * 6 }
        if (maxWidth >= 860.dp) {
            val availableHeight = maxHeight - 40.dp
            Row(Modifier.fillMaxSize().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                MonthGrid(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())
                        .height(availableHeight.coerceAtLeast(minGrid)),
                    compact = availableHeight < minGrid + 110.dp,
                )
                DayDetails(visible, selected, today, details, Modifier.width(380.dp).fillMaxHeight(), drag)
            }
        } else {
            // Сетка и список дня друг под другом. В низком окне можно прокрутить их вместе.
            val narrow = maxWidth < 420.dp
            val gridHeight = if (narrow) minGrid + 32.dp else minGrid
            val dayHeight = (maxHeight - gridHeight - 36.dp).coerceAtLeast(220.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
                MonthGrid(Modifier.fillMaxWidth().height(gridHeight), compact = true, narrow = narrow)
                Spacer(Modifier.height(12.dp))
                DayDetails(visible, selected, today, details, Modifier.fillMaxWidth().height(dayHeight), drag)
            }
        }
        CalendarDragPreview(drag)
    }
}

/** Сколько строк текста бывает в клетке месяца — не больше трёх, включая строку «+N» за не влезшим. */
internal const val MONTH_CELL_LINES = 3

/**
 * Открытые задачи по дням сетки месяца — названиями в клетках. Дни рождения и праздники — не задачи (они идут строками
 * событий над задачами), будущие повторы и выполненное — тоже: в клетке пишут только то, что стоит на этот день. Внутри дня
 * важные и утренние первыми — как в панели дня.
 */
internal fun monthOpenTasks(items: List<PinData.DayItem>): Map<Long, List<EntryEntity>> =
    items
        .filter { it.kind == MarkKind.OPEN && (it.entry.entryType == EntryType.ONE_TIME || it.entry.entryType == EntryType.RECURRING) }
        .groupBy({ it.day }, { it.entry })
        .mapValues { (_, entries) -> entries.sortedWith(compareByDescending<EntryEntity> { it.priority }.thenBy { it.timeMinutes ?: Int.MAX_VALUE }) }

/**
 * Строки текста клетки месяца: сначала события ([events], до двух), затем задачи ([tasks]) — всего не больше [room], столько
 * строк влезает в клетку. Что не влезло — строкой «+N» на месте последней строки: то, что стояло бы на ней, тоже не влезло.
 */
internal fun <T> monthCellLines(events: List<T>, tasks: List<T>, room: Int, overflow: (Int) -> T): List<T> {
    val shownEvents = events.take(minOf(2, room))
    var hidden = events.size - shownEvents.size
    val shownTasks = tasks.take((room - shownEvents.size).coerceAtLeast(0))
    hidden += tasks.size - shownTasks.size
    val lines = (shownEvents + shownTasks).toMutableList()
    if (hidden > 0) {
        if (lines.size >= room && lines.isNotEmpty()) {
            lines.removeAt(lines.size - 1)
            hidden++
        }
        lines += overflow(hidden)
    }
    return lines
}

private data class MonthLine(val text: String, val task: EntryEntity? = null)

/** Клетка месяца: число, до трёх строк текста (события и открытые задачи дня), точки — что ещё стоит на день. */
@Composable
internal fun DayCell(
    date: LocalDate,
    inMonth: Boolean,
    isToday: Boolean,
    isSelected: Boolean,
    marks: com.sonnik.pin.engine.DayMarks?,
    events: List<CalendarEvent>,
    /** Открытые задачи дня — названиями в клетке; в порядке [monthOpenTasks]. */
    tasks: List<EntryEntity>,
    onClick: () -> Unit,
    modifier: Modifier,
    drag: CalendarDrag,
    compact: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val day = date.toEpochDay()
    val target = drag.target == day
    val weekend = date.dayOfWeek.value >= 6
    BoxWithConstraints(
        modifier
            .padding(2.dp)
            .then(if (target) Modifier.border(2.dp, scheme.primary, RoundedCornerShape(12.dp)) else Modifier)
            .then(if (isSelected) Modifier.softCard(12.dp) else Modifier)
            .clip(RoundedCornerShape(12.dp))
            .background(when {
                target -> scheme.primaryContainer
                isSelected -> scheme.primaryContainer.copy(alpha = 0.6f)
                else -> scheme.surfaceContainerLow.copy(alpha = if (inMonth) 1f else 0.4f)
            })
            .clickable(onClick = onClick)
            .padding(if (compact) 1.dp else 6.dp),
    ) {
        // Между числом и точками оставляем хотя бы одну строку даже в компактной сетке.
        val lineHeight = with(LocalDensity.current) { MaterialTheme.typography.labelSmall.lineHeight.toDp() }
        val room = ((maxHeight - (if (compact) 32.dp else 36.dp)) / lineHeight).toInt().coerceIn(1, MONTH_CELL_LINES)
        val lines = monthCellLines(
            events.map { ev -> MonthLine((if (ev.birthday) "🎂 " else ev.emoji + " ") + ev.name) },
            tasks.map { MonthLine(it.title, it) }, room,
        ) { MonthLine("+$it") }
        // Если события и счётчик заняли всё место, оставляем название первой задачи для перетаскивания.
        val short = tasks.isNotEmpty() && lines.none { it.task != null }
        val shown = if (short) lines.dropLast(1) + MonthLine(tasks.first().title, tasks.first()) else lines
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(if (compact) 24.dp else 28.dp).then(if (isToday) Modifier.softDepth(CircleShape, 2.dp) else Modifier).clip(CircleShape).background(if (isToday) scheme.primary else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        date.dayOfMonth.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        color = when {
                            isToday -> scheme.onPrimary
                            target -> scheme.onPrimaryContainer
                            !inMonth -> scheme.onSurfaceVariant.copy(alpha = 0.7f)
                            marks?.holiday == true || weekend -> scheme.primary
                            else -> scheme.onSurface
                        },
                    )
                }
                Spacer(Modifier.weight(1f))
                if (marks?.important == true) Text("!", color = scheme.primary, style = MaterialTheme.typography.labelLarge)
                if (marks?.birthday == true && room == 1 && (short || events.size > 1)) Text("🎂", style = MaterialTheme.typography.labelMedium)
                if (short) Text("+${events.size + tasks.size - shown.size}", style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            shown.forEach { line ->
                Text(
                    line.text,
                    modifier = if (line.task == null) Modifier else Modifier.fillMaxWidth().dragCalendarTask(drag, line.task, day),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (target) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.weight(1f))
            Row(
                modifier = if (compact) Modifier.padding(start = 6.dp, bottom = 3.dp) else Modifier,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
            ) {
                marks?.dots.orEmpty().forEach { kind ->
                    Box(
                        Modifier.size(if (compact) 5.dp else 8.dp).clip(CircleShape).background(
                            when (kind) {
                                MarkKind.OPEN -> scheme.primary
                                MarkKind.PROJECTED -> scheme.primary.copy(alpha = 0.35f)
                                MarkKind.DONE -> scheme.onSurfaceVariant.copy(alpha = 0.5f)
                            },
                        ),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DayDetails(data: PinData, day: Long, today: Long, events: List<CalendarEvent>, modifier: Modifier, drag: CalendarDrag) {
    val live = remember(data, day, today) {
        data.dayItemsBetween(day, day, today)
            .filter { it.entry.entryType != EntryType.HOLIDAY && it.entry.entryType != EntryType.BIRTHDAY }
            .sortedWith(compareBy({ it.kind.ordinal }, { -it.entry.priority }, { it.entry.timeMinutes ?: Int.MAX_VALUE }))
    }
    HeldRows(live, day) { items ->
        Surface(modifier.softCard(20.dp), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    com.sonnik.pin.ui.JournalButton(day)
                    Text(longDate(day), style = MaterialTheme.typography.titleLarge)
                    val rel = RuText.relativeDay(day, today)
                    if (day - today in -1L..2L) Text(rel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val actions = LocalActions.current
                    // Задачи этого дня — окном списка, строками «Сегодня» (как на телефоне): так с Windows открываются и записи
                    // дня, и раздел «Будущие повторы». Счётчик — тем же правилом, что раскладывает список ([EntryList.rows]).
                    val tasks = remember(data, day, today) {
                        EntryList(EntryList.Kind.DAY, day.toString()).rows(data.entries, today) { Edits.rolled(it, today) }.size
                    }
                    // В узком окне ссылка на список дня может перейти на следующую строку.
                    FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        val label = if (day < today) tr("+ Задача на сегодня") else tr("+ Задача на этот день")
                        PaneAddButton(label.removePrefix("+ "), contentPadding = ButtonDefaults.TextButtonContentPadding) {
                            actions.add(maxOf(day, today))
                        }
                        if (tasks > 0) {
                            PinTextButton(onClick = { actions.openEntryList(EntryList(EntryList.Kind.DAY, day.toString())) }) {
                                Text(tr("Задачи · {0} →", tasks))
                            }
                        }
                    }
                }
                items(events) { ev -> Text(eventText(ev), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiaryInk) }
                if (items.isEmpty() && events.isEmpty()) {
                    item { Text(tr("Ничего не запланировано"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                items(items, key = { "${it.kind}:${it.entry.id}" }) { item ->
                    val snap = item.entry.toSnapshot()?.copy(
                        currentDay = day,
                        status = if (item.kind == MarkKind.DONE) TaskStatus.DONE else TaskStatus.OPEN,
                        rollovers = if (item.kind == MarkKind.OPEN) item.entry.rollovers else 0,
                    ) ?: return@items
                    Column(if (item.kind == MarkKind.OPEN) Modifier.dragCalendarTask(drag, item.entry, day) else Modifier) {
                        if (item.kind == MarkKind.PROJECTED) {
                            Text(tr("повтор"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
                        }
                        TaskCard(
                            snap, item.entry, data, today,
                            canToggle = item.kind == MarkKind.OPEN || (item.kind == MarkKind.DONE && item.entry.completedDay == day),
                        )
                    }
                }
            }
        }
    }
}
