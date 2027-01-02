package com.sonnik.pin.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.TopAppBarDefaults
import com.sonnik.pin.engine.HelpTopic
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import com.sonnik.pin.engine.Priority
import java.time.ZoneId
import com.sonnik.pin.engine.PhoneEvents
import com.sonnik.pin.engine.PhoneEvent
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.toMoment
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.EntryList
import com.sonnik.pin.data.JournalEntity
import com.sonnik.pin.data.openByDay
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Heat
import com.sonnik.pin.engine.Occasions
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.tr
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/** Что лежит в одном дне календаря. */
private sealed interface DayItem {
    val entry: EntryEntity

    /** Открытая задача (или текущий повтор периодической). */
    data class Open(override val entry: EntryEntity) : DayItem

    /** Будущий повтор периодической задачи — ещё не наступил, отметить нельзя. */
    data class Projected(override val entry: EntryEntity) : DayItem

    /** Выполнено в этот день. */
    data class Done(override val entry: EntryEntity, val event: JournalEntity) : DayItem

    /** Важная дата с напоминанием: сам день или очередная годовщина («1 год с этого дня»). */
    data class Moment(override val entry: EntryEntity, val note: String) : DayItem
}

// Геттеры, а не val: язык меняется в настройках при работающем приложении.
private val MONTHS: List<String>
    get() = listOf(
        tr("Январь"), tr("Февраль"), tr("Март"), tr("Апрель"), tr("Май"), tr("Июнь"),
        tr("Июль"), tr("Август"), tr("Сентябрь"), tr("Октябрь"), tr("Ноябрь"), tr("Декабрь"),
    )
private val WEEKDAYS: List<String>
    get() = listOf(tr("пн"), tr("вт"), tr("ср"), tr("чт"), tr("пт"), tr("сб"), tr("вс"))

/**
 * Куда при листании месяцев переходит выделенный день: на то же число в показанном месяце [shown], а в коротком месяце —
 * на последнее число (31 января → 28 февраля). Выделение всегда остаётся в месяце, который стоит в сетке.
 */
internal fun monthShift(selected: Long, shown: LocalDate): Long =
    shown.withDayOfMonth(minOf(LocalDate.ofEpochDay(selected).dayOfMonth, shown.lengthOfMonth())).toEpochDay()

/** Полные недели от понедельника до воскресенья, включая оба края месяца. */
internal fun calendarDays(month: LocalDate): LongRange {
    val first = month.withDayOfMonth(1)
    val last = month.withDayOfMonth(month.lengthOfMonth())
    return Heat.weekOf(first.toEpochDay()).first..Heat.weekOf(last.toEpochDay()).last
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(
    ui: PinUi,
    doneBetween: (Long, Long) -> Flow<List<JournalEntity>>,
    onOpen: (String) -> Unit,
    onAdd: (Long) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onSettings: () -> Unit,
    phoneEvents: suspend (Long, Long) -> List<PhoneEvent> = { _, _ -> emptyList() },
    onPhoneEvent: (PhoneEvent) -> Unit = {},
    onBodyChange: (String, String) -> Unit = { _, _ -> },
    jumpTo: Long? = null,
    onJumped: () -> Unit = {},
) {
    var selected by rememberSaveable { mutableLongStateOf(ui.today) }
    var monthStart by rememberSaveable { mutableLongStateOf(LocalDate.ofEpochDay(ui.today).withDayOfMonth(1).toEpochDay()) }
    LaunchedEffect(jumpTo) {
        val day = jumpTo ?: return@LaunchedEffect
        selected = day
        monthStart = LocalDate.ofEpochDay(day).withDayOfMonth(1).toEpochDay()
        onJumped()
    }
    var weekMode by rememberSaveable { mutableStateOf(false) }
    val month = LocalDate.ofEpochDay(monthStart)
    val monthEnd = month.withDayOfMonth(month.lengthOfMonth()).toEpochDay()
    // Месяц или неделя; данные берём с запасом в неделю по краям — неделя может заходить в соседний месяц, — и непременно
    // для выделенного дня: панель дня показывает именно его, и без его данных она оставалась озаглавлена днём, в котором
    // «ничего не запланировано». Диапазон меняется только при листании, не при выборе дня внутри месяца.
    val rangeFrom = minOf(monthStart - 7, selected)
    val rangeTo = maxOf(monthEnd + 7, selected)
    val doneFlow = remember(rangeFrom, rangeTo) { doneBetween(rangeFrom, rangeTo) }
    val done by doneFlow.collectAsState(initial = emptyList())
    val disabled = LocalDisabledFeatures.current
    val items = remember(ui, done, rangeFrom, rangeTo, disabled) {
        itemsByDay(ui, done, rangeFrom, rangeTo).mapValues { (_, rows) ->
            rows.filter { com.sonnik.pin.engine.Feature.visible(it.entry.entryType, disabled) }
        }
    }
    // События телефона перечитываются при смене месяца и при возврате в приложение.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    // Пояс — текущий на каждый возврат в приложение: после перелёта события телефона раскладываются по дням по новому поясу.
    val zone = remember(ui.today, resumes) { ZoneId.systemDefault() }
    val phone by produceState(emptyMap<Long, List<PhoneEvent>>(), rangeFrom, rangeTo, resumes, zone) {
        value = PhoneEvents.byDay(phoneEvents(rangeFrom, rangeTo), zone, rangeFrom, rangeTo)
    }

    val week = Heat.weekOf(selected)
    fun go(step: Int) {
        val picked = LocalDate.ofEpochDay(selected)
        if (weekMode) {
            selected = picked.plusDays(7L * step).toEpochDay()
            monthStart = LocalDate.ofEpochDay(selected).withDayOfMonth(1).toEpochDay()
        } else {
            val shown = month.plusMonths(step.toLong())
            monthStart = shown.toEpochDay()
            // Выделение уходит в показанный месяц: панель дня всегда о дне из сетки, и «Задача» добавляет на видимый день.
            selected = monthShift(selected, shown)
        }
    }
    val title = if (weekMode) {
        val a = LocalDate.ofEpochDay(week.first)
        val b = LocalDate.ofEpochDay(week.last)
        // Дни одного месяца: «10–16 ноября», по-английски «November 10–16» — месяц ставит ядро (RuText.daysOfMonth через monthName).
        if (a.month == b.month) RuText.daysOfMonth(a.dayOfMonth, b.dayOfMonth, b.monthValue)
        else "${RuText.dayMonth(a.dayOfMonth, a.monthValue)} – ${RuText.dayMonth(b.dayOfMonth, b.monthValue)}"
    } else {
        "${MONTHS[month.monthValue - 1]} ${month.year}"
    }
    val sheet = androidx.compose.material3.rememberBottomSheetScaffoldState()

    // «Календарь без прокрутки»: панель дня поднимается ровно до подсказок под сеткой (высота сетки меряется).
    val fit = com.sonnik.pin.engine.Feature.CALENDAR_FIT.on()
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Где кончаются подсказки — от верха экрана вкладки (в пикселях окна); меряется после раскладки.
    var screenTop by remember { mutableFloatStateOf(0f) }
    var bodyTop by remember { mutableFloatStateOf(0f) }
    var gridPx by remember { mutableIntStateOf(0) }

    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier.fillMaxSize().onGloballyPositioned { screenTop = it.boundsInWindow().top },
    ) {
    // Высота от верха вкладки до низа подсказок: шапка (до тела) + сетка с подсказками. От прокрутки не зависит.
    val gridHeight = if (gridPx == 0) 0.dp else with(density) { ((bodyTop - screenTop).coerceAtLeast(0f) + gridPx).toDp() }
    val fitPeek = maxHeight - gridHeight - 8.dp
    // Сетка с подсказками не помещается (маленький экран, крупный шрифт) — остаётся прокрутка, как раньше.
    val fits = fit && gridHeight > 0.dp && fitPeek >= 120.dp
    // Панель дня: в режиме недели — почти весь экран, в режиме месяца — под сеткой; тянется вверх. На низком окне (режим
    // разделённого экрана) панели оставляется минимум места — иначе она уходит за экран целиком.
    val peek = when {
        fits -> fitPeek
        weekMode -> (maxHeight - 230.dp).coerceAtLeast(120.dp)
        else -> (maxHeight * 0.36f).coerceAtLeast(150.dp)
    }
    androidx.compose.material3.BottomSheetScaffold(
        scaffoldState = sheet,
        sheetPeekHeight = peek,
        sheetContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        topBar = {
            val controls: @Composable () -> Unit = {
                IconButton(onClick = { go(-1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = if (weekMode) tr("Предыдущая неделя") else tr("Предыдущий месяц"))
                }
                IconButton(onClick = { go(1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = if (weekMode) tr("Следующая неделя") else tr("Следующий месяц"))
                }
                HelpButton(HelpTopic.CALENDAR)
                IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, contentDescription = tr("Настройки")) }
            }
            // На узком экране месяц или интервал недели конкурирует с четырьмя кнопками.
            if (maxWidth - 212.dp < 102.dp * density.fontScale || density.fontScale > 1.3f) {
                Column(Modifier.fillMaxWidth().windowInsetsPadding(TopAppBarDefaults.windowInsets)) {
                    Text(title, Modifier.padding(horizontal = 16.dp), fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { controls() }
                }
            } else TopAppBar(
                title = {
                    Text(title, fontWeight = FontWeight.SemiBold, maxLines = 2,
                        style = if (maxWidth < 398.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                },
                actions = { controls() },
            )
        },
        sheetContent = {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(RuText.headline(selected), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                AddEntryButton(tr("Задача")) { onAdd(maxOf(selected, ui.today)) }
            }
            // Задачи дня — списком строк «Сегодня» ([ListStack]): панель показывает день одним взглядом — события телефона,
            // праздники и выполненное вперемешку, — а список даёт задачи дня с галочкой, свайпами и «Не получилось». Вход стоит
            // над списком панели: виден, как только панель открылась, каким бы длинным ни был день. Счётчик считает то же
            // правило, что панель и список; без задач строки нет.
            val openList = LocalEntryLists.current
            JournalButton(selected)
            val dayTasks = remember(ui, selected) { EntryList(EntryList.Kind.DAY, "$selected").rows(ui.entries.values, ui.today).size }
            if (dayTasks > 0) {
                Row(
                    Modifier.fillMaxWidth().clickable(onClickLabel = tr("Открыть задачи дня")) { openList(EntryList(EntryList.Kind.DAY, "$selected").code()) }.padding(start = 20.dp, end = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(tr("Задачи · {0}", dayTasks), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val hold = remember(selected) { ListHold() }
            val dayItems = hold.settled(items[selected].orEmpty())
            val animate = LocalPlanner.current.motion
            val dayPhone = phone[selected].orEmpty()
            LazyColumn(Modifier.fillMaxWidth().heightIn(min = peek), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (dayItems.isEmpty() && dayPhone.isEmpty()) {
                    item {
                        Text(
                            tr("Ничего не запланировано."),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }
                }
                items(dayPhone, key = { "phone-${it.id}-${it.begin}" }) { e ->
                    PhoneEventRow(e, PhoneEvents.describe(e, selected, zone)) { onPhoneEvent(e) }
                }
                items(dayItems, key = { "${it::class.simpleName}-${it.entry.id}-${(it as? DayItem.Done)?.event?.id}" }) { item ->
                    DayItemRow(item, ui.today, selected, onOpen = { onOpen(item.entry.id) }, onToggle = { id, checked ->
                        if (animate && checked) hold.hold()
                        onToggle(id, checked)
                    }, onBody = { onBodyChange(item.entry.id, it) })
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize()
                .onGloballyPositioned { bodyTop = it.boundsInWindow().top }
                .then(if (fits) Modifier else Modifier.verticalScroll(rememberScrollState())),
        ) {
          // Горизонт у нижнего края сетки, иначе его полностью закроет выдвижная панель дня.
          Column(Modifier.fillMaxWidth().onSizeChanged { gridPx = it.height }.wallpaper()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                    listOf(false to tr("Месяц"), true to tr("Неделя")).forEachIndexed { i, (w, label) ->
                        SegmentedButton(
                            selected = weekMode == w,
                            onClick = { weekMode = w },
                            shape = segmentShape(i, 2),
                            icon = {},
                        ) { Text(label, maxLines = 1) }
                    }
                }
                val todayMonth = LocalDate.ofEpochDay(ui.today).withDayOfMonth(1).toEpochDay()
                if (monthStart != todayMonth || selected != ui.today) {
                    PinTextButton(onClick = { monthStart = todayMonth; selected = ui.today }) { Text(tr("Сегодня")) }
                }
            }
            // Свайп по сетке листает месяцы (или недели).
            var drag by remember { mutableFloatStateOf(0f) }
            val threshold = with(androidx.compose.ui.platform.LocalDensity.current) { 64.dp.toPx() }
            Box(
                Modifier.pointerInput(weekMode, monthStart) {
                    detectHorizontalDragGestures(
                        onDragStart = { drag = 0f },
                        onDragEnd = {
                            if (drag > threshold) go(-1) else if (drag < -threshold) go(1)
                            drag = 0f
                        },
                        onHorizontalDrag = { _, dx -> drag += dx },
                    )
                },
            ) {
                MonthGrid(month, ui.today, selected, items, phone, week = if (weekMode) week else null) {
                    selected = it
                    val m = LocalDate.ofEpochDay(it).withDayOfMonth(1).toEpochDay()
                    if (m != monthStart) monthStart = m
                }
            }
            CalendarLegend(phone.isNotEmpty())
          }
            if (!fits) Spacer(Modifier.height(peek))
        }
    }
    }
}

private fun itemsByDay(ui: PinUi, done: List<JournalEntity>, from: Long, to: Long): Map<Long, List<DayItem>> {
    val result = HashMap<Long, MutableList<DayItem>>()
    fun add(day: Long, item: DayItem) {
        if (day in from..to) result.getOrPut(day) { ArrayList() } += item
    }
    // Открытая запись — на своём дне, периодическая — ещё и будущими повторами. То же правило, что считает задачи дня
    // для списка «Задачи · N» ([EntryList.rows]): панель и счётчик не разойдутся.
    for ((day, placed) in openByDay(ui.entries.values, from, to)) {
        for (p in placed) add(day, if (p.projected) DayItem.Projected(p.entry) else DayItem.Open(p.entry))
    }
    // Важные даты «каждый год/месяц/неделю» — в их дни, как дни рождения.
    for (entry in ui.entries.values) {
        val m = entry.toMoment() ?: continue
        for (d in com.sonnik.pin.engine.Moments.calendarDays(m, from, to)) add(d, DayItem.Moment(entry, com.sonnik.pin.engine.Moments.calendarNote(m, d)))
    }
    // Привычка в день — одна строка, даже если в журнале две отметки (например, с двух устройств).
    for (event in done.distinctBy { if (ui.entries[it.entryId]?.entryType == EntryType.HABIT) "${it.entryId}/${it.day}" else "e${it.id}" }) {
        val entry = ui.entries[event.entryId] ?: continue
        add(event.day, DayItem.Done(entry, event))
    }
    return result.mapValues { (_, list) ->
        list.sortedWith(
            compareBy<DayItem> { if (it is DayItem.Done) 1 else 0 }
                .thenByDescending { it.entry.priority }
                .thenBy { it.entry.timeMinutes ?: Int.MAX_VALUE },
        )
    }
}

@Composable
private fun MonthGrid(
    month: LocalDate,
    today: Long,
    selected: Long,
    items: Map<Long, List<DayItem>>,
    phone: Map<Long, List<PhoneEvent>>,
    week: LongRange? = null,
    onSelect: (Long) -> Unit,
) {
    val days = week ?: calendarDays(month)
    Column(Modifier.padding(horizontal = 12.dp).motionShift(days.first, horizontal = true)) {
        Row(Modifier.fillMaxWidth()) {
            WEEKDAYS.forEachIndexed { i, name ->
                Text(
                    if (LocalDensity.current.fontScale > 1.35f) name.take(2) else name,
                    modifier = Modifier.weight(1f).padding(vertical = 6.dp).semantics { contentDescription = name },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (i >= 5) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
        for (start in days step 7) {
            Row(Modifier.fillMaxWidth()) {
                for (day in start..start + 6) {
                    val date = LocalDate.ofEpochDay(day)
                    DayCell(
                        date.dayOfMonth, date.month == month.month, day == today, day == selected,
                        items[day].orEmpty(), !phone[day].isNullOrEmpty(), Modifier.weight(1f),
                    ) { onSelect(day) }
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    dom: Int, inMonth: Boolean, isToday: Boolean, isSelected: Boolean,
    items: List<DayItem>, hasPhone: Boolean, modifier: Modifier, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // Тепловая карта: чем больше дел в день, тем заметнее подкраска клетки.
    // Будущие повторы не считаем: ежедневная зарядка иначе красит весь месяц одинаково.
    val open = items.filter {
        it is DayItem.Open && (it.entry.entryType == EntryType.ONE_TIME || it.entry.entryType == EntryType.RECURRING)
    }
    val heat = Heat.alpha(Heat.level(open.size))
    val background = if (isSelected) colors.primary else colors.primary.copy(alpha = heat)
    // Праздник — красное число, как в бумажном календаре.
    // Красное число — только у выходных (и своих праздников); памятные и военные даты видны в списке дня.
    val holiday = items.any {
        it.entry.entryType == EntryType.HOLIDAY && it !is DayItem.Done &&
            com.sonnik.pin.engine.Holidays.kindOf(it.entry.id) == com.sonnik.pin.engine.HolidayKind.DAY_OFF
    }
    val textColor = when {
        isSelected -> colors.onPrimary
        holiday -> HolidayRed
        !inMonth && !isToday -> colors.onSurfaceVariant.copy(alpha = 0.65f)
        else -> colors.onSurface
    }
    val diameter = with(androidx.compose.ui.platform.LocalDensity.current) {
        (MaterialTheme.typography.bodyMedium.lineHeight.toDp() + 14.dp).coerceAtLeast(36.dp)
    }
    Column(
        modifier.clickable(onClick = onClick).padding(horizontal = 1.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier
                .size(diameter)
                .then(if (isSelected) Modifier.softDepth(CircleShape, 3.dp) else Modifier)
                .background(background, CircleShape)
                .then(if (isToday && !isSelected) Modifier.border(1.5.dp, colors.primary, CircleShape) else Modifier),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                dom.toString(),
                color = textColor,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isToday || holiday) FontWeight.Bold else null,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.height(12.dp),
            ) {
                // День рождения — тортик, он заметен на любом фоне; остальное — точки (не больше трёх).
                if (items.any { it.entry.entryType == EntryType.BIRTHDAY }) {
                    Text("🎂", fontSize = 10.sp, lineHeight = 11.sp)
                } else if (items.any { it is DayItem.Moment }) {
                    Text("📍", fontSize = 9.sp, lineHeight = 11.sp)
                }
                // Важная невыполненная задача — красный «!» перед точками.
                val tasks = items.filter { it.entry.entryType != EntryType.HABIT && it !is DayItem.Moment }
                // День рождения — не «важная задача»: у него свой значок 🎂.
                val important = tasks.any {
                    it !is DayItem.Done && it.entry.entryPriority == Priority.HIGH &&
                        it.entry.entryType != EntryType.HOLIDAY && it.entry.entryType != EntryType.BIRTHDAY
                }
                if (important) {
                    Text(
                        "!",
                        fontSize = 11.sp,
                        lineHeight = 11.sp,
                        fontWeight = FontWeight.Black,
                        color = if (isSelected) colors.onPrimary else ImportantColor,
                    )
                }
                val dots = tasks.filter { it.entry.entryType != EntryType.BIRTHDAY && it.entry.entryType != EntryType.HOLIDAY }.take(if (important) 2 else 3).map {
                    when (it) {
                        is DayItem.Open -> if (isSelected) colors.onPrimary else colors.primary
                        is DayItem.Projected -> if (isSelected) colors.onPrimary.copy(alpha = 0.6f) else colors.tertiary
                        is DayItem.Done -> if (isSelected) colors.onPrimary.copy(alpha = 0.6f) else colors.outline
                        is DayItem.Moment -> colors.tertiary
                    }
                }
                dots.forEach { Box(Modifier.size(6.dp).background(it, CircleShape)) }
                // Событие календаря телефона — квадратик, чтобы не путать с задачами.
                if (hasPhone) {
                    Box(Modifier.size(6.dp).background(if (isSelected) colors.onPrimary else PhoneColor, RoundedCornerShape(1.dp)))
                }
            }
        }
        // Первая открытая задача в порядке панели дня. Одинаковая высота и у пустых дней.
        Text(
            open.firstOrNull()?.entry?.title.orEmpty(),
            style = MaterialTheme.typography.labelSmall,
            lineHeight = 14.sp,
            color = if (isSelected) colors.primary else colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Цвет праздничного числа: красный в светлой теме, мягче — в тёмной. */
private val HolidayRed: Color
    @Composable get() = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color(0xFFFF8A80) else Color(0xFFD32F2F)

/** Метка важной задачи: тот же красный, что у праздничного числа, но заметнее точек. */
private val ImportantColor: Color
    @Composable get() = HolidayRed

/** Цвет событий календаря телефона — бирюзовый, отдельно от задач, повторов и праздников. */
private val PhoneColor: Color
    @Composable get() = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color(0xFF4DD0C4) else Color(0xFF00897B)

@Composable
private fun PhoneEventRow(e: PhoneEvent, time: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 8.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(12.dp).background(e.color?.let { Color(it) } ?: PhoneColor, RoundedCornerShape(3.dp)))
        }
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            Text(e.title, color = MaterialTheme.colorScheme.onSurface)
            Text(
                listOf(time, "📅 " + e.calendar.ifBlank { tr("календарь") }).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CalendarLegend(phone: Boolean) {
    val colors = MaterialTheme.colorScheme
    @Composable
    fun dot(color: Color, label: String) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).background(color, CircleShape))
            Text(" $label", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        dot(colors.primary, tr("задача"))
        dot(colors.tertiary, tr("повтор"))
        dot(colors.outline, tr("сделано"))
        if (phone) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).background(PhoneColor, RoundedCornerShape(1.dp)))
                Text(" " + tr("календарь телефона"), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
        Row {
            Text("!", style = MaterialTheme.typography.labelSmall, color = ImportantColor, fontWeight = FontWeight.Black)
            Text(" " + tr("важная"), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
        Text(tr("🎂 день рождения"), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        Row {
            Text("12", style = MaterialTheme.typography.labelSmall, color = HolidayRed, fontWeight = FontWeight.Bold)
            Text(" " + tr("праздник"), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun DayItemRow(item: DayItem, today: Long, day: Long, onOpen: () -> Unit, onToggle: (String, Boolean) -> Unit, onBody: (String) -> Unit) {
    val entry = item.entry
    var expanded by rememberSaveable(entry.id, item::class.simpleName) { mutableStateOf(false) }
    // Отметка ставится сразу, а строка на мгновение «уходит»: пока запись не ответила (строка не сменилась), второе нажатие
    // по галочке не отправляется — двойное нажатие иначе закрывало бы два повтора периодической задачи (так же, как [TaskRow]).
    var completing by remember(entry.id, item::class.simpleName) { mutableStateOf(false) }
    LaunchedEffect(completing) {
        // Правило отказало, и данные не изменились: галочка снимается сама.
        if (completing) {
            kotlinx.coroutines.delay(REJECT_RESET_MS)
            completing = false
        }
    }
    // Подпункты раскрываются только у задачи, которую ещё можно отметить; будущие повторы и выполненное — только смотреть.
    val canExpand = item is DayItem.Open && entry.entryType != EntryType.HOLIDAY && entry.entryType != EntryType.BIRTHDAY
    PinCard(
        Modifier.padding(horizontal = 12.dp, vertical = 3.dp),
        color = if (item is DayItem.Open) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        important = item is DayItem.Open && !completing && entry.entryPriority == Priority.HIGH && Assignments.isOpenTask(entry),
    ) {
    Column {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 4.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (item) {
            is DayItem.Open -> if (entry.entryType == EntryType.HOLIDAY) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Text(com.sonnik.pin.engine.Holidays.kindOf(entry.id).emoji) }
            } else {
                // Повторное нажатие, пока строка «уходится», игнорируется: желаемое состояние уже отправлено.
                RoundCheck(completing, { checked -> if (checked && !completing) { completing = true; onToggle(entry.id, true) } }, if (entry.entryPriority == Priority.HIGH) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, entry.title)
            }
            is DayItem.Done -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                if (entry.entryType == EntryType.HABIT) Text("🔥") else Checkbox(checked = true, onCheckedChange = null, enabled = false)
            }
            is DayItem.Projected -> Spacer(Modifier.size(48.dp))
            is DayItem.Moment -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Text("📍") }
        }
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            val habit = entry.entryType == EntryType.HABIT
            TaskTitle(
                (if (item !is DayItem.Done && entry.entryPriority == Priority.HIGH && entry.entryType != EntryType.BIRTHDAY) "❗ " else "") + entry.title,
                done = (item is DayItem.Done && !habit) || completing,
                color = if (item is DayItem.Open) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Ответственные — меткой в строке, как на «Сегодня». «Люди» выключены или человек удалён — метки нет.
            val lookup = LocalPeople.current
            val responsible = if (com.sonnik.pin.engine.Feature.PEOPLE.on()) entry.personIdList.mapNotNull(lookup::nameOf) else emptyList()
            val meta = buildList {
                if (habit) add(tr("привычка выполнена"))
                if (item !is DayItem.Done && entry.entryPriority == Priority.HIGH && entry.entryType != EntryType.BIRTHDAY) add(tr("важно"))
                // У привычки время — это напоминание, а не срок.
                if (!habit) entry.timeMinutes?.let { add(RuText.time(it)) }
                if (responsible.isNotEmpty()) add("👤 " + responsible.joinToString(", "))
                if (entry.entryType == EntryType.RECURRING) entry.rule?.let { add("↻ " + RepeatRule.describe(it)) }
                if (entry.entryType == EntryType.HOLIDAY) {
                    add(com.sonnik.pin.engine.Holidays.byEntryId(entry.id)?.kind?.title ?: tr("праздник"))
                }
                if (entry.entryType == EntryType.BIRTHDAY) {
                    add(tr("🎂 день рождения") + (Occasions.ageOn(entry.birthYear, day)?.let { ", $it ${RuText.plural(it, "год", "года", "лет")}" } ?: ""))
                }
                if (item is DayItem.Projected) add(tr("будущий повтор"))
                if (item is DayItem.Moment) add(item.note)
                if (item is DayItem.Open && entry.rollovers > 0) add(RuText.rollovers(entry.rollovers))
                if (item is DayItem.Done && !item.event.onTime) add(tr("с опозданием"))
            }
            if (meta.isNotEmpty()) {
                Text(meta.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (canExpand) BodyToggle(entry.body, expanded, { expanded = it }, Modifier.padding(top = 2.dp))
            AttachmentButton(com.sonnik.pin.engine.Attachments.parse(entry.attachments), LocalOpenAttachment.current, Modifier.padding(top = 2.dp))
        }
    }
    if (canExpand && expanded && entry.body.isNotBlank()) {
        ExpandedBody(entry.body, onBody, Modifier.fillMaxWidth().padding(start = 52.dp, end = 14.dp, bottom = 10.dp))
    }
    }
    }
}
