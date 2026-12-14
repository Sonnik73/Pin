package com.sonnik.pin.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.rememberDialogState
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.ListEntity
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Feature
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.Search
import com.sonnik.pin.engine.SearchFilter
import com.sonnik.pin.engine.SearchItem
import com.sonnik.pin.engine.SearchState
import com.sonnik.pin.engine.TaskSnapshot
import com.sonnik.pin.engine.TaskStatus
import java.time.LocalDate

/** Записи для поиска: с именем человека, поводом и списком (как на телефоне). Задачи показываются карточкой задачи ([TaskCard]). */
internal fun PinData.searchItems(): List<SearchItem> {
    val names = people.associate { it.id to it.name }
    return entries.filter { !it.deleted && !it.disabled }.map { e ->
        val extra = listOfNotNull(
            e.personIdList.mapNotNull(names::get).joinToString(" ").takeIf { it.isNotEmpty() },
            e.occasionId?.let { byId[it]?.title },
            e.price,
            e.listId?.let { listsById[it]?.name },
        ).joinToString(" ")
        SearchItem(e.id, e.entryType, e.title, e.body, e.tagList, e.entryPriority, e.entryStatus, e.dueDay ?: e.momentDay, extra, e.completedDay, e.updatedAt)
    }
}

private fun typeLabel(e: EntryEntity): String = when (e.entryType) {
    EntryType.ONE_TIME -> "задача"
    EntryType.RECURRING -> "повтор"
    EntryType.PLAN -> "план"
    EntryType.BIRTHDAY -> "день рождения"
    EntryType.GIFT -> "подарок"
    EntryType.HOLIDAY -> "праздник"
    EntryType.HABIT -> "привычка"
    EntryType.MOMENT -> "важная дата"
}

/** Подпись фильтра: ничего не выбрано — «все»; иначе названия через запятую, пока вместе они короткие (до [LABEL_CHARS] знаков),
 *  длинные — первое название и сколько ещё («выполнено +1»): кнопкам фильтров делится одна строка, и длинная подпись срезалась бы
 *  многоточием. */
internal fun <T> selectionLabel(selected: Collection<T>, name: (T) -> String): String {
    val names = selected.map(name)
    val all = names.joinToString(", ")
    if (all.isEmpty()) return "все"
    return if (all.length <= LABEL_CHARS) all else names.first() + if (names.size > 1) " +${names.size - 1}" else ""
}

internal const val LABEL_CHARS = 16

/**
 * Фильтр выпадающим списком с выбором нескольких: кнопка показывает, что выбрано (без выбора — «все»), под ней открывается
 * список с галочками ([FilterMenuPanel]). Отмечать можно сколько угодно — подходит запись с любым из выбранного; список
 * остаётся открытым, пока по нему отмечают, закрывают его щелчок мимо или Esc. [items] — все значения по порядку, в нём же
 * выбранное стоит на кнопке; [searchHint] — строка поиска поверх списка (null — её нет); [trailingIcon] — метка в конце строки.
 * [modifier] — от строки кнопок: кнопки делят её поровну и не переносятся — вторая строка сдвинула бы задачи.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun <T> FilterMenu(
    name: String,
    items: List<T>,
    selected: Set<T>,
    title: (T) -> String,
    onToggle: (T) -> Unit,
    modifier: Modifier = Modifier,
    /** Метка в конце строки — например, цвет списка; null — её нет. */
    trailingIcon: (@Composable (T) -> Unit)? = null,
    searchHint: String? = null,
    /** Название на кнопке; по умолчанию — как в списке. */
    short: (T) -> String = title,
) {
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var bottom by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val position = remember(density) { BelowAnchor(with(density) { 8.dp.roundToPx() }) }
    Box(modifier.onGloballyPositioned { bottom = it.positionInWindow().y.toInt() + it.size.height }) {
        val label: @Composable RowScope.() -> Unit = {
            Text("$name: ${selectionLabel(items.filter { it in selected }, short)}", maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(6.dp))
            Text("▾")
        }
        // С выбором кнопка залита: видно, что фильтр работает, и без открытия списка. Поля поуже стандартных: в строке четыре
        // кнопки, и каждые лишние 16 пикселей — многоточие на подписи.
        val padding = PaddingValues(horizontal = 16.dp)
        if (selected.isEmpty()) OutlinedButton(onClick = { query = ""; open = true }, contentPadding = padding, content = label)
        else FilledTonalButton(onClick = { query = ""; open = true }, contentPadding = padding, content = label)
        if (open) {
            // Список не ниже места до кромки окна; не хватило — встанет над кнопкой ([BelowAnchor]), но не меньше двух строк.
            val room = with(density) { (window.height - bottom).toDp() } - 24.dp - (if (searchHint != null) 64.dp else 0.dp)
            Popup(popupPositionProvider = position, onDismissRequest = { open = false }, properties = PopupProperties(focusable = true)) {
                FilterMenuPanel(items, selected, title, onToggle, Modifier.width(300.dp).heightIn(max = maxOf(room, 96.dp)), trailingIcon, searchHint, query) { query = it }
            }
        }
    }
}

/**
 * Панель фильтра: строка поиска ([searchHint], [query]) и под ней список с галочками — не выше [modifier], лишнее
 * прокручивается. Строка поиска оставляет только подходящее — без регистра и разницы «е»/«ё», как общий поиск.
 */
@Composable
internal fun <T> FilterMenuPanel(
    items: List<T>,
    selected: Set<T>,
    title: (T) -> String,
    onToggle: (T) -> Unit,
    modifier: Modifier = Modifier,
    trailingIcon: (@Composable (T) -> Unit)? = null,
    searchHint: String? = null,
    query: String = "",
    onQuery: (String) -> Unit = {},
) {
    val shown = if (query.isBlank()) items else items.filter { Search.matchesAll(query, listOf(title(it))) }
    // Список с поиском открывается с курсором в строке: открыл — пиши.
    val focus = remember { FocusRequester() }
    LaunchedEffect(searchHint) { if (searchHint != null) runCatching { focus.requestFocus() } }
    Surface(
        modifier = modifier,
        shape = MenuDefaults.shape,
        color = MenuDefaults.containerColor,
        tonalElevation = MenuDefaults.TonalElevation,
        shadowElevation = MenuDefaults.ShadowElevation,
    ) {
        Column {
            if (searchHint != null) {
                OutlinedTextField(
                    query, onQuery, placeholder = { Text(searchHint) }, textStyle = fieldTextStyle, singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 2.dp),
                )
            }
            // Список — остатком высоты панели под строкой поиска; длиннее — прокручивается, строка поиска остаётся на месте.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (shown.isEmpty()) Text("Ничего не найдено", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                shown.forEach { t ->
                    DropdownMenuItem(
                        text = { Text(title(t), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Checkbox(checked = t in selected, onCheckedChange = null) },
                        trailingIcon = trailingIcon?.let { icon -> { icon(t) } },
                        onClick = { onToggle(t) },
                    )
                }
            }
        }
    }
}

/** Панель фильтра — под своей кнопкой, левым краем по ней; у кромки окна уходит внутрь, снизу места не хватило — над кнопкой. */
private class BelowAnchor(private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = anchorBounds.left.coerceIn(gap, (windowSize.width - popupContentSize.width - gap).coerceAtLeast(gap))
        val below = anchorBounds.bottom + gap
        val y = if (below + popupContentSize.height <= windowSize.height - gap) below else (anchorBounds.top - popupContentSize.height - gap).coerceAtLeast(gap)
        return IntOffset(x, y)
    }
}

/**
 * Строка фильтров над задачами: записи, тип, список (когда они есть) и тег (когда они есть) — кнопки выпадающих списков
 * ([FilterMenu]). Кнопки делят строку поровну и не переносятся: какими бы длинными ни были подписи, строка одна, и задачи
 * не прыгают при выборе. Отметить или снять значение — [onState], [onType], [onList], [onTag].
 */
@Composable
internal fun SearchFilterRow(
    states: Set<SearchState>,
    types: Set<EntryType>,
    lists: List<ListEntity>,
    inLists: Set<String>,
    tags: List<String>,
    inTags: Set<String>,
    onState: (SearchState) -> Unit,
    onType: (EntryType) -> Unit,
    onList: (ListEntity) -> Unit,
    onTag: (String) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        val share = Modifier.weight(1f, fill = false)
        FilterMenu(
            "Записи", SearchState.entries.filter { it != SearchState.ALL }, states, modifier = share,
            title = { it.title }, short = { it.title.lowercase() }, onToggle = onState,
        )
        FilterMenu("Тип", FILTER_TYPES, types, modifier = share, title = Search::typeTitle, onToggle = onType)
        if (lists.isNotEmpty() && Feature.LISTS.on()) {
            FilterMenu(
                "Список", lists, lists.filter { it.id in inLists }.toSet(), modifier = share,
                title = { it.name }, onToggle = onList,
                trailingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(listColor(it.color))) },
                searchHint = if (lists.size > 8) "Найти список" else null,
            )
        }
        if (tags.isNotEmpty()) {
            FilterMenu("Тег", tags, inTags, modifier = share, title = { "#$it" }, onToggle = onTag, searchHint = if (tags.size > 8) "Найти тег" else null)
        }
    }
}

/** Архив — выбрано одно «Выполнено»: у его записей есть день выполнения, и в строке заголовка появляется фильтр по дате. */
internal fun isArchive(states: Set<SearchState>): Boolean = states == setOf(SearchState.DONE)

/**
 * Подпись кнопки даты: без выбора — «Дата: все»; один день — дата; открытая граница — «с …» или «до …»; период — обе границы
 * коротко («1–10.12.2026», «30.11–10.12.2026», «29.12.25–2.01.26»): кнопка стоит в строке заголовка, и длинная подпись
 * отнимала бы место у заголовка.
 */
internal fun dateFilterLabel(from: Long?, to: Long?): String = when {
    from == null && to == null -> "Дата: все"
    from == null -> "до ${DateText.format(to!!)}"
    to == null -> "с ${DateText.format(from)}"
    from == to -> DateText.format(from)
    else -> {
        val a = LocalDate.ofEpochDay(from)
        val b = LocalDate.ofEpochDay(to)
        val month = { d: LocalDate -> "%02d".format(d.monthValue) }
        when {
            a.year == b.year && a.month == b.month -> "${a.dayOfMonth}–${DateText.format(to)}"
            a.year == b.year -> "${a.dayOfMonth}.${month(a)}–${DateText.format(to)}"
            else -> "${a.dayOfMonth}.${month(a)}.${"%02d".format(a.year % 100)}–${b.dayOfMonth}.${month(b)}.${"%02d".format(b.year % 100)}"
        }
    }
}

/** Быстрые периоды архива — по сегодняшний день включительно: неделя, месяц, три месяца и весь этот год. */
internal fun quickPeriods(today: Long): List<Pair<String, LongRange>> {
    val end = LocalDate.ofEpochDay(today)
    fun back(months: Long) = end.minusMonths(months).plusDays(1).toEpochDay()
    return listOf(
        "За неделю" to (today - 6..today),
        "За месяц" to (back(1)..today),
        "За три месяца" to (back(3)..today),
        "В этом году" to (end.withDayOfYear(1).toEpochDay()..today),
    )
}

/** Какая граница написана неверно: непонятная запись, или «По» раньше «С» — ошибка у «По». */
internal fun dateFieldErrors(fromText: String, toText: String, today: Long): Pair<Boolean, Boolean> {
    val from = DateText.parse(fromText, today)
    val to = DateText.parse(toText, today)
    val badTo = toText.isNotBlank() && (to == null || (from != null && to < from))
    return (fromText.isNotBlank() && from == null) to badTo
}

/** Подпись под границей даты: пустая — «без ограничения», понятная — какой это день («вчера», «ср, 4 ноября»), непонятная — пример;
 *  «По» ([start] — день «С», если он разобрался) раньше «С» — об этом. */
internal fun dateFieldHint(text: String, today: Long, start: Long?): String {
    if (text.isBlank()) return "без ограничения"
    val day = DateText.parse(text, today)
    return when {
        day == null -> "например, 4.11.2026"
        start != null && day < start -> "раньше, чем «С»"
        else -> RuText.relativeDay(day, today)
    }
}

/**
 * Фильтр по дню или периоду — кнопкой, как фильтры строки ([FilterMenu]), но в строке заголовка архива: строка фильтров и так
 * тесная, а пятая кнопка срезала бы «Записи: выполнено». Кнопка показывает выбранное ([dateFilterLabel]), под ней открывается
 * панель ([DateFilterPanel]). [from], [to] — стоящий период (пустая граница открыта); изменить — [onRange].
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DateFilter(from: Long?, to: Long?, today: Long, onRange: (Long?, Long?) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    // Запись границ живёт, пока панель открыта; открывается панель с тем, что стоит сейчас.
    var fromText by remember { mutableStateOf("") }
    var toText by remember { mutableStateOf("") }
    fun show() {
        fromText = from?.let(DateText::format) ?: ""
        toText = to?.let(DateText::format) ?: ""
        open = true
    }
    val density = LocalDensity.current
    val position = remember(density) { BelowAnchor(with(density) { 8.dp.roundToPx() }) }
    Box(modifier) {
        val label: @Composable RowScope.() -> Unit = {
            Text(dateFilterLabel(from, to), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(6.dp))
            Text("▾")
        }
        val padding = PaddingValues(horizontal = 16.dp)
        if (from == null && to == null) OutlinedButton(onClick = { show() }, contentPadding = padding, content = label)
        else FilledTonalButton(onClick = { show() }, contentPadding = padding, content = label)
        if (open) {
            Popup(popupPositionProvider = position, onDismissRequest = { open = false }, properties = PopupProperties(focusable = true)) {
                DateFilterPanel(
                    fromText, toText, onText = { f, t -> fromText = f; toText = t; onRange(DateText.parse(f, today), DateText.parse(t, today)) },
                    from, to, today, onPick = { f, t -> onRange(f, t); open = false }, onClose = { open = false }, modifier = Modifier.width(380.dp),
                )
            }
        }
    }
}

/**
 * Панель даты: быстрые периоды ([quickPeriods]; отмечен тот, что стоит сейчас) и «Любая дата» — снять выбор; границы «С» / «По» —
 * текстом, как дата в окне правки; пустая граница открыта. Под границей — какой это день ([dateFieldHint]). Запись границы считается
 * тут же — [onText]; период — [onPick]; Enter в поле «По» закрывает панель — [onClose]. Непонятная запись или «По» раньше «С» —
 * ошибка ([dateFieldErrors]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DateFilterPanel(
    fromText: String,
    toText: String,
    onText: (String, String) -> Unit,
    from: Long?,
    to: Long?,
    today: Long,
    onPick: (Long?, Long?) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (badFrom, badTo) = dateFieldErrors(fromText, toText, today)
    // Открывается с курсором в «С»: открыл — пиши.
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Surface(
        modifier = modifier,
        shape = MenuDefaults.shape,
        color = MenuDefaults.containerColor,
        tonalElevation = MenuDefaults.TonalElevation,
        shadowElevation = MenuDefaults.ShadowElevation,
    ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = from == null && to == null, onClick = { onPick(null, null) }, label = { Text("Любая дата") })
                quickPeriods(today).forEach { (name, days) ->
                    FilterChip(selected = from == days.first && to == days.last, onClick = { onPick(days.first, days.last) }, label = { Text(name) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    fromText, { onText(it, toText) },
                    label = { Text("С") }, textStyle = fieldTextStyle, singleLine = true,
                    isError = badFrom, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    supportingText = { Text(dateFieldHint(fromText, today, null)) },
                    modifier = Modifier.weight(1f).focusRequester(focus),
                )
                OutlinedTextField(
                    toText, { onText(fromText, it) },
                    label = { Text("По") }, textStyle = fieldTextStyle, singleLine = true,
                    isError = badTo, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onClose() }),
                    supportingText = { Text(dateFieldHint(toText, today, DateText.parse(fromText, today))) },
                    modifier = Modifier.weight(1f),
                )
            }
            Text("По дню выполнения", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Типы в фильтре — как в строке типов раньше: привычки сюда не входят. */
private val FILTER_TYPES = listOf(EntryType.ONE_TIME, EntryType.RECURRING, EntryType.PLAN, EntryType.MOMENT, EntryType.BIRTHDAY, EntryType.GIFT, EntryType.HOLIDAY)

/** «Поиск» и «Архив и поиск»: запрос и фильтры — состоянием, типом, важностью, списком и тегом, в архиве ещё и датой выполнения.
 *  Фильтры — выпадающими списками с выбором нескольких ([SearchFilterRow]), одной строкой над задачами: раньше каждый тег, список
 *  и состояние лежали в шапке своей кнопкой, и при многих тегах задачам почти не оставалось экрана. */
@Composable
internal fun SearchPane(data: PinData, today: Long, initialState: SearchState, key: Int) {
    val actions = LocalActions.current
    var query by remember(key) { mutableStateOf("") }
    var types by remember(key) { mutableStateOf(setOf<EntryType>()) }
    var tags by remember(key) { mutableStateOf(setOf<String>()) }
    var important by remember(key) { mutableStateOf(false) }
    // Ни одного состояния — все записи. «Все» приходит с «Сегодня» и означает то же.
    var states by remember(key) { mutableStateOf(setOf(initialState).filter { it != SearchState.ALL }.toSet()) }
    var inLists by remember(key) { mutableStateOf(setOf<String>()) }
    var fromDay by remember(key) { mutableStateOf<Long?>(null) }
    var toDay by remember(key) { mutableStateOf<Long?>(null) }
    val filter = SearchFilter(query, types, importantOnly = important, tags = tags, states = states, fromDay = fromDay, toDay = toDay)
    val all = remember(data) { data.searchItems() }
    val allTags = remember(data) { data.entries.filter { !it.deleted }.flatMap { it.tagList }.distinct().sorted() }
    val lists = remember(data) { data.lists.filter { !it.deleted }.sortedBy { it.sortOrder } }
    val results = remember(all, filter, today, inLists) {
        Search.filter(all, filter, today) { data.byId[it]?.rollovers ?: 0 }
            .let { found -> if (inLists.isEmpty()) found else found.filter { data.byId[it.id]?.listId in inLists } }
    }
    val archive = isArchive(states)
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Высота строки — как у «Сбросить»: без этого фильтры прыгали на 8 пикселей, когда кнопка появлялась.
            Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (archive) "Архив и поиск" else "Поиск", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
                // Дата — в архиве, по дню выполнения. Кнопка первой в правой части строки: панель открывается под ней.
                if (archive) DateFilter(fromDay, toDay, today, onRange = { f, t -> fromDay = f; toDay = t }, modifier = Modifier.padding(end = 16.dp))
                Text("Найдено: ${results.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!filter.isEmpty || inLists.isNotEmpty()) {
                    TextButton(onClick = {
                        query = ""; types = emptySet(); tags = emptySet(); important = false; states = emptySet(); inLists = emptySet(); fromDay = null; toDay = null
                    }) { Text("Сбросить") }
                }
            }
            OutlinedTextField(
                query, { query = it },
                placeholder = { Text("Название, описание, тег, человек") },
                textStyle = fieldTextStyle,
                singleLine = true,
                // «Только важные» — звезда, как важность у задачи; в строке фильтров ей не было места без переноса.
                trailingIcon = {
                    IconButton(onClick = { important = !important }) {
                        Text(
                            if (important) "★" else "☆", style = MaterialTheme.typography.titleLarge,
                            color = if (important) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            SearchFilterRow(
                states, types, lists, inLists, allTags, tags,
                // Кнопка даты есть только в архиве: вышли из него — выбор даты снимается, иначе он фильтровал бы незаметно.
                onState = { s ->
                    states = if (s in states) states - s else states + s
                    if (!isArchive(states)) { fromDay = null; toDay = null }
                },
                onType = { t -> types = if (t in types) types - t else types + t },
                onList = { l -> inLists = if (l.id in inLists) inLists - l.id else inLists + l.id },
                onTag = { t -> tags = if (t in tags) tags - t else tags + t },
            )
        }
        LazyColumn(
            Modifier.widthIn(max = 820.dp).fillMaxWidth().weight(1f).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item { Spacer(Modifier.height(4.dp)) }
            if (results.isEmpty()) item { Box(Modifier.height(160.dp)) { Centered("Ничего не найдено") } }
            items(results, key = { it.id }) { item ->
                val e = data.byId[item.id] ?: return@items
                val task = taskCardOf(e, today)
                if (task != null) {
                    // Открытая или выполненная задача — той же карточкой, что на «Сегодня»: галочка (у выполненной возвращает
                    // в работу), меню, нажимаемые тег, список и метки людей. День — при каждой: список не разделён по дням
                    // (у записи без дня карточка его не покажет). Без дня написано «без даты».
                    TaskCard(
                        task, e, data, today, showDay = true,
                        notes = buildList {
                            if (e.dueDay == null) add("без даты")
                            if (task.status == TaskStatus.DONE) e.completedDay?.let { add("выполнено " + RuText.relativeDayWithDate(it, today)) }
                        },
                    )
                } else {
                    // Закрытой как «не получилось» — путь назад: снова в работу на сегодня.
                    ResultRow(e, data, today, onReopen = if (e.entryStatus == TaskStatus.FAILED) ({ actions.toggle(e, false) }) else null) { actions.open(e) }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

/** Какую запись показывает карточка задачи: открытая или выполненная разовая и периодическая, досчитанная до сегодня — как на «Сегодня». Прочее — планы, даты, привычки, праздники и закрытые как «не получилось» — остаётся строкой результата. */
private fun taskCardOf(e: EntryEntity, today: Long): TaskSnapshot? =
    if ((e.entryType == EntryType.ONE_TIME || e.entryType == EntryType.RECURRING) && e.entryStatus != TaskStatus.FAILED) Assignments.snapshotOf(Edits.rolled(e, today)) else null

@Composable
private fun ResultRow(e: EntryEntity, data: PinData, today: Long, onReopen: (() -> Unit)? = null, onClick: () -> Unit) {
    // Закрытая — выполнена или «Не получилось»: зачёркнута, в списках задач не появляется.
    val failed = e.entryStatus == TaskStatus.FAILED
    val done = e.entryStatus == TaskStatus.DONE
    val closed = done || failed
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    data.titleOf(e),
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (closed) TextDecoration.LineThrough else null,
                    color = if (closed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildList {
                    add(typeLabel(e))
                    if (done) e.completedDay?.let { add("выполнено " + RuText.relativeDayWithDate(it, today)) }
                    else e.dueDay?.let { add(RuText.relativeDayWithDate(it, today)) }
                    if (failed) add("не выполнено")
                    if (e.entryPriority == Priority.HIGH) add("важно")
                    e.rule?.takeIf { e.entryType == EntryType.RECURRING }?.let { add("↻ " + RepeatRule.describe(it)) }
                    e.listId?.let(data.listsById::get)?.let { add("● " + it.name) }
                    e.tagList.forEach { add("#$it") }
                }
                Text(meta.joinToString(" · "), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onReopen != null) {
                TextButton(onClick = onReopen) { Text("↺ Вернуть в работу") }
            }
        }
    }
}

// ---------- Разбор перенесённых ----------

/** Окно «Разбор перенесённых»: по одной задаче — сегодня, завтра, на дату, сделано, в планы, удалить. */
@Composable
internal fun ReviewWindow(data: PinData, today: Long, onClose: () -> Unit) {
    DialogWindow(
        onCloseRequest = onClose,
        title = "Разбор перенесённых",
        state = rememberDialogState(size = dialogSize(560, 620)),
        resizable = true,
    ) {
        DarkTitleBar()
        PinTheme { ReviewContent(data, today, LocalActions.current, onClose) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReviewContent(data: PinData, today: Long, actions: Actions, onClose: () -> Unit) {
    // Очередь фиксируется при открытии: разобранное уходит, новое не добавляется.
    val queue = remember { data.board(today).rolledOver.map { it.id } }
    var index by remember { mutableIntStateOf(0) }
    var dateText by remember { mutableStateOf(DateText.format(today + 1)) }
    val position = (index until queue.size).firstOrNull { data.byId[queue[it]]?.let { e -> !e.deleted } == true } ?: queue.size
    val entry = queue.getOrNull(position)?.let { data.byId[it]?.let { e -> Edits.rolled(e, today) } }
    fun next() { index = position + 1 }

    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (queue.isNotEmpty()) {
            LinearProgressIndicator(progress = { position.toFloat() / queue.size }, modifier = Modifier.fillMaxWidth())
            Text(
                if (entry != null) "${position + 1} из ${queue.size}" else "Разобрано: ${queue.size}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (entry == null) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("📌", style = MaterialTheme.typography.displayMedium)
                    Text(if (queue.isEmpty()) "Перенесённых задач нет." else "Готово! Хвосты разобраны.", style = MaterialTheme.typography.titleMedium)
                    Button(onClick = onClose) { Text("К задачам") }
                }
            }
            return@Column
        }
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().weight(1f)) {
            Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(entry.title, style = MaterialTheme.typography.headlineSmall)
                val meta = buildList {
                    add(RuText.rollovers(entry.rollovers))
                    entry.originalDay?.let { add("изначально на ${RuText.relativeDayWithDate(it, today)}") }
                    entry.rule?.let { add("↻ " + RepeatRule.describe(it)) }
                }
                Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary)
                if (entry.body.isNotBlank()) MarkdownText(entry.body)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { actions.reschedule(entry, today); next() }) { Text("Оставить на сегодня") }
            OutlinedButton(onClick = { actions.reschedule(entry, today + 1); next() }) { Text("На завтра") }
            OutlinedButton(onClick = { actions.toggle(entry, true); next() }) { Text("Сделано") }
            if (entry.rule != null) {
                OutlinedButton(onClick = { actions.skip(entry); next() }) { Text("Пропустить повтор") }
            } else {
                OutlinedButton(onClick = { actions.toPlans(entry); next() }) { Text("В планы") }
            }
            TextButton(onClick = { actions.delete(entry); next() }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val day = DateText.parse(dateText, today)
            OutlinedTextField(dateText, { dateText = it }, label = { Text("На дату") }, textStyle = fieldTextStyle, singleLine = true, isError = day == null, modifier = Modifier.width(170.dp))
            OutlinedButton(onClick = { if (day != null) { actions.reschedule(entry, day); next() } }, enabled = day != null) { Text("Перенести") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { next() }) { Text("Пропустить →") }
        }
    }
}
