package com.sonnik.pin.desktop

import com.sonnik.pin.engine.HelpTopic
import com.sonnik.pin.data.ReviewAction
import com.sonnik.pin.ui.ReviewCardContent
import com.sonnik.pin.ui.tertiaryInk
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.horizontalScroll
import com.sonnik.pin.ui.PinButton
import com.sonnik.pin.ui.PinFilterChip
import com.sonnik.pin.ui.PinOutlinedButton
import com.sonnik.pin.ui.PinTextButton
import com.sonnik.pin.ui.PinTonalButton
import com.sonnik.pin.ui.TaskTypeRow
import com.sonnik.pin.ui.softCard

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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.ListEntity
import com.sonnik.pin.data.doneLabel
import com.sonnik.pin.data.inOrdinarySearch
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
import com.sonnik.pin.engine.TaskTypeFilter
import com.sonnik.pin.engine.tr
import java.time.LocalDate
import kotlinx.coroutines.delay

/** Записи для поиска: с именем человека, поводом и списком (как на телефоне). Задачи показываются карточкой задачи ([TaskCard]). */
internal fun PinData.searchItems(): List<SearchItem> {
    val names = people.associate { it.id to it.name }
    return entries.filter { !it.deleted && !it.disabled && it.inOrdinarySearch }.map { e ->
        val extra = listOfNotNull(
            e.personIdList.mapNotNull(names::get).joinToString(" ").takeIf { it.isNotEmpty() },
            e.occasionId?.let { byId[it]?.title },
            e.price,
            e.listId?.let { listsById[it]?.name },
            e.commentsText().takeIf { it.isNotEmpty() },
        ).joinToString(" ")
        SearchItem(e.id, e.entryType, e.title, e.body, e.tagList, e.entryPriority, e.entryStatus, e.dueDay ?: e.momentDay, extra, e.completedDay, e.updatedAt)
    }
}

private fun typeLabel(e: EntryEntity): String = when (e.entryType) {
    EntryType.ONE_TIME -> tr("задача")
    EntryType.RECURRING -> tr("повтор")
    EntryType.PLAN -> tr("план")
    EntryType.BIRTHDAY -> tr("день рождения")
    EntryType.GIFT -> tr("подарок")
    EntryType.HOLIDAY -> tr("праздник")
    EntryType.HABIT -> tr("привычка")
    EntryType.NOTE -> tr("Заметки")
    EntryType.MOMENT -> tr("важная дата")
}

/** Подпись фильтра: ничего не выбрано — «все»; иначе названия через запятую, пока вместе они короткие (до [LABEL_CHARS] знаков),
 *  длинные — первое название и сколько ещё («выполнено +1»): кнопкам фильтров делится одна строка, и длинная подпись срезалась бы
 *  многоточием. */
internal fun <T> selectionLabel(selected: Collection<T>, name: (T) -> String): String {
    val names = selected.map(name)
    val all = names.joinToString(", ")
    if (all.isEmpty()) return tr("все")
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
    summary: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var bottom by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val position = remember(density) { BelowAnchor(with(density) { 8.dp.roundToPx() }) }
    BoxWithConstraints(modifier.onGloballyPositioned { bottom = it.positionInWindow().y.toInt() + it.size.height }) {
        val compact = maxWidth < 130.dp * density.fontScale
        val choice = summary ?: selectionLabel(items.filter { it in selected }, short)
        val label: @Composable RowScope.() -> Unit = {
            // «Имя: выбор» — обе части уже на текущем языке (name — из tr, подпись выбора — из selectionLabel), сам шаблон без русских слов.
            Text(if (compact) name else "$name: $choice", maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).semantics { stateDescription = choice })
            Spacer(Modifier.width(if (compact) 2.dp else 6.dp))
            Text("▾")
        }
        // С выбором кнопка залита: видно, что фильтр работает, и без открытия списка. Поля поуже стандартных: в строке четыре
        // кнопки, и каждые лишние 16 пикселей — многоточие на подписи.
        val padding = PaddingValues(horizontal = if (compact) 6.dp else 16.dp)
        if (selected.isEmpty()) PinOutlinedButton(onClick = { query = ""; open = true }, contentPadding = padding, content = label)
        else PinTonalButton(onClick = { query = ""; open = true }, contentPadding = padding, content = label)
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
 * Список ленивый: сотни тегов и списков не компонуются все сразу — раньше каждая строка лежала в простой колонке.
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
            // Список — остатком высоты панели под строкой поиска (не растягивая панель); длиннее — прокручивается, строка поиска остаётся на месте.
            LazyColumn(Modifier.weight(1f, fill = false)) {
                if (shown.isEmpty()) item { Text(tr("Ничего не найдено"), Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(shown) { t ->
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

/** Всплывающая панель — под своей кнопкой, левым краем по ней; у кромки окна уходит внутрь, снизу места не хватило — над кнопкой. */
internal class BelowAnchor(private val gap: Int) : PopupPositionProvider {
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
            tr("Записи"), SearchState.entries.filter { it != SearchState.ALL }, states, modifier = share,
            title = { it.title }, short = { it.title.lowercase() }, onToggle = onState,
        )
        FilterMenu(
            tr("Тип"), FILTER_TYPES, types, modifier = share, onToggle = onType,
            title = { type ->
                when (type) {
                    EntryType.ONE_TIME -> TaskTypeFilter.ONE_TIME.title
                    EntryType.RECURRING -> TaskTypeFilter.RECURRING.title
                    else -> Search.typeTitle(type)
                }
            },
            summary = if (types == TaskTypeFilter.ALL.types) TaskTypeFilter.ALL.title else null,
        )
        if (lists.isNotEmpty() && Feature.LISTS.on()) {
            FilterMenu(
                tr("Список"), lists, lists.filter { it.id in inLists }.toSet(), modifier = share,
                title = { it.name }, onToggle = onList,
                trailingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(listColor(it.color))) },
                searchHint = if (lists.size > 8) tr("Найти список") else null,
            )
        }
        if (Feature.TAGS.on() && tags.isNotEmpty()) {
            FilterMenu(tr("Тег"), tags, inTags, modifier = share, title = { "#$it" }, onToggle = onTag, searchHint = if (tags.size > 8) tr("Найти тег") else null)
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
    from == null && to == null -> tr("Дата: все")
    from == null -> tr("до {0}", DateText.format(to!!))
    to == null -> tr("с {0}", DateText.format(from))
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
        tr("За неделю") to (today - 6..today),
        tr("За месяц") to (back(1)..today),
        tr("За три месяца") to (back(3)..today),
        tr("В этом году") to (end.withDayOfYear(1).toEpochDay()..today),
    )
}

/** Какая граница написана неверно: непонятная запись, или «По» раньше «С» — ошибка у «По». */
internal fun dateFieldErrors(fromText: String, toText: String, today: Long): Pair<Boolean, Boolean> {
    val from = DateText.parse(fromText, today)
    val to = DateText.parse(toText, today)
    val badTo = toText.isNotBlank() && (to == null || (from != null && to < from))
    return (fromText.isNotBlank() && from == null) to badTo
}

/**
 * Какой период применять к фильтру после правки границ ([fromText], [toText]; [old] — стоящий): разобравшаяся граница — новая,
 * пустое поле — открытая, а непонятная запись или «С» позже «По» оставляет прежнюю. Раньше опечатка в поле давала пустой
 * разбор, граница исчезала — и панель закрывалась (Enter, щелчок мимо) уже без неё: «По 20.13» превращалось в «до бесконечности».
 */
internal fun settledRange(old: Pair<Long?, Long?>, fromText: String, toText: String, today: Long): Pair<Long?, Long?> {
    val (badFrom, badTo) = dateFieldErrors(fromText, toText, today)
    val from = if (fromText.isBlank()) null else if (badFrom) old.first else DateText.parse(fromText, today)
    val to = if (toText.isBlank()) null else if (badTo) old.second else DateText.parse(toText, today)
    val result = from to to
    // «С» позже «По» при открытой прежде границе: период перевернулся — стоят обе прежние.
    return if (from != null && to != null && from > to) old else result
}

/** Подпись под границей даты: пустая — «без ограничения», понятная — какой это день («вчера», «ср, 4 ноября»), непонятная — пример;
 *  «По» ([start] — день «С», если он разобрался) раньше «С» — об этом. */
internal fun dateFieldHint(text: String, today: Long, start: Long?): String {
    if (text.isBlank()) return tr("без ограничения")
    val day = DateText.parse(text, today)
    return when {
        day == null -> tr("например, 4.11.2026")
        start != null && day < start -> tr("раньше, чем «С»")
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
    // Период, стоящий у фильтра: поле с опечаткой его не ломает ([settledRange]).
    var applied by remember { mutableStateOf(from to to) }
    fun show() {
        fromText = from?.let(DateText::format) ?: ""
        toText = to?.let(DateText::format) ?: ""
        applied = from to to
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
        if (from == null && to == null) PinOutlinedButton(onClick = { show() }, contentPadding = padding, content = label)
        else PinTonalButton(onClick = { show() }, contentPadding = padding, content = label)
        if (open) {
            Popup(popupPositionProvider = position, onDismissRequest = { open = false }, properties = PopupProperties(focusable = true)) {
                DateFilterPanel(
                    fromText, toText, onText = { f, t ->
                        fromText = f
                        toText = t
                        applied = settledRange(applied, f, t, today)
                        onRange(applied.first, applied.second)
                    },
                    from, to, today, onPick = { f, t -> applied = f to t; onRange(f, t); open = false }, onClose = { open = false }, modifier = Modifier.width(380.dp),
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
                PinFilterChip(selected = from == null && to == null, onClick = { onPick(null, null) }, label = { Text(tr("Любая дата")) })
                quickPeriods(today).forEach { (name, days) ->
                    PinFilterChip(selected = from == days.first && to == days.last, onClick = { onPick(days.first, days.last) }, label = { Text(name) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    fromText, { onText(it, toText) },
                    label = { Text(tr("С")) }, textStyle = fieldTextStyle, singleLine = true,
                    isError = badFrom, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    supportingText = { Text(dateFieldHint(fromText, today, null)) },
                    modifier = Modifier.weight(1f).focusRequester(focus),
                )
                OutlinedTextField(
                    toText, { onText(fromText, it) },
                    label = { Text(tr("По")) }, textStyle = fieldTextStyle, singleLine = true,
                    isError = badTo, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onClose() }),
                    supportingText = { Text(dateFieldHint(toText, today, DateText.parse(fromText, today))) },
                    modifier = Modifier.weight(1f),
                )
            }
            Text(tr("По дню выполнения"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Типы в фильтре — как в строке типов раньше: привычки сюда не входят. */
private val FILTER_TYPES = TaskTypeFilter.ALL.types.toList() + Search.otherFilterTypes

/** Пауза после знака в строке поиска, прежде чем фильтровать: на каждую букву иначе шёл полный проход по всем записям. */
internal const val SEARCH_DEBOUNCE_MS = 250L

/** «Поиск» и «Архив и поиск»: запрос и фильтры — состоянием, типом, важностью, списком и тегом, в архиве ещё и датой выполнения.
 *  Фильтры — выпадающими списками с выбором нескольких ([SearchFilterRow]), одной строкой над задачами: раньше каждый тег, список
 *  и состояние лежали в шапке своей кнопкой, и при многих тегах задачам почти не оставалось экрана. */
@Composable
internal fun SearchPane(data: PinData, today: Long, initialState: SearchState, key: Int) {
    val actions = LocalActions.current
    var query by remember(key) { mutableStateOf("") }
    // Искать — с паузой после последнего знака ([SEARCH_DEBOUNCE_MS]): поиск идёт по всем записям и описаниях на потоке интерфейса,
    // на десятках тысяч задач каждая буква без паузы замирала бы.
    var asked by remember(key) { mutableStateOf("") }
    LaunchedEffect(query) {
        if (query != asked) {
            delay(SEARCH_DEBOUNCE_MS)
            asked = query
        }
    }
    var types by remember(key) { mutableStateOf(setOf<EntryType>()) }
    var tags by remember(key) { mutableStateOf(setOf<String>()) }
    var important by remember(key) { mutableStateOf(false) }
    // Ни одного состояния — все записи. «Все» приходит с «Сегодня» и означает то же.
    var states by remember(key) { mutableStateOf(setOf(initialState).filter { it != SearchState.ALL }.toSet()) }
    var inLists by remember(key) { mutableStateOf(setOf<String>()) }
    var fromDay by remember(key) { mutableStateOf<Long?>(null) }
    var toDay by remember(key) { mutableStateOf<Long?>(null) }
    val filter = SearchFilter(asked, types, importantOnly = important, tags = if (Feature.TAGS.on()) tags else emptySet(), states = states, fromDay = fromDay, toDay = toDay)
    val disabled = DesktopFeatures.disabled
    val all = remember(data, disabled) { data.searchItems().filter { com.sonnik.pin.engine.Feature.visible(it.type, disabled) } }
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
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val heading = if (archive) tr("Архив и поиск") else tr("Поиск")
                // Быстрые кнопки и меню «Тип» меняют один набор, включая выбор нескольких типов в меню.
                val changeTypes: (Set<EntryType>) -> Unit = { types = it }
                val filters: @Composable () -> Unit = {
                    // Дата — в архиве, по дню выполнения. Кнопка первой в правой части строки: панель открывается под ней.
                    if (archive) DateFilter(fromDay, toDay, today, onRange = { f, t -> fromDay = f; toDay = t }, modifier = Modifier.padding(end = 16.dp))
                    Text(tr("Найдено: {0}", results.size), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!filter.isEmpty || inLists.isNotEmpty() || query != asked) {
                        PinTextButton(onClick = {
                            query = ""; asked = ""; types = emptySet(); tags = emptySet(); important = false; states = emptySet(); inLists = emptySet(); fromDay = null; toDay = null
                        }) { Text(tr("Сбросить")) }
                    }
                }
                val scale = LocalDensity.current.fontScale
                if (maxWidth < (if (archive) 735.dp else 625.dp) * scale) {
                    Column {
                        Text(heading, style = MaterialTheme.typography.headlineMedium)
                        TaskTypeRow(types, changeTypes, Modifier.fillMaxWidth())
                        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) { filters() }
                    }
                } else {
                    Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (archive) tr("Архив") else heading, style = MaterialTheme.typography.headlineLarge)
                        TaskTypeRow(types, changeTypes, Modifier.weight(1f).padding(horizontal = 12.dp))
                        filters()
                    }
                }
            }
            OutlinedTextField(
                query, { query = it },
                placeholder = { Text(tr("Название, описание, тег, человек"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
            if (results.isEmpty()) item { Box(Modifier.height(160.dp)) { Centered(tr("Ничего не найдено")) } }
            items(results, key = { it.id }) { item ->
                val e = data.byId[item.id] ?: return@items
                val task = taskCardOf(e, today)
                if (task != null) {
                    // Открытая или выполненная задача — той же карточкой, что на «Сегодня»: галочка (у выполненной возвращает
                    // в работу), меню, нажимаемые тег, список и метки людей; когда выполнена — карточка пишет сама.
                    // День — при каждой: список не разделён по дням (у записи без дня карточка его не покажет).
                    // Без дня написано «без даты».
                    TaskCard(
                        task, e, data, today, showDay = true,
                        notes = buildList {
                            if (e.dueDay == null) add(tr("без даты"))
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
        modifier = Modifier.fillMaxWidth().softCard(14.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick),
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
                    // «выполнено вчера в 09:05»; у старых записей, где момента нет, — только день.
                    val doneText = if (done) e.doneLabel(Assignments.snapshotOf(e), today, systemZone()) else null
                    if (doneText != null) add(doneText) else e.dueDay?.let { add(RuText.relativeDayWithDate(it, today)) }
                    if (failed) add(tr("не выполнено"))
                    if (e.entryPriority == Priority.HIGH) add(tr("важно"))
                    e.rule?.takeIf { e.entryType == EntryType.RECURRING }?.let { add("↻ " + RepeatRule.describe(it)) }
                    e.listId?.let(data.listsById::get)?.let { add("● " + it.name) }
                    if (com.sonnik.pin.engine.Feature.TAGS.on()) e.tagList.forEach { add("#$it") }
                }
                Text(meta.joinToString(" · "), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onReopen != null) {
                PinTextButton(onClick = onReopen) { Text(tr("↺ Вернуть в работу")) }
            }
        }
    }
}

// ---------- Разбор перенесённых ----------

/** Поле «На дату» разбора: null — день подходит; иначе текст подсказки-ошибки. Прошедший день не годится: задача вернулась бы
 *  в перенесённые в тот же вечер — с досчитанными за все пропущенные ночи переносами и строками журнала у телефона. */
internal fun reviewDateProblem(dateText: String, today: Long): String? {
    val day = DateText.parse(dateText, today) ?: return tr("например, {0}", DateText.format(today + 1))
    return if (day < today) tr("не раньше сегодняшнего дня") else null
}

/** Окно «Разбор перенесённых»: по одной задаче — сегодня, завтра, на дату, сделано, в планы, удалить. */
@Composable
internal fun ReviewWindow(data: PinData, today: Long, onClose: () -> Unit) {
    FormWindow(tr("Разбор перенесённых"), 560, 620, onClose, HelpTopic.REVIEW) {
        ReviewContent(data, today, LocalActions.current, onClose)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReviewContent(
    data: PinData,
    today: Long,
    actions: Actions,
    onClose: () -> Unit,
    /** Часы — для защиты от двойного щелчка; в сцене без экрана передают свои. */
    now: () -> Long = System::currentTimeMillis,
) {
    // Очередь фиксируется при открытии: разобранное уходит, новое не добавляется.
    val rolled = remember(data, today) { data.board(today).rolledOver.mapTo(LinkedHashSet()) { it.id } }
    val queue = remember { rolled.toList() }
    var index by remember { mutableIntStateOf(0) }
    var dateText by remember { mutableStateOf(DateText.format(today + 1)) }
    // Действие и переход — один щелчок, и следующая карточка встаёт на то же место за кадр: второй щелчок двойного попадал
    // в ту же кнопку уже следующей задачи — дважды «Сделано» выполняли две, «Удалить» удалял две. Щелчок раньше паузы после
    // предыдущего действия ([DoubleClickGuard]) игнорируется; «Удалить» — с вопросом.
    val guard = remember { DoubleClickGuard() }
    val position = (index until queue.size).firstOrNull { queue[it] in rolled } ?: queue.size
    val entry = queue.getOrNull(position)?.let { data.byId[it]?.let { e -> Edits.rolled(e, today) } }
    var confirmDelete by remember(entry?.id) { mutableStateOf(false) }
    var reason by remember(entry?.id, entry?.commentOccurrence) { mutableStateOf("") }
    /** Следующая задача; вопрос об удалении к ней не переходит. */
    fun next() {
        index = position + 1
        confirmDelete = false
    }
    /** Действие над показанной задачей и переход к следующей; щелчок слишком скоро после предыдущего действия или вопроса не срабатывает. */
    fun act(action: ReviewAction?) {
        if (entry == null || !guard.admit(now())) return
        if (action != null) actions.reviewTask(entry, action)
        next()
    }
    fun keep(day: Long) = act(ReviewAction.Keep(day, reason.trim()))
    val error = MaterialTheme.colorScheme.error

    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (queue.isNotEmpty()) {
            LinearProgressIndicator(progress = { position.toFloat() / queue.size }, modifier = Modifier.fillMaxWidth())
            Text(
                if (entry != null) tr("{0} из {1}", position + 1, queue.size) else tr("Разобрано: {0}", queue.size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (entry == null) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("📌", style = MaterialTheme.typography.displayMedium)
                    Text(if (queue.isEmpty()) tr("Перенесённых задач нет.") else tr("Готово! Хвосты разобраны."), style = MaterialTheme.typography.titleMedium)
                    PinButton(onClick = onClose) { Text(tr("К задачам")) }
                }
            }
            return@Column
        }
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().weight(1f).softCard(20.dp)) {
            androidx.compose.runtime.key(entry.id, entry.commentOccurrence) {
                ReviewCardContent(entry, reason, { reason = it }, Modifier.padding(20.dp), fill = true) {
                    Text(entry.title, style = MaterialTheme.typography.headlineSmall)
                    val meta = buildList {
                        add(RuText.rollovers(entry.rollovers))
                        entry.originalDay?.let { add(tr("изначально на {0}", RuText.relativeDayWithDate(it, today))) }
                        entry.rule?.let { add("↻ " + RepeatRule.describe(it)) }
                    }
                    Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiaryInk)
                    if (entry.body.isNotBlank()) MarkdownText(entry.body, today = today)
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PinButton(onClick = { keep(today) }) { Text(tr("Оставить на сегодня")) }
            PinOutlinedButton(onClick = { keep(today + 1) }) { Text(tr("На завтра")) }
            PinOutlinedButton(onClick = { act(ReviewAction.Done(reason.trim())) }) { Text(tr("Сделано")) }
            if (entry.rule != null) {
                PinOutlinedButton(onClick = { act(ReviewAction.SkipOccurrence(reason.trim())) }) { Text(tr("Пропустить повтор")) }
            } else {
                PinOutlinedButton(onClick = { act(ReviewAction.ToPlans(reason.trim())) }) { Text(tr("В планы")) }
            }
            if (confirmDelete) {
                // Вопрос длиннее кнопки «Удалить»: на её месте не оказывается «Да, удалить».
                Text(tr("Удалить эту задачу?"), modifier = Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.bodyMedium)
                PinTextButton(onClick = { act(ReviewAction.Delete) }) { Text(tr("Да, удалить"), color = error) }
                PinTextButton(onClick = { confirmDelete = false }) { Text(tr("Нет")) }
            } else {
                PinTextButton(onClick = { confirmDelete = true; guard.admit(now()) }) { Text(tr("Удалить"), color = error) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            val problem = reviewDateProblem(dateText, today)
            val day = DateText.parse(dateText, today)
            OutlinedTextField(
                dateText, { dateText = it }, label = { Text(tr("На дату")) }, textStyle = fieldTextStyle, singleLine = true,
                isError = problem != null,
                supportingText = { Text(problem ?: RuText.relativeDayWithDate(day!!, today)) },
                modifier = Modifier.width(200.dp),
            )
            PinOutlinedButton(
                onClick = { keep(day!!) },
                enabled = problem == null,
                modifier = Modifier.padding(top = 8.dp),
            ) { Text(tr("Перенести")) }
            Spacer(Modifier.weight(1f))
            PinTextButton(onClick = { act(null) }, modifier = Modifier.padding(top = 8.dp)) { Text(tr("Пропустить →")) }
        }
    }
}
